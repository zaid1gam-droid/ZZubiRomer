package dev.zzubiromer.logger

import java.util.Locale

/**
 * A recording opened on the Logs page: a CSV with the time first ("Time (msec)", as this app and
 * RomRaider write it), then one column per parameter, "Name (units)".
 */
class LogFile(val name: String, val channels: List<Channel>, val timeMs: DoubleArray) {

    class Channel(val name: String, val units: String, val values: DoubleArray) {
        val title get() = if (units.isBlank()) name else "$name ($units)"
        /** Whether it has any value at all (an external sensor that never sent leaves an empty column). */
        val hasData get() = values.any { !it.isNaN() }
        val isKnock get() = name.contains("knock", ignoreCase = true)
        /** A count that goes up with each knock, rather than a correction that goes below zero. */
        private val counts get() = Regex("sum|count", RegexOption.IGNORE_CASE).containsMatchIn(name)

        /** Whether a new knock shows at row [i]: the correction pulls back (further) below zero, or the count goes up. */
        fun knockAt(i: Int): Boolean {
            if (i <= 0) return false
            val a = values[i - 1]; val b = values[i]
            if (a.isNaN() || b.isNaN()) return false
            return if (counts) b > a else b < 0 && b < a
        }
    }

    val rows get() = timeMs.size
    val startMs get() = timeMs.firstOrNull() ?: 0.0
    val endMs get() = timeMs.lastOrNull() ?: 0.0

    /** The row at or just before [ms]. */
    fun indexAt(ms: Double): Int {
        var lo = 0; var hi = rows - 1
        if (hi < 0) return 0
        if (ms <= timeMs[0]) return 0
        if (ms >= timeMs[hi]) return hi
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (timeMs[mid] <= ms) lo = mid else hi = mid - 1
        }
        return lo
    }

    val knockChannels get() = channels.filter { it.isKnock && it.hasData }

    /** The first row after [from] where any knock channel shows a new knock, or null if there's none. */
    fun nextKnock(from: Int): Int? {
        val k = knockChannels
        if (k.isEmpty()) return null
        for (i in (from + 1).coerceAtLeast(1) until rows) if (k.any { it.knockAt(i) }) return i
        return null
    }

    /** Up to [max] channels to show first: rpm, boost, a wideband, knock, then the rest in order. */
    fun suggested(max: Int = 4): List<Int> {
        val withData = channels.indices.filter { channels[it].hasData }
        val boost = withData.map { channels[it] }.filter { boostRank(it.name) > 0 }.maxByOrNull { boostRank(it.name) }
        val wanted = listOf(
            { c: Channel -> c.name.equals("Engine Speed", true) },
            { c: Channel -> c === boost },
            { c: Channel -> c.name.contains("Wideband", true) || c.name.contains("AFR", true) },
            { c: Channel -> c.name.contains("Feedback Knock", true) },
        )
        val picked = LinkedHashSet<Int>()
        for (w in wanted) withData.firstOrNull { w(channels[it]) && it !in picked }?.let { picked += it }
        for (i in withData) if (picked.size < max) picked += i
        return picked.take(max)
    }

    companion object {
        private val TITLE = Regex("^(.*?)\\s*\\(([^()]*)\\)$")

        /** How well a channel shows boost, 0 for not at all. The standard reading stops at 18.43 psi, the 4-byte one doesn't. */
        fun boostRank(name: String): Int = when {
            name.startsWith("Manifold Relative Pressure (4-byte)", true) -> 3
            name.contains("Manifold Relative", true) -> 2
            name.contains("Boost", true) && !name.contains("Error", true) && !name.contains("Target", true) -> 1
            else -> 0
        }

        /** Reads a log; throws with a message for the user if it isn't one. */
        fun parse(name: String, text: String): LogFile {
            val lines = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.iterator()
            require(lines.hasNext()) { "The file is empty." }
            val header = split(lines.next())
            val timeTitle = header.firstOrNull().orEmpty()
            require(timeTitle.contains("time", ignoreCase = true) && header.size >= 2) {
                "This isn't a log: its first column should be the time, as in \"Time (msec)\"."
            }
            val timeUnits = TITLE.find(timeTitle)?.groupValues?.get(2)?.lowercase(Locale.US).orEmpty()
            val toMs = if (timeUnits == "s" || timeUnits == "sec" || timeUnits == "seconds") 1000.0 else 1.0
            val names = header.drop(1).map { h ->
                TITLE.find(h)?.let { it.groupValues[1].trim() to it.groupValues[2].trim() } ?: (h.trim() to "")
            }
            val time = DoubleArrayList()
            val cols = List(names.size) { DoubleArrayList() }
            while (lines.hasNext()) {
                val cells = split(lines.next())
                val t = cells.firstOrNull()?.trim()?.toDoubleOrNull() ?: continue
                time.add(t * toMs)
                for (c in names.indices) cols[c].add(number(cells.getOrNull(c + 1)))
            }
            require(time.size > 0) { "The log has no readings." }
            return LogFile(name, names.mapIndexed { i, (n, u) -> Channel(n, u, cols[i].toArray()) }, time.toArray())
        }

        private fun number(s: String?): Double {
            val t = s?.trim().orEmpty()
            if (t.isEmpty()) return Double.NaN
            t.toDoubleOrNull()?.let { return it }
            return when (t.lowercase(Locale.US)) {
                "on", "true", "yes" -> 1.0
                "off", "false", "no" -> 0.0
                else -> Double.NaN
            }
        }

        /** One CSV line, with "quoted, cells" and "" for a quote. */
        internal fun split(line: String): List<String> {
            val out = ArrayList<String>()
            val cell = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    quoted && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cell.append('"'); i++ }
                    ch == '"' -> quoted = !quoted
                    ch == ',' && !quoted -> { out += cell.toString(); cell.clear() }
                    else -> cell.append(ch)
                }
                i++
            }
            out += cell.toString()
            return out
        }

        /** Seconds as m:ss.s, for the time axis and the cursor. */
        fun clock(ms: Double, tenths: Boolean = true): String {
            val s = (ms / 1000).coerceAtLeast(0.0)
            val m = (s / 60).toInt()
            val rest = s - m * 60
            return if (tenths) String.format(Locale.US, "%d:%04.1f", m, rest) else String.format(Locale.US, "%d:%02d", m, rest.toInt())
        }
    }
}

/** A growing list of doubles without boxing each one. */
private class DoubleArrayList {
    private var data = DoubleArray(1024)
    var size = 0
        private set
    fun add(v: Double) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }
    fun toArray(): DoubleArray = data.copyOf(size)
}
