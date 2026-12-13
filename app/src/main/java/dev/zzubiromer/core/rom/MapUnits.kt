package dev.zzubiromer.core.rom

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** What a unit measures. Only units of the same kind turn into each other. */
enum class UnitKind(val title: String) { TEMPERATURE("Temperature"), PRESSURE("Pressure"), SPEED("Vehicle speed") }

/**
 * A unit maps can be shown in. [factor] and [offset] take it to the kind's first unit:
 * first = value * factor + offset.
 */
enum class MapUnit(val kind: UnitKind, val label: String, val factor: Double, val offset: Double = 0.0) {
    CELSIUS(UnitKind.TEMPERATURE, "°C", 1.0),
    FAHRENHEIT(UnitKind.TEMPERATURE, "°F", 1 / 1.8, -32 / 1.8),
    BAR(UnitKind.PRESSURE, "bar", 1.0),
    KPA(UnitKind.PRESSURE, "kPa", 0.01),
    PSI(UnitKind.PRESSURE, "psi", 0.06894757),
    KMH(UnitKind.SPEED, "km/h", 1.0),
    MPH(UnitKind.SPEED, "mph", 1.609344);

    fun to(other: MapUnit, v: Double): Double =
        if (this == other) v else (v * factor + offset - other.offset) / other.factor

    companion object {
        // The unit has to be what the number is in: at the end of the text, or in brackets at the end.
        // "Target Boost (psia) Compensation (%)" and "Atmospheric Pressure (psi) Multiplier" aren't pressures.
        private val TEMP = Regex("(?:(?:degrees|deg\\.?|°)\\s*|^|\\()([FC])\\)?$", RegexOption.IGNORE_CASE)
        private val PRESSURE = Regex("(?:^|\\()(psia?|kpa|bar)(/v)?(?: (?:absolute|relative)[^()]*(?:\\([^()]*\\))?)?\\)?$", RegexOption.IGNORE_CASE)
        private val SPEED = Regex("(?:^|\\()(mph|km/h|kph|kmh)\\)?$", RegexOption.IGNORE_CASE)

        /** The unit a definition's units text is in, and where in the text it's written. */
        private fun find(units: String): Pair<MapUnit, IntRange>? {
            val u = units.trimEnd()
            TEMP.find(u)?.let { m ->
                val f = m.groupValues[1].equals("F", true)
                // "Degrees F" is replaced whole, "(Degrees F)" inside its brackets.
                val from = m.range.first + if (m.value.startsWith("(")) 1 else 0
                return (if (f) FAHRENHEIT else CELSIUS) to from..m.groups[1]!!.range.last
            }
            PRESSURE.find(u)?.let { m ->
                val unit = when (m.groupValues[1].lowercase()) { "kpa" -> KPA; "bar" -> BAR; else -> PSI }
                return unit to m.groups[1]!!.range
            }
            SPEED.find(u)?.let { m -> return (if (m.groupValues[1].equals("mph", true)) MPH else KMH) to m.groups[1]!!.range }
            return null
        }

        fun of(units: String): MapUnit? = find(units)?.first

        /** [units] with its unit written as [to]: "Boost Error (psi)" becomes "Boost Error (bar)". */
        fun rename(units: String, to: MapUnit): String {
            val (_, at) = find(units) ?: return units
            // "psia" says absolute in its last letter; the other units need the word.
            val absolute = units.substring(at).equals("psia", true) && to != PSI
            val perVolt = units.substring(at.last + 1).startsWith("/v", true)
            return units.replaceRange(at, if (absolute && !perVolt) "${to.label} absolute" else to.label)
        }
    }
}

/** The units chosen for maps, one per kind; a kind that isn't there is shown as the definition has it. */
data class UnitChoice(val units: Map<UnitKind, MapUnit> = emptyMap()) {
    /** The unit to show [units] in, or null to leave it alone. */
    fun target(units: String): MapUnit? {
        val from = MapUnit.of(units) ?: return null
        return this.units[from.kind]?.takeIf { it != from }
    }

    fun with(kind: UnitKind, unit: MapUnit?) = UnitChoice(if (unit == null) units - kind else units + (kind to unit))

    fun save(): String = units.values.joinToString(",") { it.name }

    companion object {
        val METRIC = UnitChoice(listOf(MapUnit.CELSIUS, MapUnit.BAR, MapUnit.KMH).associateBy { it.kind })
        val IMPERIAL = UnitChoice(listOf(MapUnit.FAHRENHEIT, MapUnit.PSI, MapUnit.MPH).associateBy { it.kind })

        fun load(s: String?): UnitChoice = UnitChoice(
            s.orEmpty().split(',').mapNotNull { n -> MapUnit.entries.firstOrNull { it.name == n } }.associateBy { it.kind },
        )
    }
}

/** The table with its values and axes in the chosen units. What's stored in the ROM is the same. */
fun RomTable.inUnits(choice: UnitChoice): RomTable {
    fun axis(a: RomAxis?): RomAxis? {
        // A fixed axis is only labels: there's nothing to convert.
        if (a == null || a.address == null) return a
        val s = a.scaling.inUnits(choice)
        return if (s === a.scaling) a else RomAxis(a.name, a.address, a.type, s, a.size, a.labels, a.logParam)
    }
    if (kind == TableKind.SWITCH) return this
    val s = scaling.inUnits(choice); val nx = axis(x); val ny = axis(y)
    if (s === scaling && nx === x && ny === y) return this
    return RomTable(name, category, description, kind, address, type, s, sizeX, sizeY, nx, ny, swapXY, logParam, states, userLevel)
}

/** Whether any of the table's numbers are in a unit that can be changed. */
val RomTable.hasUnits: Boolean
    get() = kind != TableKind.SWITCH &&
        (MapUnit.of(scaling.units) != null || listOfNotNull(x, y).any { it.address != null && MapUnit.of(it.scaling.units) != null })

/** [v] rounded to 1, 2 or 5 times a power of ten, for the + and − steps after a conversion. */
internal fun niceStep(v: Double): Double {
    val a = abs(v)
    if (a == 0.0 || a.isNaN() || a.isInfinite()) return 1.0
    val exp = floor(log10(a)).toInt()
    val m = a / 10.0.pow(exp)
    val n = when { m < 1.41 -> 1; m < 3.16 -> 2; m < 7.07 -> 5; else -> 10 }
    // Through text, so 0.01 is 0.01 and not 0.010000000000000002.
    return "${n}e$exp".toDouble()
}
