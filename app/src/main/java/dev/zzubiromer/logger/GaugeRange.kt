package dev.zzubiromer.logger

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * The scale of a dial. RomRaider's definition gives one for only some parameters (none for
 * engine speed, for instance); the others get a usual one for their units, which grows if the
 * values seen go past it. These scales place the needle only: they set no automatic redline.
 */
object GaugeRange {
    /** A scale set by the user: its two ends as text, or null if they don't make one. */
    fun parse(min: String, max: String): Pair<Double, Double>? {
        val lo = Alarm.parseThreshold(min) ?: return null
        val hi = Alarm.parseThreshold(max) ?: return null
        return if (hi > lo) lo to hi else null
    }

    fun encode(scale: Pair<Double, Double>) = "${scale.first}|${scale.second}"

    fun decode(text: String): Pair<Double, Double>? =
        parse(text.substringBefore('|'), text.substringAfter('|', ""))

    /** The definition's scale as it is, or a usual one stretched to fit [seen]. */
    fun of(name: String, units: String, min: Double?, max: Double?, seen: MinMax?): Pair<Double, Double> {
        if (min != null && max != null && max > min) return min to max
        var (lo, hi) = usual(name, units)
        if (seen != null) {
            if (seen.min.isFinite() && seen.min < lo) lo = -niceUp(-seen.min).coerceAtLeast(0.0)
            if (seen.max.isFinite() && seen.max > hi) hi = niceUp(seen.max)
        }
        return lo to hi
    }

    private val PER_PSI = mapOf(
        "psi" to 1.0, "bar" to 0.0689476, "kPa" to 6.89476, "hPa" to 68.9476,
        "mmHg" to 51.7149, "inHg" to 2.03602, "MPa" to 0.00689476,
    )

    private fun usual(name: String, units: String): Pair<Double, Double> {
        val n = name.lowercase()
        PER_PSI[units.substringBefore(' ')]?.let { perPsi ->
            val (lo, hi) = when {
                "error" in n -> -20.0 to 20.0
                "absolute" in units || "absolute" in n -> 0.0 to 40.0
                else -> -15.0 to 30.0
            }
            return lo * perPsi to hi * perPsi
        }
        return when (units) {
            "rpm" -> 0.0 to 8000.0
            "%" -> if (listOf("correction", "learning", "trim", "error").any { it in n }) -25.0 to 25.0 else 0.0 to 100.0
            "absolute %" -> -50.0 to 50.0
            "multiplier" -> 0.0 to 1.0
            "g/rev" -> 0.0 to 4.0
            "g/s" -> 0.0 to 300.0
            "AFR", "estimated AFR" -> 10.0 to 20.0
            "Lambda", "fuel-air equivalence ratio" -> 0.5 to 1.5
            "V", "volts" -> 0.0 to 5.0
            "ms" -> 0.0 to 20.0
            "C" -> -20.0 to 120.0
            "F" -> 0.0 to 240.0
            "degrees" -> -20.0 to 60.0
            "gear", "position" -> 0.0 to 6.0
            "A" -> 0.0 to 10.0
            "Nm" -> 0.0 to 500.0
            "mph" -> 0.0 to 160.0
            "km/h" -> 0.0 to 260.0
            else -> 0.0 to 1.0
        }
    }

    /** The next round number at or above a positive [v]: 1, 2, 2.5, 5 or 10 times a power of ten. */
    fun niceUp(v: Double): Double {
        if (!v.isFinite() || v <= 0) return 0.0
        val p = 10.0.pow(floor(log10(abs(v))))
        return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= v * (1 - 1e-9) }
    }
}
