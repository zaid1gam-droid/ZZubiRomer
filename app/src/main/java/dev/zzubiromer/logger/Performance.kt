package dev.zzubiromer.logger

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Unit conversions for the values the timer and dyno read, whatever units the user shows them in. */
object PerfUnits {
    fun kmh(value: Double, units: String) = if (units.equals("mph", true)) value * 1.609344 else value
    fun celsius(value: Double, units: String) = if (units == "F") (value - 32) * 5 / 9 else value
    fun kpa(value: Double, units: String): Double = when (units.substringBefore(' ').lowercase(Locale.US)) {
        "psi" -> value * 6.894757
        "bar" -> value * 100
        "hpa" -> value / 10
        "inhg" -> value * 3.386389
        "mmhg" -> value * 0.1333224
        else -> value
    }
    fun psi(value: Double, units: String) = kpa(value, units) / 6.894757
    fun afr(value: Double, units: String) = if (units.equals("Lambda", true)) value * 14.7 else value
    const val MPH = 1.609344
}

/**
 * Where the dyno's boost comes from. The standard reading stops at 18.43 psi (it's one byte), so one without a limit is used
 * if the ECU gives it. Both are read until that one answers, as some ECUs refuse it over CAN. One per pull.
 */
class BoostSource(supported: Set<String>) {
    private val wide = WIDE.firstOrNull { it in supported }
    @Volatile private var answered = false

    /** Parameter ids to read. */
    fun needs(): List<String> = if (wide == null) listOf(STANDARD) else if (answered) listOf(wide) else listOf(wide, STANDARD)

    /** Boost in psi, NaN if there's none. [read] gives a parameter's value and units, or null. */
    fun psi(atmKpa: Double, read: (String) -> Pair<Double, String>?): Double {
        val w = wide?.let(read)?.let { (v, u) -> PerfUnits.kpa(v, u) - if (wide in ABSOLUTE) atmKpa else 0.0 }
        if (w != null && !w.isNaN()) { answered = true; return w / 6.894757 }
        return read(STANDARD)?.let { (v, u) -> PerfUnits.psi(v, u) } ?: Double.NaN
    }

    private companion object {
        const val STANDARD = "P25"
        /** Manifold Absolute Pressure (4-byte) and (Direct): the air pressure has to come off. */
        val ABSOLUTE = setOf("E51", "E20")
        /** Manifold Relative Pressure (4-byte) first. */
        val WIDE = listOf("E113") + ABSOLUTE
    }
}

/**
 * A car as the road dyno needs it. Weights are with driver and fuel; ratios as in the gearbox.
 */
data class CarProfile(
    val name: String,
    val massKg: Double,
    val tyre: String,
    val gears: List<Double>,
    val finalDrive: Double,
    val cd: Double,
    val areaM2: Double,
    val rollingResistance: Double,
    val lossPercent: Double,
    /** Added to the ECU's speed, for a speedo that reads high or low (+2 = reads 2% low). */
    val speedCorrection: Double = 0.0,
) {
    /** Rolling radius in metres, or null if [tyre] isn't like "245/40R18". */
    fun radius(): Double? = tyreRadius(tyre)

    /** Engine rpm per km/h in [gear] (1-based). */
    fun rpmPerKmh(gear: Int): Double? {
        val r = radius() ?: return null
        val g = gears.getOrNull(gear - 1) ?: return null
        return g * finalDrive * 60 / (2 * PI * r * 3.6)
    }

    fun encode() = listOf(
        "mass=$massKg", "tyre=$tyre", "gears=${gears.joinToString("/")}", "final=$finalDrive", "cd=$cd",
        "area=$areaM2", "crr=$rollingResistance", "loss=$lossPercent", "speed=$speedCorrection",
    ).joinToString(";")

    fun problems(): List<String> = buildList {
        if (massKg !in 300.0..5000.0) add("Weight should be 300 to 5000 kg")
        if (radius() == null) add("Tyre size should look like 245/40R18")
        if (gears.isEmpty() || gears.any { it !in 0.3..8.0 }) add("Gear ratios should be like 3.636, 2.375, ...")
        if (finalDrive !in 1.5..8.0) add("Final drive should be 1.5 to 8")
        if (cd !in 0.15..1.0) add("Drag coefficient should be 0.15 to 1")
        if (areaM2 !in 1.0..5.0) add("Frontal area should be 1 to 5 m²")
        if (rollingResistance !in 0.005..0.05) add("Rolling resistance should be 0.005 to 0.05")
        if (lossPercent !in 0.0..40.0) add("Drivetrain loss should be 0 to 40%")
        if (speedCorrection !in -15.0..15.0) add("Speed correction should be -15 to 15%")
    }

    companion object {
        /** A 2014 Impreza WRX STI with a driver: the figures are estimates, to be checked. */
        val STI = CarProfile(
            "Impreza WRX STI 2014", 1610.0, "245/40R18", listOf(3.636, 2.375, 1.761, 1.346, 0.971, 0.756),
            3.900, 0.35, 2.2, 0.013, 20.0,
        )

        fun tyreRadius(tyre: String): Double? {
            val m = Regex("""(\d{3})\s*/\s*(\d{2})\s*Z?R?\s*(\d{2}(\.\d)?)""", RegexOption.IGNORE_CASE).find(tyre.trim()) ?: return null
            val width = m.groupValues[1].toDouble()
            val aspect = m.groupValues[2].toDouble()
            val rim = m.groupValues[3].toDouble()
            // A loaded tyre rolls on about 97% of its unloaded radius.
            return (rim * 25.4 / 2 + width * aspect / 100) / 1000 * 0.97
        }

        fun decode(name: String, text: String): CarProfile? {
            val m = text.split(';').mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            fun d(k: String) = m[k]?.toDoubleOrNull()
            return CarProfile(
                name, d("mass") ?: return null, m["tyre"] ?: return null,
                m["gears"]?.split('/')?.mapNotNull { it.toDoubleOrNull() } ?: return null,
                d("final") ?: return null, d("cd") ?: return null, d("area") ?: return null,
                d("crr") ?: return null, d("loss") ?: return null, d("speed") ?: 0.0,
            )
        }
    }
}

// ---- timer ------------------------------------------------------------------------------

/** One timed mark: how long it took and, for distances, the trap speed in km/h. */
data class Mark(val label: String, val seconds: Double, val trapKmh: Double? = null)

data class DragResult(
    val marks: List<Mark>,
    val peakKmh: Double,
    val distanceM: Double,
    /** Reached the quarter mile; false if the run ended early. */
    val complete: Boolean,
    val rollout: Boolean,
    val samplesPerSecond: Double,
    val startedAtMillis: Long,
    /** Seconds from launch, and km/h, of every sample. */
    val samples: List<Pair<Double, Double>>,
) {
    fun mark(label: String) = marks.firstOrNull { it.label == label }
}

/**
 * Times a run from standstill from the ECU's vehicle speed: 0-60 mph and 0-100 km/h from the moment
 * the car moves, and the drag-strip distances from where it has rolled one foot, as at a strip.
 */
class DragTimer(private val rolloutM: Double = FOOT, private val speedFactor: Double = 1.0) {
    enum class Phase { STOP_FIRST, READY, RUNNING, DONE }

    var phase = Phase.STOP_FIRST
        private set
    var elapsed = 0.0
        private set
    var distance = 0.0
        private set
    var kmh = 0.0
        private set
    var result: DragResult? = null
        private set

    private var lastStopped = Double.NaN
    private var t0 = 0.0
    private val t = ArrayList<Double>()
    private val v = ArrayList<Double>() // m/s
    private val d = ArrayList<Double>()
    private var peak = 0.0
    private var startedAt = 0L

    /** [seconds] on any steady clock. */
    fun feed(seconds: Double, speedKmh: Double, wallMillis: Long = System.currentTimeMillis()) {
        if (speedKmh.isNaN()) return
        kmh = speedKmh * speedFactor
        when (phase) {
            Phase.STOP_FIRST, Phase.READY -> {
                if (kmh < 0.5) { phase = Phase.READY; lastStopped = seconds; return }
                if (phase == Phase.STOP_FIRST) return
                // Moving: the launch was between the last stopped sample and this one.
                phase = Phase.RUNNING
                startedAt = wallMillis
                t0 = lastStopped
                t += t0; v += 0.0; d += 0.0
                add(seconds)
            }
            Phase.RUNNING -> add(seconds)
            Phase.DONE -> Unit
        }
    }

    private fun add(seconds: Double) {
        val ms = kmh / 3.6
        // The first moving sample says the car was already rolling: start where a steady pull from
        // the last stopped sample would have begun, using the next samples to find the slope.
        if (t.size == 2) refineLaunch()
        val dt = seconds - t.last()
        if (dt <= 0) return
        d += d.last() + (v.last() + ms) / 2 * dt
        t += seconds; v += ms
        peak = max(peak, kmh)
        elapsed = seconds - t0
        distance = d.last()
        when {
            distance >= QUARTER + rolloutM -> finish(true)
            kmh < peak - 8 && peak > 20 -> finish(false)
            elapsed > 60 -> finish(false)
        }
    }

    private fun refineLaunch() {
        // Samples: [launch guess, first moving]. Back-project the first moving one at the average
        // acceleration it implies from the launch guess; keep the guess if that's earlier.
        val tFirst = t[1]
        val vFirst = v[1]
        if (vFirst <= 0) return
        val a = vFirst / max(tFirst - t[0], 1e-3)
        val back = tFirst - vFirst / max(a, 1.0)
        if (back > t[0]) { t[0] = back; t0 = back; d[1] = vFirst / 2 * (tFirst - back) }
    }

    fun cancel() { if (phase == Phase.RUNNING) finish(false) else phase = Phase.DONE }

    private fun timeAtDistance(x: Double): Double? {
        for (i in 1 until d.size) if (d[i] >= x) {
            val f = (x - d[i - 1]) / max(d[i] - d[i - 1], 1e-9)
            return t[i - 1] + f * (t[i] - t[i - 1])
        }
        return null
    }

    private fun timeAtSpeed(ms: Double): Double? {
        for (i in 1 until v.size) if (v[i] >= ms) {
            val f = (ms - v[i - 1]) / max(v[i] - v[i - 1], 1e-9)
            return t[i - 1] + f * (t[i] - t[i - 1])
        }
        return null
    }

    private fun finish(complete: Boolean) {
        phase = Phase.DONE
        val marks = ArrayList<Mark>()
        timeAtSpeed(60 * PerfUnits.MPH / 3.6)?.let { marks += Mark("0-60 mph", it - t0) }
        timeAtSpeed(100 / 3.6)?.let { marks += Mark("0-100 km/h", it - t0) }
        val start = if (rolloutM > 0) timeAtDistance(rolloutM) else t0
        if (start != null) for ((label, metres, trap) in STRIP) {
            val end = timeAtDistance(rolloutM + metres) ?: continue
            // A strip's trap speed is the average over the last 66 ft before the line.
            val trapKmh = if (trap) timeAtDistance(rolloutM + metres - TRAP)?.let { TRAP / (end - it) * 3.6 } else null
            marks += Mark(label, end - start, trapKmh)
        }
        val span = t.last() - t.first()
        result = DragResult(
            marks, peak, distance, complete, rolloutM > 0, if (span > 0) (t.size - 1) / span else 0.0,
            startedAt, t.indices.map { (t[it] - t0) to v[it] * 3.6 },
        )
    }

    companion object {
        const val FOOT = 0.3048
        const val QUARTER = 402.336
        const val TRAP = 20.1168 // 66 ft
        val STRIP = listOf(
            Triple("60 ft", 18.288, false), Triple("330 ft", 100.584, false), Triple("1/8 mile", 201.168, true),
            Triple("1000 ft", 304.8, false), Triple("1/4 mile", QUARTER, true),
        )
    }
}

// ---- road dyno ------------------------------------------------------------------------------

/**
 * One sample of a pull. Missing values are NaN. [throttle] is how far the driver asks for: the
 * accelerator pedal where the ECU gives it, otherwise the throttle plate. [plate] is the plate.
 */
data class DynoSample(
    val seconds: Double, val rpm: Double, val kmh: Double, val throttle: Double,
    val iatC: Double = Double.NaN, val atmKpa: Double = Double.NaN, val afr: Double = Double.NaN, val boostPsi: Double = Double.NaN,
    val plate: Double = Double.NaN,
)

/**
 * Collects one full-throttle pull in a single gear. Use the accelerator pedal for [DynoSample.throttle]
 * where possible: on a drive-by-wire Subaru the ECU opens the throttle plate fully at part pedal and
 * moves it on its own, so the plate says little about what the driver is doing.
 */
class DynoPull(private val startThrottle: Double = 90.0, private val minRpm: Double = 1500.0) {
    enum class Phase { WAITING, PULLING, DONE }

    var phase = Phase.WAITING
        private set
    val samples = ArrayList<DynoSample>()
    /** Why the pull ended, for the Log. */
    var endReason = ""
        private set
    private var peakRpm = 0.0
    // An end must be seen twice in a row, so one odd reading doesn't cut a pull short.
    private var pendingEnd: String? = null

    fun feed(s: DynoSample) {
        when (phase) {
            Phase.WAITING -> if (s.throttle >= startThrottle && s.rpm >= minRpm) { phase = Phase.PULLING; samples += s; peakRpm = s.rpm }
            Phase.PULLING -> {
                // Ends when the throttle is lifted, the clutch goes in or a shift drops the revs.
                val end = when {
                    s.throttle < startThrottle - 15 -> "throttle dropped to ${s.throttle.toInt()} %"
                    s.rpm < peakRpm - 300 -> "rpm dropped from ${peakRpm.toInt()} to ${s.rpm.toInt()} (clutch, shift or wheelspin)"
                    s.seconds - samples.first().seconds > 40 -> "it reached the 40 s limit"
                    else -> null
                }
                if (end != null && (pendingEnd != null || end.startsWith("it reached"))) {
                    phase = Phase.DONE
                    endReason = end
                    return
                }
                pendingEnd = end
                if (end != null) return
                samples += s
                peakRpm = max(peakRpm, s.rpm)
            }
            Phase.DONE -> Unit
        }
    }

    fun stop() { if (phase != Phase.DONE) endReason = "it was stopped"; phase = Phase.DONE }
}

data class DynoResult(
    val car: CarProfile,
    val gear: Int,
    val rpm: List<Double>,
    /** Wheel power, kW, and torque at the wheels referred to the engine (wheel power / engine speed), N·m. */
    val kw: List<Double>,
    val nm: List<Double>,
    val afr: List<Double>,
    val boostPsi: List<Double>,
    val airDensity: Double,
    val correction: Double,
    val correctionName: String,
    val iatC: Double,
    val atmKpa: Double,
    val startedAtMillis: Long,
    val samples: List<DynoSample>,
    /** Where [afr] came from, as named on the sheet: the ECU's front sensor or a wideband plugin. */
    val afrSource: String = FRONT_SENSOR,
) {
    companion object {
        const val FRONT_SENSOR = "front sensor"
    }

    val peakKw get() = kw.maxOrNull() ?: 0.0
    val peakKwRpm get() = rpm.getOrNull(kw.indexOf(peakKw)) ?: 0.0
    val peakNm get() = nm.maxOrNull() ?: 0.0
    val peakNmRpm get() = rpm.getOrNull(nm.indexOf(peakNm)) ?: 0.0
    /** Engine power estimated from the wheel figure and the car's drivetrain loss. */
    val crankKw get() = peakKw / (1 - car.lossPercent / 100)
}

object DynoCalc {
    private const val G = 9.80665

    /** The gear in use, from the ratio of rpm to speed, or null if speed isn't there to tell. */
    fun gearOf(samples: List<DynoSample>, car: CarProfile): Int? {
        val ratios = samples.filter { it.kmh > 15 && !it.kmh.isNaN() }.map { it.rpm / (it.kmh * (1 + car.speedCorrection / 100)) }.sorted()
        if (ratios.size < 5) return null
        val median = ratios[ratios.size / 2]
        return car.gears.indices.map { it + 1 }.minByOrNull { g -> abs((car.rpmPerKmh(g) ?: 1e9) - median) }
    }

    /**
     * Works out the curves of a pull. Speed comes from rpm through the gearing, so it's as smooth as
     * the rpm signal; power is what it takes to accelerate the car (and its spinning parts) plus air
     * and rolling resistance at that speed.
     */
    fun compute(
        whole: List<DynoSample>, car: CarProfile, gearChoice: Int?, sae: Boolean,
        startedAt: Long = System.currentTimeMillis(), afrSource: String = DynoResult.FRONT_SENSOR,
    ): Result<DynoResult> = runCatching {
        // Time held against the rev limiter adds nothing and would make the curves droop: end where
        // the revs first reach the top.
        val top = whole.maxOfOrNull { it.rpm } ?: 0.0
        val pull = whole.take(whole.indexOfFirst { it.rpm >= top - 50 } + 1)
        require(pull.size >= 20) { "The pull was too short. Hold full throttle from about 2500 rpm to near the limiter." }
        val span = pull.maxOf { it.rpm } - pull.minOf { it.rpm }
        require(span >= 1500) { "The pull covered only ${span.toInt()} rpm; at least 1500 is needed." }
        val gear = gearChoice ?: gearOf(pull, car) ?: error("Choose the gear: the ECU's speed wasn't there to tell it.")
        val ratio = (car.gears.getOrNull(gear - 1) ?: error("This car has no gear $gear.")) * car.finalDrive
        val r = car.radius() ?: error("Check the tyre size in the car profile.")

        val iat = pull.map { it.iatC }.filter { !it.isNaN() }.average().takeIf { !it.isNaN() } ?: 20.0
        val atm = pull.map { it.atmKpa }.filter { !it.isNaN() }.average().takeIf { !it.isNaN() } ?: 101.325
        val rho = atm * 1000 / (287.05 * (iat + 273.15))
        // SAE J1349, taking dry air at the intake temperature.
        val cf = if (sae) (1.18 * (99.0 / atm) * sqrt((iat + 273.15) / 298.0) - 0.18).coerceIn(0.9, 1.2) else 1.0

        val mEff = car.massKg * (1.04 + 0.0025 * ratio * ratio)
        val toMs = 2 * PI * r / (60 * ratio)
        val ts = pull.map { it.seconds }
        val rpm = pull.map { it.rpm }
        val power = ArrayList<Pair<Double, Double>>()
        for (i in pull.indices) {
            val slope = slopeAt(ts, rpm, i, 0.35) ?: continue
            val v = rpm[i] * toMs
            val a = slope * toMs
            val force = mEff * a + 0.5 * rho * car.cd * car.areaM2 * v * v + car.rollingResistance * car.massKg * G
            power += rpm[i] to force * v * cf
        }
        require(power.size >= 10) { "Not enough steady samples in the pull." }

        // Averaged in 100 rpm steps, then lightly smoothed.
        val lo = (power.minOf { it.first } / 100).toInt() + 1
        val hi = (power.maxOf { it.first } / 100).toInt()
        val bins = (lo..hi).mapNotNull { b ->
            val inBin = power.filter { (it.first / 100).toInt() == b }
            if (inBin.isEmpty()) null else b * 100.0 + 50 to inBin.map { it.second }.average()
        }
        require(bins.size >= 8) { "The pull covered too few rpm steps." }
        val smooth = bins.indices.map { i -> (maxOf(0, i - 1)..minOf(bins.lastIndex, i + 1)).map { bins[it].second }.average() }
        val kw = smooth.map { it / 1000 }
        val nm = bins.indices.map { smooth[it] / (bins[it].first * 2 * PI / 60) }
        fun perBin(f: (DynoSample) -> Double) = bins.map { (c, _) ->
            pull.filter { abs(it.rpm - c) < 50 && !f(it).isNaN() }.map(f).takeIf { it.isNotEmpty() }?.average() ?: Double.NaN
        }
        DynoResult(
            car, gear, bins.map { it.first }, kw, nm, perBin { it.afr }, perBin { it.boostPsi }, rho, cf,
            if (sae) "SAE J1349" else "Uncorrected", iat, atm, startedAt, whole, afrSource,
        )
    }

    /** d(rpm)/dt at sample [i], from a straight line fitted over ±[window] seconds. */
    private fun slopeAt(t: List<Double>, y: List<Double>, i: Int, window: Double): Double? {
        var n = 0; var st = 0.0; var sy = 0.0; var stt = 0.0; var sty = 0.0
        for (j in t.indices) {
            val dt = t[j] - t[i]
            if (abs(dt) > window) continue
            n++; st += dt; sy += y[j]; stt += dt * dt; sty += dt * y[j]
        }
        // A fit needs samples on both sides of this one.
        if (n < 6 || t[i] - t.first() < window * 0.5 || t.last() - t[i] < window * 0.5) return null
        val den = n * stt - st * st
        return if (abs(den) < 1e-12) null else (n * sty - st * sy) / den
    }

    fun hp(kw: Double) = kw / 0.745699872
    fun lbft(nm: Double) = nm * 0.737562149
}
