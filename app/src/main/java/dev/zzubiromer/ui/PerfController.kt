package dev.zzubiromer.ui

import android.app.Application
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.BoostSource
import dev.zzubiromer.logger.CarProfile
import dev.zzubiromer.logger.DragResult
import dev.zzubiromer.logger.DragTimer
import dev.zzubiromer.logger.DynoCalc
import dev.zzubiromer.logger.DynoPull
import dev.zzubiromer.logger.DynoCompare
import dev.zzubiromer.logger.DynoResult
import dev.zzubiromer.logger.DynoRun
import dev.zzubiromer.logger.DynoSample
import dev.zzubiromer.logger.PerfUnits
import dev.zzubiromer.logger.Reading
import dev.zzubiromer.logger.external.ExternalPlugins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PerfMode { NONE, TIMER, DYNO }

/** What the Performance tab shows while a run is armed. */
data class PerfLive(
    val mode: PerfMode = PerfMode.NONE,
    val status: String = "",
    val kmh: Double = Double.NaN,
    val rpm: Double = Double.NaN,
    val elapsed: Double = 0.0,
    val distance: Double = 0.0,
)

/**
 * The Performance tab's timer and road dyno, and the car profiles the dyno needs. The engine
 * polls [needs] while a run is armed and hands every sample to [feed].
 */
class PerfController(
    private val app: Application,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
) {
    // ---- cars ----
    private val _cars = MutableStateFlow(loadCars())
    val cars: StateFlow<List<CarProfile>> = _cars.asStateFlow()
    private val _carName = MutableStateFlow(prefs.getString(CAR_KEY, null) ?: _cars.value.first().name)
    val carName: StateFlow<String> = _carName.asStateFlow()
    val car: CarProfile get() = _cars.value.firstOrNull { it.name == _carName.value } ?: _cars.value.first()

    private fun loadCars(): List<CarProfile> {
        val saved = prefs.all.filterKeys { it.startsWith(CAR_PREFIX) }
            .mapNotNull { (k, v) -> (v as? String)?.let { CarProfile.decode(k.removePrefix(CAR_PREFIX), it) } }
        return saved.sortedBy { it.name.lowercase() }.ifEmpty { listOf(CarProfile.STI) }
    }

    fun selectCar(name: String) { _carName.value = name; prefs.edit().putString(CAR_KEY, name).apply() }

    fun saveCar(c: CarProfile, oldName: String?) {
        val edit = prefs.edit()
        if (oldName != null && oldName != c.name) edit.remove(CAR_PREFIX + oldName)
        // The built-in example is stored too once any car is saved, so it doesn't vanish.
        if (prefs.all.keys.none { it.startsWith(CAR_PREFIX) }) _cars.value.forEach { edit.putString(CAR_PREFIX + it.name, it.encode()) }
        if (oldName != null && oldName != c.name) edit.remove(CAR_PREFIX + oldName)
        edit.putString(CAR_PREFIX + c.name, c.encode()).apply()
        _cars.value = loadCars()
        selectCar(c.name)
    }

    fun deleteCar(name: String) {
        if (_cars.value.size <= 1) return
        prefs.edit().remove(CAR_PREFIX + name).apply()
        if (prefs.all.keys.none { it.startsWith(CAR_PREFIX) }) _cars.value.filter { it.name != name }.forEach { prefs.edit().putString(CAR_PREFIX + it.name, it.encode()).apply() }
        _cars.value = loadCars()
        if (_carName.value == name) selectCar(_cars.value.first().name)
    }

    /** For saving in a profile, and putting back from one. */
    fun carsForProfile(): Map<String, String> = _cars.value.associate { it.name to it.encode() }
    fun selectedForProfile() = _carName.value

    fun loadFromProfile(cars: Map<String, String>, selected: String?) {
        if (cars.isEmpty()) return
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(CAR_PREFIX) }.forEach { edit.remove(it) }
        cars.forEach { (n, e) -> if (CarProfile.decode(n, e) != null) edit.putString(CAR_PREFIX + n, e) }
        edit.apply()
        _cars.value = loadCars()
        selectCar(selected?.takeIf { s -> _cars.value.any { it.name == s } } ?: _cars.value.first().name)
    }

    // ---- settings ----
    private val _gear = MutableStateFlow(prefs.getInt("dynoGear", 0))
    /** The dyno's gear, or 0 to tell it from rpm and speed. */
    val gear: StateFlow<Int> = _gear.asStateFlow()
    fun setGear(g: Int) { _gear.value = g; prefs.edit().putInt("dynoGear", g).apply() }

    private val _metric = MutableStateFlow(prefs.getBoolean("dynoMetric", false))
    /** kW and N·m, rather than hp and lb-ft. */
    val metric: StateFlow<Boolean> = _metric.asStateFlow()
    fun setMetric(on: Boolean) { _metric.value = on; prefs.edit().putBoolean("dynoMetric", on).apply(); recompute() }

    private val _sae = MutableStateFlow(prefs.getBoolean("dynoSae", false))
    val sae: StateFlow<Boolean> = _sae.asStateFlow()
    fun setSae(on: Boolean) { _sae.value = on; prefs.edit().putBoolean("dynoSae", on).apply(); recompute() }

    private val _afrSource = MutableStateFlow(prefs.getString("dynoAfr", "").orEmpty())
    /** Where the dyno's A/F ratio comes from: "" for the ECU's front sensor, or a wideband plugin's sensor id. */
    val afrSource: StateFlow<String> = _afrSource.asStateFlow()
    fun setAfrSource(id: String) { _afrSource.value = id; prefs.edit().putString("dynoAfr", id).apply() }

    // ---- runs ----
    private val _live = MutableStateFlow(PerfLive())
    val live: StateFlow<PerfLive> = _live.asStateFlow()
    private val _slip = MutableStateFlow<DragResult?>(null)
    val slip: StateFlow<DragResult?> = _slip.asStateFlow()
    private val _dyno = MutableStateFlow<DynoResult?>(null)
    val dyno: StateFlow<DynoResult?> = _dyno.asStateFlow()
    private val _note = MutableStateFlow<Pair<Boolean, String>?>(null)
    /** The last message to show: whether it was good news, and the text. */
    val note: StateFlow<Pair<Boolean, String>?> = _note.asStateFlow()
    private val _dynoProblem = MutableStateFlow<String?>(null)
    /** Why the last pull couldn't be worked out; its readings can still be saved. */
    val dynoProblem: StateFlow<String?> = _dynoProblem.asStateFlow()

    @Volatile private var timer: DragTimer? = null
    @Volatile private var pull: DynoPull? = null
    private var pullCar: CarProfile? = null
    private var pullGear: Int? = null
    /** Whether the pull is judged by the accelerator pedal (true) or the throttle plate. */
    @Volatile private var usePedal = false
    /** The wideband plugin sensor giving the pull's A/F ratio, or null for the ECU's front sensor. */
    @Volatile private var pullAfr: LoggerParam.External? = null
    @Volatile private var boost = BoostSource(emptySet())
    private var t0 = 0L

    /** Parameter ids to read while a run is armed (none otherwise). */
    fun needs(): List<String> = when {
        timer != null -> listOf(SPEED, RPM)
        pull != null -> listOfNotNull(RPM, SPEED, PEDAL.takeIf { usePedal }, THROTTLE, IAT, ATM, AFR.takeIf { pullAfr == null }) + boost.needs()
        else -> emptyList()
    }

    /** The wideband plugin sensor to hand to [feed] while a pull is armed, if one was chosen. */
    fun externalNeeded(): LoggerParam.External? = if (pull != null) pullAfr else null

    /** Whether the armed run saves its own results: there's no Save button on a deck. */
    @Volatile private var saveRun = false

    /** [supported]: the connected ECU's parameter ids, or null if not connected. [save]: save the slip when the run ends. */
    fun armTimer(supported: Set<String>?, save: Boolean = false) {
        if (supported == null) { _note.value = false to "Connect first."; return }
        if (SPEED !in supported) { _note.value = false to "This ECU doesn't give Vehicle Speed, which the timer needs."; return }
        cancel(quiet = true)
        val c = car
        saveRun = save
        timer = DragTimer(speedFactor = 1 + c.speedCorrection / 100)
        t0 = System.nanoTime()
        _note.value = null
        _live.value = PerfLive(PerfMode.TIMER, "Stop the car first.")
        log("Timer armed")
    }

    /** Why the dyno can't be armed, or null if it can. */
    fun dynoBlock(supported: Set<String>?, pluginsOn: Set<String>): String? {
        if (supported == null) return "Connect first."
        val missing = listOf(RPM to "Engine Speed", THROTTLE to "Throttle Opening Angle").filter { it.first !in supported }
        if (missing.isNotEmpty()) return "This ECU doesn't give ${missing.joinToString { it.second }}, which the dyno needs."
        car.problems().firstOrNull()?.let { return "Check the car profile: $it." }
        val wideband = chosenWideband()
        if (wideband != null && wideband.plugin !in pluginsOn) {
            return "Turn on ${ExternalPlugins.plugin(wideband.plugin)?.name ?: wideband.plugin} under Plugins on the Connect page, " +
                "or choose the ECU's front sensor for the A/F ratio."
        }
        return null
    }

    private fun chosenWideband() = widebands().firstOrNull { it.id == _afrSource.value }

    /**
     * [pluginsOn]: the ids of the plugins turned on, for a wideband chosen as the A/F source. [save]: save the sheet when
     * the pull ends, or its readings if it can't be worked out.
     */
    fun armDyno(supported: Set<String>?, pluginsOn: Set<String> = emptySet(), save: Boolean = false) {
        dynoBlock(supported, pluginsOn)?.let { _note.value = false to it; return }
        val wideband = chosenWideband()
        cancel(quiet = true)
        saveRun = save
        pullCar = car
        pullGear = _gear.value.takeIf { it > 0 }
        usePedal = PEDAL in supported.orEmpty()
        pullAfr = wideband
        pullAfrName = wideband?.name ?: DynoResult.FRONT_SENSOR
        boost = BoostSource(supported.orEmpty())
        pull = DynoPull()
        _dynoProblem.value = null
        t0 = System.nanoTime()
        _note.value = null
        _live.value = PerfLive(PerfMode.DYNO, waitingText())
        log("Road dyno armed, judging full throttle by the " + (if (usePedal) "accelerator pedal" else "throttle plate") +
            ", A/F from the " + (wideband?.name ?: "ECU's front sensor"))
    }

    private fun waitingText() = "Ready. In ${pullGear?.let { "gear $it" } ?: "one gear"}, go to full throttle from about 2500 rpm and hold it to near the limiter."

    /** Stops a run: a dyno pull in progress is worked out with what it has. */
    fun cancel(quiet: Boolean = false) {
        val p = pull
        val t = timer
        timer = null
        pull = null
        if (p != null && p.phase == DynoPull.Phase.PULLING) { p.stop(); finishPull(p) }
        else if (t != null && t.phase == DragTimer.Phase.RUNNING) { t.cancel(); finishTimer(t) }
        else if (!quiet && (p != null || t != null)) log("Run cancelled")
        _live.value = PerfLive()
    }

    /** Runs on the polling thread for every sample. */
    fun feed(values: Map<String, Reading>) {
        val seconds = (System.nanoTime() - t0) / 1e9
        fun v(id: String) = values[id]?.takeIf { it.error == null && !it.value.isNaN() }
        val speed = v(SPEED)?.let { PerfUnits.kmh(it.value, it.units) } ?: Double.NaN
        val rpm = v(RPM)?.value ?: Double.NaN
        timer?.let { t ->
            t.feed(seconds, speed)
            _live.value = PerfLive(
                PerfMode.TIMER,
                when (t.phase) {
                    DragTimer.Phase.STOP_FIRST -> "Stop the car first."
                    DragTimer.Phase.READY -> "Ready. Timing starts when the car moves."
                    DragTimer.Phase.RUNNING -> "Running"
                    DragTimer.Phase.DONE -> "Done"
                },
                t.kmh, rpm, t.elapsed, t.distance,
            )
            if (t.phase == DragTimer.Phase.DONE) { timer = null; finishTimer(t); if (saveRun && t.result?.marks?.isNotEmpty() == true) saveSlip {} }
        }
        pull?.let { p ->
            val plate = v(THROTTLE)?.value ?: Double.NaN
            val atm = v(ATM)?.let { PerfUnits.kpa(it.value, it.units) } ?: Double.NaN
            val s = DynoSample(
                seconds, rpm, speed, if (usePedal) v(PEDAL)?.value ?: Double.NaN else plate,
                v(IAT)?.let { PerfUnits.celsius(it.value, it.units) } ?: Double.NaN,
                atm,
                v(pullAfr?.id ?: AFR)?.let { PerfUnits.afr(it.value, it.units) } ?: Double.NaN,
                boost.psi(atm) { id -> v(id)?.let { it.value to it.units } },
                plate,
            )
            if (s.rpm.isNaN() || s.throttle.isNaN()) return@let
            p.feed(s)
            _live.value = PerfLive(
                PerfMode.DYNO,
                when (p.phase) {
                    DynoPull.Phase.WAITING -> waitingText()
                    DynoPull.Phase.PULLING -> "Pulling: hold full throttle."
                    DynoPull.Phase.DONE -> "Working it out…"
                },
                speed, rpm, if (p.samples.isEmpty()) 0.0 else seconds - p.samples.first().seconds,
            )
            if (p.phase == DynoPull.Phase.DONE) {
                pull = null
                finishPull(p)
                if (saveRun) { if (_dynoProblem.value == null) saveDyno {} else saveReadings() }
            }
        }
    }

    private fun finishTimer(t: DragTimer) {
        val r = t.result ?: return
        _slip.value = r
        _live.value = PerfLive()
        val q = r.mark("1/4 mile")
        log("Timer: " + (q?.let { "1/4 mile ${"%.3f".format(Locale.US, it.seconds)} s" } ?: "ended at ${r.distanceM.toInt()} m") +
            (r.mark("0-100 km/h")?.let { ", 0-100 km/h ${"%.2f".format(Locale.US, it.seconds)} s" } ?: ""))
        _note.value = if (r.complete) true to "Run timed." else true to "The run ended before the quarter mile; the times reached are shown."
    }

    private var lastPull: List<DynoSample> = emptyList()
    private var lastPullStart = 0L
    /** What the last pull's A/F ratio came from, for its sheet. */
    private var pullAfrName = DynoResult.FRONT_SENSOR

    private fun finishPull(p: DynoPull) {
        if (p.samples.isNotEmpty()) {
            log("Road dyno: pull ended because ${p.endReason.ifEmpty { "it was stopped" }}, after " +
                "%.1f s, %d readings, %d to %d rpm".format(Locale.US, p.samples.last().seconds - p.samples.first().seconds,
                    p.samples.size, p.samples.minOf { it.rpm }.toInt(), p.samples.maxOf { it.rpm }.toInt()))
        }
        lastPull = ArrayList(p.samples)
        lastPullStart = System.currentTimeMillis()
        recompute(announce = true)
        _live.value = PerfLive() // after the result, so the one before it never shows again
    }

    /** Works the last pull out again, for instance after changing the correction. */
    private fun recompute(announce: Boolean = false) {
        val samples = lastPull
        if (samples.isEmpty()) return
        val c = pullCar ?: car
        DynoCalc.compute(samples, c, pullGear, _sae.value, lastPullStart, pullAfrName)
            .onSuccess {
                _dyno.value = it
                _dynoProblem.value = null
                if (announce) {
                    val m = _metric.value
                    log("Road dyno: " + if (m) "%.1f kW".format(Locale.US, it.peakKw) else "%.1f whp".format(Locale.US, DynoCalc.hp(it.peakKw)))
                    _note.value = true to "Pull worked out, in gear ${it.gear}."
                }
            }
            .onFailure {
                if (announce) {
                    val msg = it.message ?: "The pull couldn't be worked out."
                    _note.value = false to msg
                    _dynoProblem.value = msg
                    log("Road dyno: $msg")
                }
            }
    }

    // ---- saving ----
    private fun stamp(ms: Long) = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(ms))

    /** Saves the time slip picture and its readings; [then] gets the picture's address (null if it failed). */
    fun saveSlip(then: (Uri?) -> Unit) {
        val r = _slip.value ?: return
        save("time slip", then, key = r) {
            val name = "zzubiromerSlip_${stamp(r.startedAtMillis)}"
            SaveReport.save(app, "$name.csv", "text/csv", FOLDER) { it.write(PerfCsv.slip(r, car.name).toByteArray()) }
            SaveReport.save(app, "$name.png", "image/png", FOLDER) { png(PerfSheets.slip(app, r, car.name), it) }
        }
    }

    fun saveDyno(then: (Uri?) -> Unit) {
        val r = _dyno.value ?: return
        val metric = _metric.value
        save("dyno sheet", then, key = r to metric) {
            val name = "zzubiromerDyno_${stamp(r.startedAtMillis)}"
            SaveReport.save(app, "$name.csv", "text/csv", FOLDER) { it.write(PerfCsv.dyno(r).toByteArray()) }
            SaveReport.save(app, "$name.png", "image/png", FOLDER) { png(PerfSheets.dyno(app, r, metric), it) }
        }
    }

    /** Saves the readings of the last pull, also one that couldn't be worked out, to see what happened. */
    fun saveReadings() {
        val samples = lastPull
        if (samples.isEmpty()) return
        save("pull readings", {}) {
            SaveReport.save(app, "zzubiromerPull_${stamp(lastPullStart)}.csv", "text/csv", FOLDER) {
                it.write(PerfCsv.readings(samples, usePedal, pullAfrName).toByteArray())
            }
        }
    }

    // ---- comparing saved pulls ----
    private val _compare = MutableStateFlow<List<DynoRun>>(emptyList())
    /** Saved pulls picked to compare, oldest first; the first is the base the others are measured against. */
    val compare: StateFlow<List<DynoRun>> = _compare.asStateFlow()
    private val _compareAverage = MutableStateFlow(false)
    /** Whether the compare sheet also shows the pulls averaged. */
    val compareAverage: StateFlow<Boolean> = _compareAverage.asStateFlow()
    fun setCompareAverage(on: Boolean) { _compareAverage.value = on }

    /** Reads the dyno sheets' CSVs picked and adds them, up to [DynoCompare.MAX] pulls. */
    fun addCompare(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val problems = ArrayList<String>()
            val read = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val name = runCatching {
                        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }.getOrNull() ?: "file"
                    try {
                        val text = (app.contentResolver.openInputStream(uri) ?: error("$name couldn't be opened")).use { it.bufferedReader().readText() }
                        DynoCompare.parse(name, text)
                    } catch (e: Exception) { problems += (e.message ?: "$name couldn't be read"); null }
                }
            }
            val have = _compare.value
            val fresh = read.filter { r -> have.none { it.fileName == r.fileName && it.peakKw == r.peakKw } }.distinctBy { it.fileName to it.peakKw }
            val room = DynoCompare.MAX - have.size
            if (fresh.size > room) problems += "Only ${DynoCompare.MAX} pulls fit on one sheet; ${fresh.size - room.coerceAtLeast(0)} left out."
            _compare.value = DynoCompare.ordered(have + fresh.take(room.coerceAtLeast(0)))
            _note.value = if (problems.isNotEmpty()) false to problems.joinToString(" ") else null
        }
    }

    fun removeCompare(run: DynoRun) { _compare.value = _compare.value - run }
    fun clearCompare() { _compare.value = emptyList(); _compareAverage.value = false }

    /** The average shown on the compare sheet, if it's on and there are pulls to average. */
    fun compareAverageRun(): DynoRun? = if (_compareAverage.value) DynoCompare.average(_compare.value) else null

    fun saveCompare(then: (Uri?) -> Unit) {
        val runs = _compare.value
        if (runs.isEmpty()) return
        val avg = compareAverageRun()
        val metric = _metric.value
        save("compare sheet", then, key = Triple(runs, avg != null, metric)) {
            SaveReport.save(app, "zzubiromerCompare_${stamp(System.currentTimeMillis())}.png", "image/png", FOLDER) { png(PerfSheets.compare(app, runs, avg, metric), it) }
        }
    }

    private fun png(b: Bitmap, out: java.io.OutputStream) = check(b.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Could not write the picture" }

    /**
     * What has been saved already, so a second tap of Save (or Share after Save) reuses the
     * files instead of writing copies. Keys: a slip result, or a dyno result with its units.
     */
    private val savedUris = HashMap<Any, Uri>()
    private val _saved = MutableStateFlow<Set<Any>>(emptySet())
    val saved: StateFlow<Set<Any>> = _saved

    private fun save(what: String, then: (Uri?) -> Unit, key: Any? = null, block: () -> Uri) {
        scope.launch {
            key?.let { savedUris[it] }?.let { then(it); return@launch }
            val uri = try { withContext(Dispatchers.IO) { block() } } catch (e: Exception) {
                _note.value = false to "Could not save the $what: ${e.message}"; null
            }
            if (uri != null) {
                _note.value = true to "Saved the $what to Download/ZZubiRomer/performance."
                log("Saved the $what")
                if (key != null) { savedUris[key] = uri; _saved.value = savedUris.keys.toSet() }
            }
            then(uri)
        }
    }

    companion object {
        const val SPEED = "P9"
        const val RPM = "P8"
        const val THROTTLE = "P13"
        const val PEDAL = "P30"
        const val IAT = "P11"
        const val ATM = "P24"
        const val AFR = "P58"

        const val FOLDER = "ZZubiRomer/performance"
        private const val CAR_PREFIX = "car_"
        private const val CAR_KEY = "carSelected"

        /** Plugin sensors that measure the mixture (they can show gasoline AFR), for the dyno's A/F line. */
        fun widebands(): List<LoggerParam.External> =
            ExternalPlugins.sensors.filter { s -> s.conversions.any { it.units == GASOLINE } }

        /** Which of [sensor]'s units to read it in for the dyno: gasoline AFR. */
        fun afrUnit(sensor: LoggerParam.External): Int =
            sensor.conversions.indexOfFirst { it.units == GASOLINE }.coerceAtLeast(0)

        private const val GASOLINE = "AFR Gasoline"
    }
}

/** The readings behind a time slip or dyno sheet, for a spreadsheet. */
object PerfCsv {
    private fun f(v: Double, d: Int) = if (v.isNaN()) "" else String.format(Locale.US, "%.${d}f", v)

    fun slip(r: DragResult, car: String) = buildString {
        append("Time slip,$car\r\n")
        append("Started,${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(r.startedAtMillis))}\r\n")
        append("Rollout,${if (r.rollout) "1 ft" else "none"}\r\nComplete,${if (r.complete) "Yes" else "No"}\r\n\r\n")
        append("Mark,Seconds,Trap km/h,Trap mph\r\n")
        r.marks.forEach { append("${it.label},${f(it.seconds, 3)},${it.trapKmh?.let { k -> f(k, 2) } ?: ""},${it.trapKmh?.let { k -> f(k / PerfUnits.MPH, 2) } ?: ""}\r\n") }
        append("Peak km/h,${f(r.peakKmh, 1)}\r\n\r\nSeconds from launch,km/h\r\n")
        r.samples.forEach { (t, v) -> append("${f(t, 3)},${f(v, 1)}\r\n") }
    }

    fun dyno(r: DynoResult) = buildString {
        append("Road dyno,${r.car.name}\r\nGear,${r.gear}\r\nCorrection,${r.correctionName},${f(r.correction, 3)}\r\n")
        append("Started,${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(r.startedAtMillis))}\r\n")
        append("Car,${r.car.encode().replace(';', ' ')}\r\n\r\n")
        append("RPM,kW,hp,Nm,lb-ft,AFR (${r.afrSource.replace(",", " ")}),Boost psi\r\n")
        r.rpm.indices.forEach { i ->
            append("${f(r.rpm[i], 0)},${f(r.kw[i], 1)},${f(DynoCalc.hp(r.kw[i]), 1)},${f(r.nm[i], 1)},${f(DynoCalc.lbft(r.nm[i]), 1)},${f(r.afr[i], 2)},${f(r.boostPsi[i], 2)}\r\n")
        }
        append("\r\n").append(table(r.samples, r.afrSource))
    }

    fun readings(samples: List<DynoSample>, pedal: Boolean, afrSource: String = DynoResult.FRONT_SENSOR) = buildString {
        append("Pull readings,full throttle judged by the ${if (pedal) "accelerator pedal" else "throttle plate"}\r\n\r\n")
        append(table(samples, afrSource))
    }

    /** [afrSource] names where the A/F came from, as the sheet does: the ECU's front sensor or a wideband plugin. */
    private fun table(samples: List<DynoSample>, afrSource: String) = buildString {
        append("Seconds,RPM,km/h,Full-throttle %,Throttle plate %,Intake C,Air kPa,AFR (${afrSource.replace(",", " ")}),Boost psi\r\n")
        samples.forEach { s -> append("${f(s.seconds, 3)},${f(s.rpm, 2)},${f(s.kmh, 0)},${f(s.throttle, 1)},${f(s.plate, 1)},${f(s.iatC, 0)},${f(s.atmKpa, 1)},${f(s.afr, 2)},${f(s.boostPsi, 2)}\r\n") }
    }
}
