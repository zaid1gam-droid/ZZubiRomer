package dev.zzubiromer.logger

import java.text.SimpleDateFormat
import java.util.Locale

/** A saved dyno pull, read back from its CSV for comparing. Power in kW, torque in N·m. */
data class DynoRun(
    val car: String,
    val gear: Int?,
    val correction: String,
    /** When the pull was made, if the file says (its name or its Started line). */
    val startedAt: Long?,
    val rpm: List<Double>,
    val kw: List<Double>,
    val nm: List<Double>,
    val fileName: String = "",
    val isAverage: Boolean = false,
) {
    val peakKw get() = kw.maxOrNull() ?: 0.0
    val peakKwRpm get() = rpm.getOrNull(kw.indexOf(peakKw)) ?: 0.0
    val peakNm get() = nm.maxOrNull() ?: 0.0
    val peakNmRpm get() = rpm.getOrNull(nm.indexOf(peakNm)) ?: 0.0

    /** How the pull is named on the compare sheet: "16 Dec 09:39 · gear 3". */
    val label: String get() {
        if (isAverage) return "Average"
        val parts = ArrayList<String>()
        parts += startedAt?.let { SimpleDateFormat("d MMM HH:mm", Locale.US).format(java.util.Date(it)) } ?: fileName.ifBlank { "Pull" }
        gear?.let { parts += "gear $it" }
        return parts.joinToString(" · ")
    }
}

object DynoCompare {
    /** Pulls on one compare sheet at most: each gets its own line style. */
    const val MAX = 4

    private val STAMP = Regex("(\\d{8})-(\\d{6})")

    /** Reads a dyno sheet's CSV (zzubiromerDyno_….csv); throws with a message for the user if it isn't one. */
    fun parse(fileName: String, text: String): DynoRun {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        fun field(key: String) = lines.firstOrNull { it.startsWith("$key,") }?.substringAfter(',')
        val head = lines.indexOfFirst { it.startsWith("RPM,kW,") }
        require(lines.firstOrNull()?.startsWith("Road dyno") == true && head >= 0) {
            "$fileName isn't a dyno sheet's readings. Pick a zzubiromerDyno_….csv file."
        }
        val rpm = ArrayList<Double>(); val kw = ArrayList<Double>(); val nm = ArrayList<Double>()
        for (l in lines.drop(head + 1)) {
            if (l.isBlank()) break
            val c = l.split(',')
            val r = c.getOrNull(0)?.toDoubleOrNull() ?: break
            rpm += r; kw += c.getOrNull(1)?.toDoubleOrNull() ?: Double.NaN; nm += c.getOrNull(3)?.toDoubleOrNull() ?: Double.NaN
        }
        require(rpm.size >= 3) { "$fileName has no power figures." }
        val started = field("Started")?.let { runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(it)?.time }.getOrNull() }
            ?: STAMP.find(fileName)?.let { m -> runCatching { SimpleDateFormat("yyyyMMddHHmmss", Locale.US).parse(m.groupValues[1] + m.groupValues[2])?.time }.getOrNull() }
        return DynoRun(
            car = field("Road dyno").orEmpty(),
            gear = field("Gear")?.trim()?.toIntOrNull(),
            correction = field("Correction")?.substringBefore(',').orEmpty(),
            startedAt = started, rpm = rpm, kw = kw, nm = nm, fileName = fileName,
        )
    }

    /** Oldest first: the first is the one the others are compared with. */
    fun ordered(runs: List<DynoRun>) = runs.sortedWith(compareBy(nullsLast()) { it.startedAt })

    /**
     * The pulls averaged, at the rpm all of them reached (a run each way cancels out wind and slope).
     * Null with fewer than two pulls or too little rpm in common.
     */
    fun average(runs: List<DynoRun>): DynoRun? {
        val real = runs.filter { !it.isAverage }
        if (real.size < 2) return null
        fun key(r: Double) = Math.round(r / 10).toInt()
        val maps = real.map { run -> run.rpm.indices.associate { key(run.rpm[it]) to (run.kw[it] to run.nm[it]) } }
        val common = maps.map { it.keys }.reduce { a, b -> a intersect b }.sorted()
            .filter { k -> maps.all { m -> m[k]!!.let { !it.first.isNaN() && !it.second.isNaN() } } }
        if (common.size < 3) return null
        return DynoRun(
            car = real.first().car, gear = null,
            correction = real.map { it.correction }.distinct().singleOrNull() ?: "mixed",
            startedAt = null,
            rpm = common.map { it * 10.0 },
            kw = common.map { k -> maps.map { it[k]!!.first }.average() },
            nm = common.map { k -> maps.map { it[k]!!.second }.average() },
            isAverage = true,
        )
    }
}
