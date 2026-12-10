package dev.zzubiromer.logger

/**
 * Everything the user has set up, as saved in a profile file: tab-separated text, one setting
 * per line, so it survives being shared and can be read by eye. Lines it doesn't know are ignored.
 */
data class Profile(
    /** Simple settings by name: connection, fast poll, skin... */
    val settings: Map<String, String> = emptyMap(),
    /** Selected parameter ids, in dashboard order. */
    val params: List<String> = emptyList(),
    /** Units by parameter id (only where one was chosen). */
    val units: Map<String, String> = emptyMap(),
    // The rest are keyed by "parameterId|units".
    val alarms: Map<String, Alarm> = emptyMap(),
    val redlines: Map<String, Double> = emptyMap(),
    val warnings: Map<String, Boolean> = emptyMap(),
    val scales: Map<String, Pair<Double, Double>> = emptyMap(),
    /** Car profiles for the road dyno: name to their encoded settings. */
    val cars: Map<String, String> = emptyMap(),
) {
    fun encode(): String = buildString {
        fun line(vararg parts: String) { append(parts.joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }).append("\n") }
        line(HEADER)
        settings.forEach { (k, v) -> line("set", k, v) }
        params.forEach { line("param", it) }
        units.forEach { (k, v) -> line("unit", k, v) }
        alarms.forEach { (k, v) -> line("alarm", k, v.encode()) }
        redlines.forEach { (k, v) -> line("redline", k, v.toString()) }
        warnings.forEach { (k, v) -> line("warning", k, v.toString()) }
        scales.forEach { (k, v) -> line("scale", k, GaugeRange.encode(v)) }
        cars.forEach { (k, v) -> line("car", k, v) }
    }

    companion object {
        const val HEADER = "ZZubiRomer profile 1"
        const val EXTENSION = ".zzprofile"
        /** Profiles saved by the app under its old name, RR Logger, which can still be opened. */
        private const val OLD_HEADER = "RRLogger profile 1"
        private const val OLD_EXTENSION = ".rrprofile"

        /** Null if [text] isn't a profile. */
        fun decode(text: String): Profile? {
            val lines = text.removePrefix("﻿").lines()
            if (lines.firstOrNull()?.trim().let { it != HEADER && it != OLD_HEADER }) return null
            val settings = LinkedHashMap<String, String>()
            val params = LinkedHashSet<String>()
            val units = LinkedHashMap<String, String>()
            val alarms = LinkedHashMap<String, Alarm>()
            val redlines = LinkedHashMap<String, Double>()
            val warnings = LinkedHashMap<String, Boolean>()
            val scales = LinkedHashMap<String, Pair<Double, Double>>()
            val cars = LinkedHashMap<String, String>()
            for (l in lines.drop(1)) {
                val p = l.trimEnd('\r').split('\t')
                if (p[0] == "param" && p.size == 2) params += p[1]
                if (p.size != 3) continue
                val (type, k, v) = p
                when (type) {
                    "set" -> settings[k] = v
                    "unit" -> units[k] = v
                    "alarm" -> Alarm.decode(v)?.let { alarms[k] = it }
                    "redline" -> v.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { redlines[k] = it }
                    "warning" -> v.toBooleanStrictOrNull()?.let { warnings[k] = it }
                    "scale" -> GaugeRange.decode(v)?.let { scales[k] = it }
                    "car" -> if (CarProfile.decode(k, v) != null) cars[k] = v
                }
            }
            return Profile(settings, params.toList(), units, alarms, redlines, warnings, scales, cars)
        }

        /** A file name without characters Android or Windows refuse, or null if nothing is left. */
        fun cleanName(name: String): String? =
            name.trim().removeSuffix(EXTENSION).removeSuffix(OLD_EXTENSION).replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").trim(' ', '.').take(60).ifEmpty { null }
    }
}

/** [list] with [id] moved to where [target] is, the others closing up around it. */
fun movedTo(list: List<String>, id: String, target: String): List<String> {
    val from = list.indexOf(id)
    val to = list.indexOf(target)
    if (from < 0 || to < 0 || from == to) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}
