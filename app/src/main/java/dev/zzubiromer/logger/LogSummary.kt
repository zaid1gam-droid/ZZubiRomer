package dev.zzubiromer.logger

import java.util.Locale

/** The few figures of a recording that the deck app's menu shows. */
object LogSummary {
    private class Want(val label: String, val lowest: Boolean, val match: (LogFile.Channel) -> Boolean)

    private val WANTED = listOf(
        Want("Highest rpm", false) { it.name.startsWith("Engine Speed", true) },
        Want("Highest boost", false) { LogFile.boostRank(it.name) > 0 },
        Want("Most airflow", false) { it.name.trimEnd('*', ' ').equals("Mass Airflow", true) },
        Want("Richest A/F ratio", true) { it.name.contains("Wideband", true) },
        Want("Lowest knock correction", true) { it.name.contains("Feedback Knock", true) },
    )

    /** Name and figure, the length first; only what the recording has. */
    fun of(f: LogFile): List<Pair<String, String>> =
        listOf("Length" to "${LogFile.clock(f.endMs - f.startMs, tenths = false)}, ${f.rows} rows") + WANTED.mapNotNull { w ->
            // The best of the boost channels; for the others the first.
            val c = f.channels.filter { w.match(it) && it.hasData }.maxByOrNull { LogFile.boostRank(it.name) } ?: return@mapNotNull null
            val v = c.values.filterNot { it.isNaN() }.let { if (w.lowest) it.min() else it.max() }
            w.label to String.format(Locale.US, if (c.units == "rpm") "%.0f %s" else "%.2f %s", v, c.units).trim()
        }
}
