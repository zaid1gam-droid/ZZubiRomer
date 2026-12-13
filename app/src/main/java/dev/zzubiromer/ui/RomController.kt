package dev.zzubiromer.ui

import android.app.Application
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import dev.zzubiromer.core.rom.EcuFlashParser
import dev.zzubiromer.core.rom.MapUnit
import dev.zzubiromer.core.rom.RomAxis
import dev.zzubiromer.core.rom.RomDefinition
import dev.zzubiromer.core.rom.RomDefinitionParser
import dev.zzubiromer.core.rom.RomImage
import dev.zzubiromer.core.rom.RomTable
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.TableValues
import dev.zzubiromer.core.rom.UnitChoice
import dev.zzubiromer.core.rom.axisPosition
import dev.zzubiromer.logger.Reading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The ROM editor: a ROM file opened from the phone, its tables (from the ECU definition the
 * learning view uses too), edits, and the trace of where the engine has been on a map.
 * Flashing isn't done here: the saved file goes to the ECU with EcuFlash.
 */
class RomController(
    private val app: Application,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    private val readings: StateFlow<Map<String, Reading>>,
    /** The ECU definition to read tables from: its name, and how to open it. */
    private val definition: () -> Pair<String, () -> InputStream>,
) {
    sealed class State {
        data object Empty : State()
        data class Loading(val step: String) : State()
        data class Failed(val message: String) : State()
        class Loaded(val fileName: String, val image: RomImage, val def: RomDefinition, val defName: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Empty)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Goes up on every edit, so what's shown is redrawn. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _ecuFlash = MutableStateFlow(flashUris())
    /** EcuFlash metadata files picked (the ROM's own and those it includes); empty = use the RomRaider definition. */
    val ecuFlash: StateFlow<List<Uri>> = _ecuFlash.asStateFlow()

    private fun flashUris(): List<Uri> = prefs.getString(FLASH_PREF, null).orEmpty().lines().filter { it.isNotBlank() }.map(Uri::parse)

    /** Reads tables from these EcuFlash files from now on, and opens the ROM again with them. */
    fun useEcuFlash(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { runCatching { app.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        prefs.edit().putString(FLASH_PREF, uris.joinToString("\n")).apply()
        _ecuFlash.value = uris
        log("ROM definitions: EcuFlash files " + uris.joinToString { displayName(it) })
        lastUri?.let(::open)
    }

    /** Back to the RomRaider definition (the one the learning view uses). */
    fun useRomRaider() {
        prefs.edit().remove(FLASH_PREF).apply()
        _ecuFlash.value = emptyList()
        log("ROM definitions: RomRaider")
        lastUri?.let(::open)
    }

    fun ecuFlashNames(): List<String> = _ecuFlash.value.map { displayName(it) }

    private var lastUri: Uri? = null

    /** The table being looked at (by name), kept while switching tabs. */
    val openTable = MutableStateFlow<String?>(null)

    /** The table list's search text and open categories, kept while a map is open and between visits. */
    val query = MutableStateFlow("")
    val expanded = MutableStateFlow(prefs.getStringSet(EXPANDED_PREF, null).orEmpty().toSet())

    init {
        scope.launch { expanded.collect { prefs.edit().putStringSet(EXPANDED_PREF, it).apply() } }
    }

    private val _units = MutableStateFlow(UnitChoice.load(prefs.getString(UNITS_PREF, null)))
    /** The units maps are shown in. Only the display changes: the ROM stores the same numbers. */
    val units: StateFlow<UnitChoice> = _units.asStateFlow()
    fun setUnits(u: UnitChoice) { _units.value = u; prefs.edit().putString(UNITS_PREF, u.save()).apply() }

    /** Whether a map is shown as a graph rather than a table, kept from one map to the next. */
    val graph = MutableStateFlow(false)

    private val _message = MutableStateFlow<String?>(null)
    /** The last save (or why it failed). */
    val message: StateFlow<String?> = _message.asStateFlow()

    /** The ROM that's open (or opening), to keep in profiles; null if none. */
    val romUri: String? get() = lastUri?.toString()

    /**
     * Opens a ROM file. It's remembered (with lasting permission to read it), so it opens again by
     * itself the next time the app starts; [reopening] is that, and a file that's gone is forgotten.
     */
    fun open(uri: Uri, reopening: Boolean = false) {
        stopTrace()
        hits.clear()
        grids.clear()
        openTable.value = null
        _message.value = null
        lastUri = uri
        if (!reopening) runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs.edit().putString(ROM_PREF, uri.toString()).apply()
        scope.launch {
            if (reopening && runCatching { app.contentResolver.openInputStream(uri)?.close() }.isFailure) {
                // Moved, deleted or no longer allowed: start empty rather than with an error.
                log("The last ROM (${uri.lastPathSegment}) couldn't be opened again: open it with Open ROM…")
                prefs.edit().remove(ROM_PREF).apply()
                lastUri = null
                return@launch
            }
            _state.value = State.Loading("Reading the ROM…")
            _state.value = try {
                val name = displayName(uri)
                val image = withContext(Dispatchers.IO) {
                    val bytes = (app.contentResolver.openInputStream(uri) ?: error("Could not open the file")).use { readAll(it) }
                    RomImage.load(bytes)
                }
                require(image.size in 0x8000..0x400000) { "That doesn't look like a ROM (${image.size} bytes)." }
                _state.value = State.Loading("Finding its tables in the ECU definition…")
                val (def, defName) = findDefinition(image)
                val sums = image.checksumErrors()
                log("ROM ${def.xmlId} opened from $name: ${def.tables.size} tables" +
                    when (sums) { null -> ", no checksum table found"; 0 -> ", checksums OK"; else -> ", $sums checksum(s) wrong" })
                State.Loaded(name, image, def, defName)
            } catch (e: Exception) {
                State.Failed(e.message ?: e.javaClass.simpleName)
            }
            _version.value++
        }
    }

    /** The ROM's tables: from the EcuFlash files if they have it, else the RomRaider definition. */
    private suspend fun findDefinition(image: RomImage): Pair<RomDefinition, String> {
        val flash = _ecuFlash.value
        var note = ""
        if (flash.isNotEmpty()) {
            val names = flash.map { displayName(it) }
            val result = withContext(Dispatchers.IO) {
                EcuFlashParser.forImage(flash.map { u -> { app.contentResolver.openInputStream(u) ?: error("Could not open ${displayName(u)}") } }, image.bytes)
            }
            when (result) {
                is EcuFlashParser.Result.Found -> return result.def to "EcuFlash: " + names.joinToString(", ")
                is EcuFlashParser.Result.MissingIncludes -> error(
                    "${result.xmlId} includes ${result.missing.joinToString(" and ")}, which isn't among the EcuFlash files " +
                        "picked. Pick it too (it's in EcuFlash's rommetadata folder, e.g. subaru\\Bases).",
                )
                EcuFlashParser.Result.NotFound -> note = " (this ROM isn't in the EcuFlash files)"
            }
        }
        val (defName, openDef) = definition()
        val def = withContext(Dispatchers.Default) { RomDefinitionParser.forImage(openDef, image.bytes) }
            ?: error("Neither the EcuFlash files nor the ECU definition ($defName) have a ROM with this one's id.".takeIf { flash.isNotEmpty() }
                ?: "The ECU definition ($defName) has no ROM with this one's id. Import an ecu_defs.xml that has it, or pick EcuFlash files.")
        return def to "RomRaider: $defName$note"
    }

    fun close() {
        lastUri = null
        prefs.edit().remove(ROM_PREF).apply()
        stopTrace()
        hits.clear()
        grids.clear()
        openTable.value = null
        _state.value = State.Empty
        _message.value = null
    }

    /** Call after changing the image. */
    fun edited() { _version.value++ }

    /** Fixes the checksums and writes the ROM to [uri] in the format it was opened in. */
    fun save(uri: Uri) {
        val loaded = _state.value as? State.Loaded ?: return
        scope.launch {
            _message.value = try {
                val fixed = loaded.image.fixChecksums()
                withContext(Dispatchers.IO) {
                    (app.contentResolver.openOutputStream(uri, "wt") ?: error("Could not write the file")).use { it.write(loaded.image.export()) }
                }
                val name = displayName(uri)
                log("ROM saved as $name" + if (fixed > 0) " ($fixed checksum(s) corrected)" else "")
                "Saved as $name." + (if (fixed > 0) " $fixed checksum(s) corrected." else " Checksums were already right.") +
                    " Flash it with EcuFlash."
            } catch (e: Exception) {
                "Could not save: ${e.message}"
            }
            _version.value++
        }
    }

    // ---- live position and trace -------------------------------------------------------

    /** Where the engine is on a map: fractional column and row (null where unknown), and why not. */
    class Live(val col: Double?, val row: Double?, val text: String, val missing: List<String>)

    private class Grid(val colAxis: RomAxis?, val rowAxis: RomAxis?, val cols: DoubleArray, val rows: DoubleArray)

    private val grids = HashMap<String, Grid>()

    // By units too: the same axis in °C and °F has different numbers.
    private fun grid(t: TableValues): Grid = grids.getOrPut(
        listOf(t.table.name, t.table.x?.scaling?.units, t.table.y?.scaling?.units).joinToString("|"),
    ) {
        when (t.table.kind) {
            TableKind.THREE_D -> Grid(t.table.x, t.table.y, t.table.x?.let(t::axisValues) ?: DoubleArray(0), t.table.y?.let(t::axisValues) ?: DoubleArray(0))
            TableKind.TWO_D -> Grid(t.table.y, null, t.table.y?.let(t::axisValues) ?: DoubleArray(0), DoubleArray(0))
            else -> Grid(null, null, DoubleArray(0), DoubleArray(0))
        }
    }

    /** Whether a trace can be drawn on [table]: it has axes the logger can read. */
    fun traceable(table: RomTable): Boolean = when (table.kind) {
        TableKind.THREE_D -> table.x?.logParam != null || table.y?.logParam != null
        TableKind.TWO_D -> table.y?.logParam != null
        else -> false
    }

    /** The logger parameters [axis] can be followed with, best first. */
    fun candidates(axis: RomAxis?): List<String> {
        val p = axis?.logParam ?: return emptyList()
        return listOf(p) + ALIASES[p].orEmpty()
    }

    fun live(t: TableValues, now: Map<String, Reading>): Live {
        val g = grid(t)
        val missing = ArrayList<String>()
        val parts = ArrayList<String>()
        fun follow(axis: RomAxis?, values: DoubleArray): Double? {
            axis ?: return null
            val ids = candidates(axis)
            if (ids.isEmpty()) return null
            val r = ids.firstNotNullOfOrNull { id -> now[id]?.takeIf { !it.value.isNaN() } }
            if (r == null) { missing += ids.first(); return null }
            val v = convertUnits(r.value, r.units, axis.scaling.units) ?: r.value
            parts += axis.scaling.format(v) + " " + axis.scaling.units
            return axisPosition(values, v)
        }
        val col = follow(g.colAxis, g.cols)
        val row = follow(g.rowAxis, g.rows)
        return Live(col, row, parts.joinToString(", "), missing)
    }

    private val hits = HashMap<String, IntArray>()
    private var traceJob: Job? = null

    private val _tracing = MutableStateFlow<String?>(null)
    /** The table whose trace is being recorded. */
    val tracing: StateFlow<String?> = _tracing.asStateFlow()

    private val _traceTick = MutableStateFlow(0)
    /** Goes up as the trace grows, for redrawing. */
    val traceTick: StateFlow<Int> = _traceTick.asStateFlow()

    /** Samples counted in each cell of [table] (row by row), or null if none. */
    fun hits(table: RomTable): IntArray? = hits[table.name]

    /** Records which cell of [t] the engine is in, every time new readings come, until stopped. */
    fun startTrace(t: TableValues) {
        stopTrace()
        val g = grid(t)
        val cols = maxOf(1, g.cols.size)
        val rows = maxOf(1, g.rows.size)
        val counts = hits.getOrPut(t.table.name) { IntArray(cols * rows) }
        _tracing.value = t.table.name
        var n = 0
        traceJob = scope.launch {
            readings.collect { now ->
                val l = live(t, now)
                if (l.missing.isNotEmpty() || (g.colAxis != null && l.col == null)) return@collect
                val c = (l.col ?: 0.0).roundToInt().coerceIn(0, cols - 1)
                val r = (l.row ?: 0.0).roundToInt().coerceIn(0, rows - 1)
                counts[r * cols + c]++
                if (++n % 5 == 0) _traceTick.value++
            }
        }
    }

    fun stopTrace() {
        traceJob?.cancel()
        traceJob = null
        _tracing.value = null
        _traceTick.value++
    }

    fun clearTrace(table: RomTable) {
        hits[table.name]?.fill(0)
        _traceTick.value++
    }

    /** Saves [t] with its recorded trace as a PNG in Download/ZZubiRomer. */
    fun saveTraceImage(t: TableValues) {
        val loaded = _state.value as? State.Loaded ?: return
        val counts = hits[t.table.name]?.copyOf()?.takeIf { h -> h.any { it > 0 } } ?: return
        val now = java.util.Date()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now)
        val readable = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(now)
        val safe = t.table.name.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(60)
        val name = "trace_${safe}_$stamp.png"
        scope.launch {
            val text = try {
                withContext(Dispatchers.Default) {
                    val bmp = TraceImage.draw(t, counts, "${loaded.fileName} (${loaded.def.xmlId})", readable)
                    try {
                        SaveReport.save(app, name, "image/png") { out ->
                            check(bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) { "Could not write the picture" }
                        }
                    } finally { bmp.recycle() }
                }
                log("Trace saved to Download/ZZubiRomer/$name")
                "Saved Download/ZZubiRomer/$name"
            } catch (e: Exception) {
                log("Could not save the trace: ${e.message}")
                "Could not save the trace: ${e.message}"
            }
            withContext(Dispatchers.Main) { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return uri.lastPathSegment ?: "ROM"
    }

    private fun readAll(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(65536)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= 16_000_000) { "That file is too big to be a ROM." }
        }
        return out.toByteArray()
    }

    /** What a saved profile keeps: the ROM and the EcuFlash files picked. */
    fun profileSettings(): Map<String, String> = buildMap {
        lastUri?.let { put("rom", it.toString()) }
        if (_ecuFlash.value.isNotEmpty()) put("romDefs", _ecuFlash.value.joinToString("|"))
    }

    /**
     * Loading a profile: its EcuFlash files and ROM. Nothing changes while the open ROM has
     * unsaved changes, and a profile without a ROM leaves the open one alone.
     */
    fun applyProfile(s: Map<String, String>) {
        val rom = s["rom"]?.takeIf { it.isNotBlank() } ?: return
        if ((_state.value as? State.Loaded)?.image?.anyChanged == true) {
            log("The profile's ROM wasn't opened: save or close the changed ROM first")
            return
        }
        val defs = s["romDefs"].orEmpty().split('|').filter { it.isNotBlank() }
        if (defs.map(Uri::parse) != _ecuFlash.value) {
            prefs.edit().apply { if (defs.isEmpty()) remove(FLASH_PREF) else putString(FLASH_PREF, defs.joinToString("\n")) }.apply()
            _ecuFlash.value = defs.map(Uri::parse)
        } else if (rom == lastUri?.toString() && _state.value is State.Loaded) return
        open(Uri.parse(rom), reopening = true)
    }

    // Last: everything open() uses exists by now.
    init {
        prefs.getString(ROM_PREF, null)?.let { open(Uri.parse(it), reopening = true) }
    }

    companion object {
        /**
         * Logger parameters that read the same thing, for maps whose axis names one this ECU
         * doesn't give. E32 is the ECU's own engine load (g/rev); P200 is RomRaider's, from MAF and rpm.
         */
        val ALIASES = mapOf("E32" to listOf("P200"))

        private const val FLASH_PREF = "ecuFlashDefs"
        private const val ROM_PREF = "romUri"
        private const val EXPANDED_PREF = "romExpanded"
        private const val UNITS_PREF = "romUnits"

        private fun norm(u: String) = u.lowercase(Locale.US).replace("degrees", "").replace("deg", "")
            .replace("°", "").replace(" ", "").replace("(", "").replace(")", "")

        /** [v] in [from] units turned into [to] units; null if it doesn't know how. */
        fun convertUnits(v: Double, from: String, to: String): Double? {
            val f = norm(from); val t = norm(to)
            if (f == t || t.isEmpty() || f.isEmpty()) return v
            // Units with words around them, e.g. a map's "Coolant Temp (Degrees F)".
            val a0 = MapUnit.of(from); val b0 = MapUnit.of(to)
            if (a0 != null && b0 != null && a0.kind == b0.kind) return a0.to(b0, v)
            if (f == "f" && t == "c") return (v - 32) / 1.8
            if (f == "c" && t == "f") return v * 1.8 + 32
            val toKpa = mapOf("psi" to 6.894757, "kpa" to 1.0, "bar" to 100.0, "hpa" to 0.1, "mmhg" to 0.1333224, "inhg" to 3.386389)
            val a = toKpa[f]; val b = toKpa[t]
            if (a != null && b != null) return v * a / b
            return null
        }
    }
}
