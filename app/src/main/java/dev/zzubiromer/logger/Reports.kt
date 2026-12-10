package dev.zzubiromer.logger

import java.util.Locale

/** Text of the files saved from the Diagnostics tab. */
object Reports {
    fun flkcText(v: Double): String =
        String.format(Locale.US, "%.2f", v).let { if (it == "-0.00") "0.00" else it }

    fun codesCsv(codes: List<DtcStatus>, ecuId: String, readAt: String): String = csv(
        listOf(listOf("Trouble codes"), listOf("ECU ID", ecuId), listOf("Read", readAt), emptyList()) +
            if (codes.isEmpty()) listOf(listOf("No trouble codes set"))
            else listOf(listOf("Code", "Current", "Stored")) +
                codes.map { listOf(it.dtc.name, yes(it.current), yes(it.stored)) }
    )

    fun learningCsv(r: LearningResult, readAt: String): String {
        val rows = mutableListOf<List<String>>()
        rows += listOf("Learning values")
        rows += listOf("Read", readAt)
        rows += emptyList<String>()
        rows += listOf("Vehicle information")
        r.vehicleInfo.forEach { (k, v) -> rows += listOf(k, v) }
        if (r.afRows.isNotEmpty()) {
            rows += emptyList<String>()
            rows += listOf("A/F learning (stored), airflow ranges in g/s")
            rows += listOf("Bank") + r.afHeaders
            rows += r.afRows
        }
        if (r.flkc.isNotEmpty()) {
            rows += emptyList<String>()
            rows += listOf("Fine learning knock correction (° of correction), rows RPM, columns load in g/rev")
            rows += listOf("RPM") + r.flkcLoad
            r.flkc.forEachIndexed { i, row -> rows += listOf(r.flkcRpm.getOrElse(i) { "" }) + row.map(::flkcText) }
        }
        if (r.notes.isNotEmpty()) {
            rows += emptyList<String>()
            r.notes.forEach { rows += listOf("Note", it) }
        }
        return csv(rows)
    }

    private fun yes(b: Boolean) = if (b) "Yes" else "No"

    private fun csv(rows: List<List<String>>) = plain(rows.joinToString("") { row ->
        row.joinToString(",") {
            if (it.any { c -> c == ',' || c == '"' || c == '\n' }) "\"" + it.replace("\"", "\"\"") + "\"" else it
        } + "\r\n"
    })

    /**
     * ASCII only, and no byte-order mark: some apps (Google Sheets) show the mark as text, and
     * without it Excel misreads anything else, such as the degree sign.
     */
    private fun plain(s: String) = s.replace("\u00B0", "deg").replace('\u2013', '-').replace('\u2014', '-')
        .map { if (it.code < 128) it else '?' }.joinToString("")
}
