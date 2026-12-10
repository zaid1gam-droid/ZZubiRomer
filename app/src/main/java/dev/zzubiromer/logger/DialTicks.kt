package dev.zzubiromer.logger

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Where a dial's marks go: positions along the scale (0..1), the major ones with their number. */
class DialTicks(val major: List<Pair<Float, String>>, val minor: List<Float>) {
    companion object {
        fun of(min: Double, max: Double): DialTicks {
            val span = max - min
            if (!span.isFinite() || span <= 0) return DialTicks(emptyList(), emptyList())
            val raw = span / 7
            val p = 10.0.pow(floor(log10(raw)))
            val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= raw * (1 - 1e-9) }
            val values = between(min, max, step)
            val small = step / 5
            val major = values.map { ((it - min) / span).toFloat() to label(it, step, maxOf(abs(min), abs(max))) }
            val minor = between(min, max, small).map { ((it - min) / span).toFloat() }
                .filter { m -> major.none { abs(it.first - m) < 1e-4 } }
            return DialTicks(major, minor)
        }

        private fun between(min: Double, max: Double, step: Double): List<Double> {
            val first = ceil(min / step - 1e-6).toLong()
            val last = floor(max / step + 1e-6).toLong()
            return (first..minOf(last, first + 200)).map { it * step }
        }

        private fun label(v: Double, step: Double, biggest: Double): String {
            if (biggest >= 1e9) return if (abs(v) < step * 1e-6) "0" else String.format(Locale.US, "%.0e", v)
            val (div, suffix) = when { biggest >= 1e6 -> 1e6 to "M"; biggest >= 2000 -> 1e3 to "k"; else -> 1.0 to "" }
            val x = v / div
            if (abs(x) < step / div * 1e-6) return "0"
            var decimals = 0
            while (decimals < 4 && abs((step / div) * 10.0.pow(decimals) - Math.rint((step / div) * 10.0.pow(decimals))) > 1e-6) decimals++
            return String.format(Locale.US, "%.${decimals}f", x) + suffix
        }
    }
}
