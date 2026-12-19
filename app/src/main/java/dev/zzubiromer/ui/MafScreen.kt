package dev.zzubiromer.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.rom.RomImage
import dev.zzubiromer.core.rom.RomTable
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.TableValues
import dev.zzubiromer.logger.LogFile
import dev.zzubiromer.logger.MafScaling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** The MAF scaling tool (from the Logs page): logs in, a change per MAF voltage out, applied to the open ROM on request. */
class MafController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val rom: RomController,
    private val openLog: StateFlow<LogFile?>,
) {
    data class Settings(
        val mode: MafScaling.Mode = MafScaling.Mode.CLOSED,
        val filters: MafScaling.Filters = MafScaling.Filters(),
        val smooth: Boolean = true,
        val limit: Boolean = true,
    )

    /** What's shown: the readings used, the voltages, and the ROM's MAF table if one is open. */
    class Out(
        val result: MafScaling.Result,
        val bins: List<MafScaling.Bin>,
        val romName: String?,
        val table: RomTable?,
    ) {
        val changes get() = bins.count { it.changes }
    }

    val showing = MutableStateFlow(false)
    private val _logs = MutableStateFlow<List<LogFile>>(emptyList())
    val logs: StateFlow<List<LogFile>> = _logs.asStateFlow()
    val settings = MutableStateFlow(Settings())
    private val _out = MutableStateFlow<Out?>(null)
    val out: StateFlow<Out?> = _out.asStateFlow()
    private val _message = MutableStateFlow<Pair<Boolean, String>?>(null)
    val message: StateFlow<Pair<Boolean, String>?> = _message.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** After Apply, until the logs or settings change: the same logs mustn't be applied twice. */
    private val _applied = MutableStateFlow(false)
    val applied: StateFlow<Boolean> = _applied.asStateFlow()
    private var undo: Triple<RomImage, RomTable, List<Pair<Int, Double>>>? = null
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var watching: Job? = null

    /** Opens the tool with the log open on the Logs page in it. */
    fun show() {
        openLog.value?.let { f -> if (_logs.value.none { it === f }) _logs.value = _logs.value + f }
        showing.value = true
        if (watching == null) watching = scope.launch {
            combine(_logs, settings, rom.state, rom.version) { l, s, _, _ -> l to s }.collectLatest { (l, s) ->
                // Just applied to this ROM: keep showing what was applied, rather than a second step from the same logs.
                if (_applied.value && (rom.state.value as? RomController.State.Loaded)?.image === undo?.first) return@collectLatest
                _applied.value = false
                _busy.value = true
                _out.value = withContext(Dispatchers.Default) { compute(l, s) }
                _busy.value = false
            }
        }
    }

    fun hide() { showing.value = false }

    fun change(s: Settings) { settings.value = s; _applied.value = false }

    fun addLogs(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val problems = ArrayList<String>()
            val read = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val name = runCatching {
                        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }.getOrNull() ?: "log"
                    try {
                        val text = (app.contentResolver.openInputStream(uri) ?: error("couldn't be opened")).use { it.bufferedReader().readText() }
                        LogFile.parse(name, text)
                    } catch (e: Exception) { problems += "$name: ${e.message}"; null }
                }
            }
            _logs.value = _logs.value + read.filter { r -> _logs.value.none { it.name == r.name && it.rows == r.rows } }
            _applied.value = false
            _message.value = if (problems.isEmpty()) null else false to problems.joinToString("\n")
        }
    }

    fun removeLog(f: LogFile) { _logs.value = _logs.value - f; _applied.value = false }

    private fun table(): Pair<RomController.State.Loaded, RomTable>? {
        val s = rom.state.value as? RomController.State.Loaded ?: return null
        val twoD = s.def.tables.filter { it.kind == TableKind.TWO_D }
        val t = twoD.firstOrNull { it.name.trim().equals(TABLE, ignoreCase = true) }
            ?: twoD.firstOrNull { it.name.startsWith(TABLE, ignoreCase = true) && !it.name.contains("reference", ignoreCase = true) }
            ?: return null
        return s to t
    }

    private fun compute(logs: List<LogFile>, s: Settings): Out {
        val result = MafScaling.points(logs, s.mode, s.filters)
        val found = table()
        val (volts, now) = found?.let { (st, t) ->
            val v = TableValues(t, st.image)
            val axis = t.y ?: t.x
            (axis?.let { v.axisValues(it) } ?: DoubleArray(t.sizeY) { it.toDouble() }) to DoubleArray(t.sizeY) { v.value(0, it) }
        } ?: (MafScaling.DEFAULT_VOLTS to null)
        val bins = MafScaling.bins(result.points, volts, now, s.filters.minRows, s.smooth, if (s.limit) LIMIT else null)
        return Out(result, bins, (rom.state.value as? RomController.State.Loaded)?.fileName, found?.second)
    }

    /** Writes the new values into the open ROM's MAF Sensor Scaling table (in the editor, not the ECU). */
    fun apply() {
        val o = _out.value ?: return
        val (st, t) = table() ?: run { _message.value = false to "Open a ROM with a MAF Sensor Scaling table in the ROM editor first."; return }
        if (t !== o.table) return
        val v = TableValues(t, st.image)
        val old = ArrayList<Pair<Int, Double>>()
        var n = 0
        o.bins.forEachIndexed { i, b ->
            if (b.changes && b.new != null) {
                old += i to v.value(0, i)
                if (v.set(0, i, b.new)) n++
            }
        }
        if (n == 0) { _message.value = false to "The table can't be written with this definition."; return }
        undo = Triple(st.image, t, old)
        _canUndo.value = true
        _applied.value = true
        rom.edited()
        _message.value = true to "Changed $n values in ${t.name.trim()}. Check it in the ROM editor on the Diagnostics page, then save the ROM. " +
            "Flash it and log again before the next step."
    }

    fun undoApply() {
        val (image, t, old) = undo ?: return
        val s = rom.state.value as? RomController.State.Loaded
        if (s?.image !== image) { _message.value = false to "The ROM has changed since; undo it in the ROM editor."; undo = null; _canUndo.value = false; return }
        val v = TableValues(t, image)
        old.forEach { (i, value) -> v.set(0, i, value) }
        undo = null
        _canUndo.value = false
        _applied.value = false
        rom.edited()
        _message.value = true to "Put back the ${old.size} values as they were."
    }

    fun saveCsv() {
        val o = _out.value ?: return
        scope.launch {
            _message.value = try {
                val name = "zzubiromerMaf_${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.csv"
                withContext(Dispatchers.IO) {
                    SaveReport.save(app, name, "text/csv") { out ->
                        val s = settings.value
                        out.write(buildString {
                            append("MAF scaling,${s.mode.label}\r\nLogs,${_logs.value.joinToString(" ") { it.name.replace(",", " ") }}\r\n")
                            append("ROM,${o.romName?.replace(",", " ") ?: "none"}\r\n\r\n")
                            append("MAF V,Readings,Change %,Now g/s,New g/s\r\n")
                            o.bins.forEach { b ->
                                append("${f(b.volts, 2)},${b.rows},${b.percent?.let { f(it, 2) } ?: ""},${b.now?.let { f(it, 3) } ?: ""},${b.new?.let { f(it, 3) } ?: ""}\r\n")
                            }
                        }.toByteArray())
                    }
                }
                true to "Saved $name in Download/ZZubiRomer."
            } catch (e: Exception) { false to "Couldn't save: ${e.message}" }
        }
    }

    companion object {
        const val TABLE = "MAF Sensor Scaling"
        /** The most one step changes a value, with the limit on, in %. */
        const val LIMIT = 5.0
        fun f(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)
    }
}

private val PLOT_BG = Color(0xFF1A1A19)
private val PLOT_GRID = Color(0xFF383835)
private val PLOT_INK = Color(0xFFC3C2B7)
private val BAND = Color(0xFF2A3A2A)
private val AVG = Color(0xFF4CD08A)
private val DOT_CL = Color(0x996AA8FF)
private val DOT_OL = Color(0x99F5A623)
private val LEAN = Color(0xFFF5A623)
private val RICH = Color(0xFF6AA8FF)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MafScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val maf = vm.maf
    val logs by maf.logs.collectAsStateWithLifecycle()
    val s by maf.settings.collectAsStateWithLifecycle()
    val out by maf.out.collectAsStateWithLifecycle()
    val message by maf.message.collectAsStateWithLifecycle()
    val applied by maf.applied.collectAsStateWithLifecycle()
    val canUndo by maf.canUndo.collectAsStateWithLifecycle()
    val busy by maf.busy.collectAsStateWithLifecycle()
    val addLogs = rememberLauncherForActivityResult(PickLogs()) { maf.addLogs(it) }
    var filtering by remember { mutableStateOf(false) }
    // The phone's Back goes back to the log, like the button at the top.
    BackHandler { maf.hide() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { maf.hide() }) { Text("‹ Back to the log") }
            Text("MAF scaling", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp))
        }
        SectionCard("Logs", action = { OutlinedButton(onClick = { addLogs.launch(arrayOf("*/*")) }) { Text("Add log…") } }) {
            if (logs.isEmpty()) Text("Add the logs to work from.", style = MaterialTheme.typography.bodySmall)
            logs.forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${l.name} · ${LogFile.clock(l.endMs - l.startMs, tenths = false)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { maf.removeLog(l) }) { Text("Remove") }
                }
            }
            out?.let { o ->
                Text(
                    "${String.format(Locale.US, "%,d", o.result.points.size)} of ${String.format(Locale.US, "%,d", o.result.rows)} readings used." +
                        if (busy) " Working…" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    o.romName?.let { if (o.table != null) "ROM open: $it" else "ROM open: $it, but its definition has no MAF Sensor Scaling table." }
                        ?: "No ROM open: open one in the ROM editor (Diagnostics) to see the table's values and apply the changes.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        SectionCard("Readings from") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MafScaling.Mode.entries.forEach { m -> FilterChip(s.mode == m, onClick = { maf.change(s.copy(mode = m)) }, label = { Text(m.label) }) }
            }
            Text(
                when (s.mode) {
                    MafScaling.Mode.CLOSED -> "Closed loop (CL/OL Fueling 8): A/F Correction #1 + A/F Learning #1. Cruising and light throttle."
                    MafScaling.Mode.OPEN -> "Open loop (CL/OL Fueling 10): the wideband against Final Fueling Base, + A/F Learning #1. Under boost."
                    MafScaling.Mode.BOTH -> "Closed loop where the ECU was in closed loop, the wideband where it was in open loop."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            val fl = s.filters
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Used: coolant ≥ ${fl.minCoolantC.toInt()} °C; closed loop with airflow changing under ${fl.maxAirflowChange.toInt()} %/s, " +
                        "${MafController.f(fl.settleSeconds, 1)} s after the throttle moves; open loop with the pedal at ${fl.minOpenPedal.toInt()} % or more, after ${MafController.f(fl.openSettleSeconds, 1)} s, " +
                        "wideband ${MafController.f(fl.widebandDelaySeconds, 2)} s later; at least ${fl.minRows} readings per voltage.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { filtering = true }) { Text("Filters…") }
            }
            out?.result?.missing?.takeIf { it.isNotEmpty() }?.let {
                Text("Not in the log: ${it.joinToString()}. Tick them on the Parameters page and log again.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        out?.let { o ->
            SectionCard("Change by MAF voltage") {
                MafPlot(o, Modifier.fillMaxWidth().height(220.dp))
                Text("Dots: readings (blue closed loop, orange open loop). Line: the change at each voltage. Green band: within ±2 %, near enough.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                val shown = o.bins.filter { it.rows > 0 }
                if (shown.isEmpty()) Text("No readings passed the filters.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                else {
                    Row(Modifier.padding(top = 8.dp)) {
                        listOf("MAF V", "Readings", "Change", "Now g/s", "New g/s").forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall) }
                    }
                    shown.forEach { b ->
                        val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        val dim = if (b.percent == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                        Row {
                            Text(MafController.f(b.volts, 2), Modifier.weight(1f), style = mono, color = dim)
                            Text("${b.rows}", Modifier.weight(1f), style = mono, color = dim)
                            Text(
                                b.percent?.let { (if (it >= 0) "+" else "") + MafController.f(it, 1) + " %" } ?: "too few",
                                Modifier.weight(1f), style = mono,
                                color = b.percent?.let { if (it > 2) LEAN else if (it < -2) RICH else dim } ?: dim,
                            )
                            Text(b.now?.let { MafController.f(it, 2) } ?: "—", Modifier.weight(1f), style = mono, color = dim)
                            Text(if (b.changes) MafController.f(b.new!!, 2) else if (b.now != null) "same" else "—", Modifier.weight(1f), style = mono, color = dim)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    FilterChip(s.smooth, onClick = { maf.change(s.copy(smooth = !s.smooth)) }, label = { Text("Smooth") })
                    FilterChip(s.limit, onClick = { maf.change(s.copy(limit = !s.limit)) }, label = { Text("Limit ±${MafController.LIMIT.toInt()} % per step") })
                }
                MafScaling.notRising(o.bins).takeIf { it.isNotEmpty() }?.let { v ->
                    Text(
                        "The new values don't rise at ${v.joinToString { MafController.f(it, 2) + " V" }}. Turn on Smooth or Limit, or log more there.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(enabled = o.table != null && o.changes > 0 && !applied && !busy, onClick = { maf.apply() }) {
                        Text(if (applied) "Applied" else "Apply to MAF Sensor Scaling")
                    }
                    if (applied) Text("The table shows the step applied. Flash the ROM and log again for the next one.", style = MaterialTheme.typography.bodySmall)
                    if (canUndo) OutlinedButton(onClick = { maf.undoApply() }) { Text("Undo") }
                    OutlinedButton(onClick = { maf.saveCsv() }) { Text("Save CSV") }
                }
                Text(
                    "Apply changes the open ROM's table in the ROM editor, marked as edited. Check it there, then save the ROM. Nothing goes to the ECU. " +
                        "Work in steps: apply, flash, log again, and repeat until it's within about ±2 %.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        message?.let { (good, text) ->
            Text(text, color = if (good) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }

    if (filtering) {
        val fl = s.filters
        AlertDialog(
            onDismissRequest = { filtering = false },
            confirmButton = { TextButton(onClick = { filtering = false }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { maf.change(s.copy(filters = MafScaling.Filters())) }) { Text("Defaults") } },
            title = { Text("Filters") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Stepper("Coolant at least", "${fl.minCoolantC.toInt()} °C") { d -> maf.change(s.copy(filters = fl.copy(minCoolantC = (fl.minCoolantC + d * 5).coerceIn(50.0, 95.0)))) }
                    Stepper("Airflow changing under", "${fl.maxAirflowChange.toInt()} %/s") { d -> maf.change(s.copy(filters = fl.copy(maxAirflowChange = (fl.maxAirflowChange + d * 2).coerceIn(2.0, 40.0)))) }
                    Stepper("After the throttle moves", "${MafController.f(fl.settleSeconds, 1)} s") { d -> maf.change(s.copy(filters = fl.copy(settleSeconds = (fl.settleSeconds + d * 0.5).coerceIn(0.0, 6.0)))) }
                    Stepper("Open loop: pedal at least", "${fl.minOpenPedal.toInt()} %") { d -> maf.change(s.copy(filters = fl.copy(minOpenPedal = (fl.minOpenPedal + d * 5).coerceIn(30.0, 100.0)))) }
                    Stepper("Open loop for at least", "${MafController.f(fl.openSettleSeconds, 1)} s") { d -> maf.change(s.copy(filters = fl.copy(openSettleSeconds = (fl.openSettleSeconds + d * 0.5).coerceIn(0.0, 4.0)))) }
                    Stepper("Wideband later by", "${MafController.f(fl.widebandDelaySeconds, 2)} s") { d -> maf.change(s.copy(filters = fl.copy(widebandDelaySeconds = (fl.widebandDelaySeconds + d * 0.05).coerceIn(0.0, 1.5)))) }
                    Stepper("Readings per voltage", "${fl.minRows}") { d -> maf.change(s.copy(filters = fl.copy(minRows = (fl.minRows + d * 5).coerceIn(5, 200)))) }
                }
            },
        )
    }
}

@Composable
private fun Stepper(label: String, value: String, step: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { step(-1) }) { Text("−") }
        Text(value, Modifier.width(76.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        TextButton(onClick = { step(1) }) { Text("+") }
    }
}

/** The readings and the change per voltage, on one chart: correction % up the side, MAF voltage along the bottom. */
@Composable
private fun MafPlot(o: MafController.Out, modifier: Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 32)
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(PLOT_BG)) {
        val l = 40.dp.toPx(); val r = size.width - 8.dp.toPx(); val top = 8.dp.toPx(); val bottom = size.height - 20.dp.toPx()
        val used = o.bins.filter { it.rows > 0 }
        val pts = o.result.points
        val vLo = floor(((used.minOfOrNull { it.volts } ?: 1.0) - 0.1) * 2) / 2
        val vHi = ceil(((used.maxOfOrNull { it.volts } ?: 4.0) + 0.1) * 2) / 2
        val reach = (o.bins.mapNotNull { it.percent }.maxOfOrNull { abs(it) } ?: 0.0).coerceAtLeast(6.0).coerceAtMost(25.0)
        val pMax = ceil(reach / 2) * 2
        fun x(v: Double) = (l + (v - vLo) / (vHi - vLo) * (r - l)).toFloat()
        fun y(p: Double) = (bottom - (p.coerceIn(-pMax, pMax) + pMax) / (2 * pMax) * (bottom - top)).toFloat()
        val small = TextStyle(color = PLOT_INK, fontSize = 10.sp)
        drawRect(BAND, Offset(l, y(2.0)), androidx.compose.ui.geometry.Size(r - l, y(-2.0) - y(2.0)))
        val step = if (pMax <= 8) 2.0 else if (pMax <= 16) 4.0 else 5.0
        var p = -floor(pMax / step) * step
        while (p <= pMax + 1e-9) {
            drawLine(PLOT_GRID, Offset(l, y(p)), Offset(r, y(p)), if (p == 0.0) 2f else 1f)
            val m = tm.measure((if (p > 0) "+" else "") + p.toInt() + "%", small)
            drawText(m, topLeft = Offset(l - 4.dp.toPx() - m.size.width, y(p) - m.size.height / 2))
            p += step
        }
        var v = vLo
        while (v <= vHi + 1e-9) {
            val m = tm.measure(MafController.f(v, 1) + " V", small)
            drawText(m, topLeft = Offset((x(v) - m.size.width / 2).coerceIn(0f, size.width - m.size.width - 2.dp.toPx()), bottom + 3.dp.toPx()))
            v += 0.5
        }
        // At most a few thousand dots: enough to see the spread.
        val every = (pts.size / 4000).coerceAtLeast(1)
        for (i in pts.indices step every) {
            val pt = pts[i]
            if (pt.volts < vLo || pt.volts > vHi) continue
            drawCircle(if (pt.open) DOT_OL else DOT_CL, 1.6.dp.toPx(), Offset(x(pt.volts), y(pt.percent)))
        }
        val path = Path(); var started = false
        for (b in o.bins) {
            val pc = b.percent
            if (pc == null) { started = false; continue }
            if (started) path.lineTo(x(b.volts), y(pc)) else { path.moveTo(x(b.volts), y(pc)); started = true }
            drawCircle(AVG, 2.5.dp.toPx(), Offset(x(b.volts), y(pc)))
        }
        drawPath(path, AVG, style = Stroke(2.dp.toPx()))
    }
}
