package dev.zzubiromer.logger

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.EcuRomDefinition
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.Hex
import java.util.Locale

/** What the learning-table view shows (RomRaider "Learning Table Values"). */
data class LearningResult(
    /** Label -> value, e.g. "IAM" -> "1.000". */
    val vehicleInfo: List<Pair<String, String>>,
    /** A/F learning column headers (airflow ranges, or A-D without an ECU definition). */
    val afHeaders: List<String>,
    /** One row per bank: "#1", values... */
    val afRows: List<List<String>>,
    /** Fine learning knock correction: column (load) and row (RPM) headers. */
    val flkcLoad: List<String>,
    val flkcRpm: List<String>,
    /** [row][column] values in [flkcUnits]. Empty when the table couldn't be read. */
    val flkc: List<List<Double>>,
    val flkcUnits: String,
    /** Why something is missing, for the user. */
    val notes: List<String>,
)

/**
 * Reads the ECU's learned values: IAM, A/F learning, and the fine learning knock
 * correction (FLKC) table - port of RomRaider's SSMLearningTableValues.
 *
 * The table axes (airflow, load and RPM ranges) live in the ROM, so they come from a
 * RomRaider ECU definition ([romDef]). Without one, the A/F values are still shown but the
 * knock table is skipped, as RomRaider would need the definition too.
 */
class LearningReader(
    private val session: LoggerSession,
    private val supported: List<LoggerParam>,
    private val romDef: EcuRomDefinition?,
    private val conversionIndex: (String) -> Int,
) {
    fun read(): LearningResult {
        val notes = mutableListOf<String>()
        val params = supported.filter { it.id in LEARNING_IDS }
        val byId = params.associateBy { it.id }

        // Locate the FLKC table in RAM (RomRaider setFlkcTableAddress).
        var flkcAddr = 0
        var flkc: LoggerParam? = null
        for (p in params) {
            val addr = session.addressOf(p)?.addresses?.firstOrNull() ?: continue
            when (p.id) {
                "E1" -> if (flkcAddr == 0) flkcAddr = addr + 0x02
                "E31" -> if (flkcAddr == 0) flkcAddr = addr + 0x14
                "E12", "E41" -> if (flkc == null) flkc = p
                "E173" -> { flkcAddr = addr; flkc = p }
            }
        }

        val readings = if (params.isEmpty()) emptyMap() else session.poll(params, fastPoll = false, conversionIndex)
        fun fmt(id: String): String? {
            val r = readings[id] ?: return null
            if (r.value.isNaN()) return "ERR"
            return when (id) {
                "E1" -> String.format(Locale.US, "%.0f", r.value)
                "E31" -> String.format(Locale.US, "%.3f", r.value)
                else -> String.format(Locale.US, "%.2f %s", r.value + 0.0, r.units).trim().replace("-0.00 ", "0.00 ")
            }
        }

        val info = mutableListOf<Pair<String, String>>()
        romDef?.let {
            info += "CAL ID" to it.calId
            info += "ECU ID" to it.ecuId
            if (it.description.isNotBlank()) info += "Description" to it.description
        } ?: run { session.ecuInit?.let { info += "ECU ID" to it.ecuId } }
        for (p in params) {
            val label = INFO_LABELS[p.id] ?: continue
            fmt(p.id)?.let { info += label to it }
        }

        // A/F learning #1 (prefer the 32-bit parameters) and #2.
        val bank1 = listOf("E44", "E45", "E46", "E47").takeIf { ids -> ids.any { it in byId } }
            ?: listOf("E13", "E14", "E15", "E16")
        val afRows = listOf("#1" to bank1, "#2" to listOf("E62", "E63", "E64", "E65"))
            .mapNotNull { (label, ids) ->
                val values = ids.map { fmt(it) ?: "—" }
                if (values.all { it == "—" }) null else listOf(label) + values
            }
        if (afRows.isEmpty()) notes += "This ECU has no A/F learning parameters in the logger definition."

        var afHeaders = listOf("A", "B", "C", "D")
        var flkcLoad = emptyList<String>()
        var flkcRpm = emptyList<String>()
        var table = emptyList<List<Double>>()
        var flkcUnits = ""

        if (romDef == null) {
            notes += "Import the RomRaider ECU definition (ecu_defs.xml) to see the A/F airflow ranges " +
                "and the knock-learning table."
        } else {
            readAxis(romDef.table(AF_TABLE_NAMES))?.let { afHeaders = formatRanges(it, "%.2f") }
            readAxis(romDef.table(FLKC_LOAD_TABLE_NAMES))?.let { flkcLoad = formatRanges(it, "%.2f") }
            readAxis(romDef.table(FLKC_RPM_TABLE_NAMES))?.let { flkcRpm = formatRpmRanges(it) }
            val f = flkc
            when {
                f == null || flkcAddr == 0 ->
                    notes += "This ECU's knock-learning parameters (IAM / FLKC) aren't in the logger definition."
                flkcLoad.isEmpty() || flkcRpm.isEmpty() ->
                    notes += "The ECU definition has no knock-correction axes for this ROM."
                else -> {
                    val conv = f.conversions.getOrNull(conversionIndex(f.id).coerceIn(0, (f.conversions.size - 1).coerceAtLeast(0)))
                    flkcUnits = conv?.units.orEmpty()
                    table = readFlkc(f, flkcAddr, flkcRpm.size, flkcLoad.size, conv)
                }
            }
        }

        return LearningResult(info, afHeaders, afRows, flkcLoad, flkcRpm, table, flkcUnits, notes)
    }

    /** Reads a ROM table axis (RomRaider SSMTableAxisQueryParameterSet). */
    private fun readAxis(t: Map<String, String>?): List<Double>? {
        if (t == null) return null
        val base = Hex.parseInt(t["storageaddress"] ?: return null)
        val type = t["storagetype"] ?: "uint8"
        val size = dataLength(type)
        val count = t["sizey"]?.toIntOrNull() ?: t["sizex"]?.toIntOrNull() ?: return null
        val conv = Conversion(
            units = t["units"] ?: "", exprText = t["expression"] ?: "x", format = "0.000",
            storageType = type, littleEndian = false, gaugeMin = null, gaugeMax = null, replace = emptyMap(),
        )
        val addrs = (0 until count).flatMap { i -> (0 until size).map { base + i * size + it } }
        val mem = session.readAddresses(addrs)
        return (0 until count).map { i ->
            val bytes = ByteArray(size) { k -> mem[base + i * size + k] ?: 0.toByte() }
            conv.evaluate(conv.rawValue(bytes))
        }
    }

    /** Reads the FLKC RAM table (RomRaider SSMFlkcTableQueryBuilder). */
    private fun readFlkc(p: LoggerParam, start: Int, rows: Int, cols: Int, conv: Conversion?): List<List<Double>> {
        val wide = p.id == "E41" || p.id == "E173"
        val size = if (wide) 4 else 1
        val stride = if (wide) 8 else 1 // 4-byte value + 4-byte checksum
        val cellAddr = { cell: Int -> start + cell * stride }
        val addrs = (0 until rows * cols).flatMap { c -> (0 until size).map { cellAddr(c) + it } }
        val mem = session.readAddresses(addrs)
        return (0 until rows).map { r ->
            (0 until cols).map { c ->
                val a = cellAddr(r * cols + c)
                val bytes = ByteArray(size) { k -> mem[a + k] ?: 0.toByte() }
                conv?.convert(bytes, -1) ?: bytes[0].toDouble()
            }
        }
    }

    companion object {
        /** Parameters RomRaider's learning view reads (SSMParameter). */
        val LEARNING_IDS = setOf(
            "E1", "E31", "E12", "E41", "E13", "E14", "E15", "E16", "E44", "E45", "E46", "E47",
            "E62", "E63", "E64", "E65", "P2", "P11", "P17", "P24", "P66", "P115", "P118", "P153", "E173",
        )

        /** SSMParameterCrossReference */
        private val INFO_LABELS = linkedMapOf(
            "E1" to "IAM", "E31" to "IAM", "P2" to "ECT", "P11" to "IAT", "P17" to "Battery",
            "P24" to "ATM", "P66" to "A/F #3", "P118" to "A/F #4", "P115" to "TPS VDC", "P153" to "Lrn Timing",
        )

        val AF_TABLE_NAMES = listOf(
            "A/F Learning #1 Airflow Ranges", "A/F Learning #1 Airflow Ranges ", "A/F Learning Airflow Ranges",
        )
        val FLKC_LOAD_TABLE_NAMES = listOf("Fine Correction Columns (Load)", "Fine Correction Columns (Load) ")
        val FLKC_RPM_TABLE_NAMES = listOf("Fine Correction Rows (RPM)", "Fine Correction Rows (RPM) ")
        val ALL_TABLE_NAMES: Set<String> = (AF_TABLE_NAMES + FLKC_LOAD_TABLE_NAMES + FLKC_RPM_TABLE_NAMES).toSet()

        fun dataLength(storageType: String): Int = when (storageType.lowercase(Locale.US)) {
            "uint16", "int16" -> 2
            "uint32", "int32", "float" -> 4
            else -> 1
        }

        /** "0.00 - 7.99", "8.00 - 22.99", ..., "37.00+" */
        fun formatRanges(values: List<Double>, f: String): List<String> {
            val out = mutableListOf<String>()
            var min = 0.0
            var max = 0.0
            for (v in values) {
                max = v - 0.01
                out += String.format(Locale.US, "$f - $f", min, max)
                min = v
                max = v
            }
            out += String.format(Locale.US, "$f+", max)
            return out
        }

        /** "0 - 1599", "1600 - 2199", ..., "5800+" */
        fun formatRpmRanges(values: List<Double>): List<String> {
            val out = mutableListOf<String>()
            var min = 0.0
            var max = 0.0
            for (v in values) {
                max = v - 1
                out += String.format(Locale.US, "%.0f - %.0f", min, max)
                min = v
                max = v
            }
            out += String.format(Locale.US, "%.0f+", max)
            return out
        }
    }
}
