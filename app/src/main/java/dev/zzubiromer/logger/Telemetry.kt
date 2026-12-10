package dev.zzubiromer.logger

import java.util.concurrent.ConcurrentHashMap

/** A user-set alarm on one parameter (in one set of units). */
data class Alarm(val enabled: Boolean, val above: Boolean, val threshold: Double, val sound: Boolean) {
    /** Strictly past the threshold, as in RomRaider; a missing value never triggers. */
    fun triggered(value: Double): Boolean =
        enabled && !value.isNaN() && if (above) value > threshold else value < threshold

    fun encode() = "$enabled|$above|$threshold|$sound"

    companion object {
        fun decode(text: String): Alarm? {
            val p = text.split('|')
            if (p.size != 4) return null
            val threshold = p[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            return Alarm(p[0].toBoolean(), p[1].toBoolean(), threshold, p[3].toBoolean())
        }

        /** Reads a typed threshold, allowing a decimal comma and a Unicode minus sign. */
        fun parseThreshold(text: String): Double? =
            text.trim().replace(',', '.').replace('−', '-')
                .takeIf { it.matches(Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)")) }
                ?.toDoubleOrNull()
    }
}

data class MinMax(val min: Double, val max: Double)

/** Points of a line; NaN values are breaks in it. Times are milliseconds. */
class Points(val size: Int, val times: LongArray, val values: FloatArray)

/** The most recent samples of one parameter, in a ring that grows up to [capacity]. */
class Series(private val capacity: Int = 16384) {
    private var t = LongArray(256)
    private var v = FloatArray(256)
    private var start = 0
    private var count = 0

    @Synchronized fun add(time: Long, value: Double) {
        if (count == t.size && count < capacity) {
            val n = minOf(capacity, count * 2)
            val t2 = LongArray(n)
            val v2 = FloatArray(n)
            for (i in 0 until count) { t2[i] = timeAt(i); v2[i] = valueAt(i) }
            t = t2; v = v2; start = 0
        }
        if (count == t.size) {
            t[start] = time; v[start] = value.toFloat()
            start = (start + 1) % t.size
        } else {
            val i = (start + count) % t.size
            t[i] = time; v[i] = value.toFloat()
            count++
        }
    }

    /** When the newest sample was taken, or null if there is none. */
    @Synchronized fun lastTime(): Long? = if (count == 0) null else timeAt(count - 1)

    private fun timeAt(i: Int) = t[(start + i) % t.size]
    private fun valueAt(i: Int) = v[(start + i) % t.size]

    @Synchronized fun copy(): Series {
        val s = Series(capacity)
        s.t = t.copyOf(); s.v = v.copyOf(); s.start = start; s.count = count
        return s
    }

    /** Index of the first sample at or after [time]. */
    private fun lowerBound(time: Long): Int {
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (timeAt(mid) < time) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The last value at or before [time], or NaN if there is none within [GAP_MS]. */
    @Synchronized fun valueBefore(time: Long): Float {
        val i = lowerBound(time + 1) - 1
        return if (i < 0 || time - timeAt(i) > GAP_MS) Float.NaN else valueAt(i)
    }

    /**
     * Samples in [from]..[to], thinned to each time step's lowest and highest so a brief
     * spike always shows. Steps are aligned to absolute time, so a moving graph doesn't
     * shimmer. The sample just before [from] is included so the line reaches the edge.
     */
    @Synchronized fun points(from: Long, to: Long, stepMs: Long): Points {
        val first = (lowerBound(from) - 1).coerceAtLeast(0)
        val end = lowerBound(to + 1)
        val times = LongArray((end - first).coerceAtLeast(0) * 2)
        val values = FloatArray(times.size)
        var n = 0
        fun put(time: Long, value: Float) { times[n] = time; values[n] = value; n++ }
        var i = first
        var lastTime = Long.MIN_VALUE
        while (i < end) {
            // A pause in the data is a break, not a straight line across it.
            if (lastTime != Long.MIN_VALUE && timeAt(i) - lastTime > GAP_MS) put(timeAt(i), Float.NaN)
            val bucket = Math.floorDiv(timeAt(i), stepMs)
            var lo = -1
            var hi = -1
            var gap = -1
            var j = i
            while (j < end && Math.floorDiv(timeAt(j), stepMs) == bucket) {
                val x = valueAt(j)
                if (x.isNaN()) {
                    gap = j
                } else {
                    if (lo < 0 || x < valueAt(lo)) lo = j
                    if (hi < 0 || x > valueAt(hi)) hi = j
                }
                j++
            }
            if (lo < 0) {
                if (gap >= 0) put(timeAt(gap), Float.NaN)
            } else {
                val a = minOf(lo, hi)
                val b = maxOf(lo, hi)
                put(timeAt(a), valueAt(a))
                if (b != a) put(timeAt(b), valueAt(b))
            }
            lastTime = timeAt(j - 1)
            i = j
        }
        return Points(n, times, values)
    }

    companion object {
        /** A longer silence than this is drawn as a gap. */
        const val GAP_MS = 2000L
    }
}

/**
 * Lowest/highest values, graph history and alarm state of every logged parameter, fed with
 * every sample by the engine (so nothing is missed between screen refreshes or with the
 * screen off). Everything is kept per parameter and units, see [Redline.key].
 */
class Telemetry {
    private val ranges = ConcurrentHashMap<String, MinMax>()
    private val series = ConcurrentHashMap<String, Series>()
    private val alarmUntil = ConcurrentHashMap<String, Long>()
    /** Alarms that have gone off and stay highlighted until Reset. */
    private val latched = ConcurrentHashMap.newKeySet<String>()

    fun add(key: String, time: Long, value: Double) {
        series.getOrPut(key) { Series() }.add(time, value)
        if (value.isNaN() || value.isInfinite()) return
        val r = ranges[key]
        if (r == null) ranges[key] = MinMax(value, value)
        else if (value < r.min || value > r.max) ranges[key] = MinMax(minOf(r.min, value), maxOf(r.max, value))
    }

    fun range(key: String): MinMax? = ranges[key]
    fun series(key: String): Series? = series[key]

    /** When the newest sample of any parameter was taken. */
    fun lastTime(): Long? = series.values.mapNotNull { it.lastTime() }.maxOrNull()

    /** Records the alarm's state; true if it has just gone off (not while it stays on). */
    fun checkAlarm(key: String, time: Long, alarm: Alarm?, value: Double): Boolean {
        if (alarm == null || !alarm.triggered(value)) return false
        val fresh = !alarmShowing(key, time)
        alarmUntil[key] = time + HOLD_MS
        latched += key
        return fresh
    }

    /** The gauge shows an alarm for a moment after it, so a one-sample spike can be seen. */
    fun alarmShowing(key: String, time: Long): Boolean = (alarmUntil[key] ?: Long.MIN_VALUE) > time

    /** The alarm has gone off since the last [reset]. */
    fun latched(key: String): Boolean = key in latched

    /** For an alarm that was changed or turned off. */
    fun clearAlarm(key: String) { alarmUntil.remove(key); latched.remove(key) }

    /** Forgets the lowest/highest values, the graph history and which alarms have gone off. */
    fun reset() { ranges.clear(); series.clear(); latched.clear() }

    /** For a new connection: as [reset], but alarms stay highlighted. */
    fun clear() { ranges.clear(); series.clear(); alarmUntil.clear() }

    companion object { const val HOLD_MS = 1000L }
}

/** A readable graph scale around a range of values. */
class Scale(val min: Double, val max: Double, val ticks: List<Double>, val decimals: Int) {
    companion object {
        fun around(lo: Double, hi: Double, steps: Int = 4): Scale {
            // A steady value gets a little room instead of filling the graph with noise.
            val minSpan = maxOf(Math.abs(lo), Math.abs(hi)) * 0.01
            var a = lo
            var b = hi
            if (b - a < maxOf(minSpan, 1e-3)) {
                val mid = (a + b) / 2
                val half = maxOf(minSpan, 1e-2) / 2
                a = mid - half
                b = mid + half
            }
            val raw = (b - a) / steps
            val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
            val step = listOf(1.0, 2.0, 5.0, 10.0).first { it * mag >= raw * 0.999 } * mag
            val from = Math.floor(a / step + 1e-9)
            val to = Math.ceil(b / step - 1e-9)
            val ticks = generateSequence(from) { it + 1 }.takeWhile { it <= to }.map { it * step }.toList()
            val decimals = Math.max(0, Math.ceil(-Math.log10(step) - 1e-9).toInt())
            return Scale(from * step, to * step, ticks, decimals)
        }
    }
}
