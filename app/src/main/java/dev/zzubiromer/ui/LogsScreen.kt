package dev.zzubiromer.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.logger.LogFile
import dev.zzubiromer.logger.Scale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

/** The Logs page's state: the open recording, the channels shown, and the part of it in view. */
class LogViewerController(private val app: Application, private val scope: CoroutineScope) {
    /** The time span shown, and the cursor's time (null: no cursor yet), all in the log's milliseconds. */
    data class View(val fromMs: Double, val toMs: Double, val cursorMs: Double?)

    private val _file = MutableStateFlow<LogFile?>(null)
    val file: StateFlow<LogFile?> = _file.asStateFlow()
    private val _selected = MutableStateFlow<List<Int>>(emptyList())
    /** Indexes into the file's channels, in the order their graphs are stacked. */
    val selected: StateFlow<List<Int>> = _selected.asStateFlow()
    private val _view = MutableStateFlow(View(0.0, 0.0, null))
    val view: StateFlow<View> = _view.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun open(uri: Uri) {
        scope.launch {
            _loading.value = true
            try {
                val f = withContext(Dispatchers.IO) {
                    val name = runCatching {
                        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        }
                    }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
                    val text = (app.contentResolver.openInputStream(uri) ?: error("the file couldn't be opened")).use { it.bufferedReader().readText() }
                    LogFile.parse(name, text)
                }
                _file.value = f
                _selected.value = f.suggested()
                _view.value = View(f.startMs, f.endMs, null)
                _problem.value = null
            } catch (e: Exception) {
                _problem.value = "Couldn't open it: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _loading.value = false
            }
        }
    }

    fun toggle(channel: Int) {
        val s = _selected.value
        _selected.value = if (channel in s) s - channel else if (s.size < MAX_SHOWN) s + channel else s
    }

    fun setView(v: View) { _view.value = v }

    fun showAll() {
        val f = _file.value ?: return
        _view.value = _view.value.copy(fromMs = f.startMs, toMs = f.endMs)
    }

    /** Moves the cursor to the next knock after it, keeping it in view. False if there's no more knock. */
    fun nextKnock(): Boolean {
        val f = _file.value ?: return false
        val v = _view.value
        val from = v.cursorMs?.let { f.indexAt(it) } ?: (f.indexAt(v.fromMs) - 1)
        val i = f.nextKnock(from) ?: return false
        val t = f.timeMs[i]
        val span = v.toMs - v.fromMs
        val start = if (t < v.fromMs || t > v.toMs) (t - span / 2).coerceIn(f.startMs, (f.endMs - span).coerceAtLeast(f.startMs)) else v.fromMs
        _view.value = View(start, start + span, t)
        return true
    }

    companion object {
        /** Graphs stacked at once: more would be too short to read on a phone. */
        const val MAX_SHOWN = 6
    }
}

private val SURFACE = Color(0xFF1A1A19)
private val INK2 = Color(0xFFC3C2B7)
private val GRID = Color(0xFF383835)
private val CURSOR = Color(0xFFF0EFEC)
private val LINES = listOf(0xFFFF6B6B, 0xFFF5A623, 0xFF4CD08A, 0xFF6AA8FF, 0xFFD55181, 0xFF9085E9).map { Color(it) }
private const val LEFT = 46
private const val RIGHT = 8

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogsScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val logs = vm.logs
    val file by logs.file.collectAsStateWithLifecycle()
    val selected by logs.selected.collectAsStateWithLifecycle()
    val view by logs.view.collectAsStateWithLifecycle()
    val problem by logs.problem.collectAsStateWithLifecycle()
    val loading by logs.loading.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(PickLog()) { uri -> uri?.let { logs.open(it) } }
    val compact = isCompact()
    var picking by remember { mutableStateOf(false) }
    var noKnock by remember(file) { mutableStateOf(false) }
    val mafShowing by vm.maf.showing.collectAsStateWithLifecycle()
    if (mafShowing) { MafScreen(vm, modifier); return }
    val conn by vm.conn.collectAsStateWithLifecycle()
    val keepLog by vm.keepLog.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    // With "Continue log after ignition off" on, a log is meant to stay open, so there's no Disconnect here.
    val canDisconnect = !keepLog && (conn is ConnState.Connected || conn is ConnState.Waiting)

    val f0 = file
    if (compact && f0 != null) {
        // Sideways: everything in one row that scrolls, so the graphs get the height.
        Column(modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = !loading, onClick = { open.launch(arrayOf("*/*")) }) { Text(if (loading) "Opening…" else "Open…") }
                if (f0.knockChannels.isNotEmpty()) OutlinedButton(onClick = { noKnock = !logs.nextKnock() }) { Text(if (noKnock) "No more knock" else "Next knock") }
                OutlinedButton(onClick = { noKnock = false; logs.showAll() }) { Text("Show all") }
                OutlinedButton(onClick = { vm.maf.show() }) { Text("MAF scaling…") }
                FilterChip(false, onClick = { picking = true }, label = { Text("Channels…") })
                selected.forEachIndexed { k, i ->
                    FilterChip(true, onClick = { logs.toggle(i) }, label = { Text(f0.channels[i].name, color = LINES[k % LINES.size], maxLines = 1) })
                }
                if (canDisconnect) OutlinedButton(onClick = { vm.disconnect() }) { Text("Disconnect") }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            LogPlot(f0, selected, view, logs::setView, Modifier.weight(1f).fillMaxWidth())
        }
    } else Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (canDisconnect) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                recording?.let { "Recording: ${String.format(Locale.US, "%,d", it.rows)} rows. Disconnect saves it." } ?: "Connected to the car",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { vm.disconnect() }, modifier = Modifier.padding(start = 8.dp)) { Text("Disconnect") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(file?.name ?: "No log open", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    file?.let { "${LogFile.clock(it.endMs - it.startMs, tenths = false)} · ${String.format(Locale.US, "%,d", it.rows)} rows · ${it.channels.size} channels" }
                        ?: "Open a recording to look through it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(enabled = !loading, onClick = { open.launch(arrayOf("*/*")) }, modifier = Modifier.padding(start = 8.dp)) {
                Text(if (loading) "Opening…" else "Open…")
            }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        val f = file
        if (f == null) {
            Text(
                "Recordings are in Download/ZZubiRomer (zzubiromerLog_… files, and romraiderlog_… from before 0.63). " +
                    "Logs from RomRaider open too. Each channel you pick gets its own graph, one above the other; " +
                    "drag along them to read every value at that moment.",
                style = MaterialTheme.typography.bodyMedium,
            )
            return@Column
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            selected.forEachIndexed { k, i ->
                FilterChip(true, onClick = { logs.toggle(i) }, label = { Text(f.channels[i].name, color = LINES[k % LINES.size], maxLines = 1) })
            }
            FilterChip(false, onClick = { picking = true }, label = { Text("Channels…") })
        }
        LogPlot(f, selected, view, logs::setView, Modifier.weight(1f).fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            if (f.knockChannels.isNotEmpty()) OutlinedButton(onClick = { noKnock = !logs.nextKnock() }) { Text("Next knock") }
            OutlinedButton(onClick = { noKnock = false; logs.showAll() }) { Text("Show all") }
            OutlinedButton(onClick = { vm.maf.show() }) { Text("MAF…") }
            if (noKnock) Text("No more knock after the cursor.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
        }
        Text(
            "Drag to move the cursor. Two fingers: pinch to zoom, slide to move along the log.",
            style = MaterialTheme.typography.bodySmall,
        )
    }

    val f = file
    if (picking && f != null) {
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Done") } },
            title = { Text("Channels: ${selected.size}/${LogViewerController.MAX_SHOWN} picked") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(f.channels.indices.filter { f.channels[it].hasData }) { i ->
                        val on = i in selected
                        Row(
                            Modifier.fillMaxWidth().clickable { logs.toggle(i) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, onCheckedChange = { logs.toggle(i) }, enabled = on || selected.size < LogViewerController.MAX_SHOWN)
                            Text(f.channels[i].title, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
        )
    }
}

/** The selected channels stacked, each on its own scale, sharing one time axis and one cursor. */
@Composable
private fun LogPlot(f: LogFile, selected: List<Int>, view: LogViewerController.View, onView: (LogViewerController.View) -> Unit, modifier: Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val viewNow = rememberUpdatedState(view)
    val onViewNow = rememberUpdatedState(onView)
    Canvas(
        modifier.clip(RoundedCornerShape(12.dp)).background(SURFACE).pointerInput(f) {
            awaitEachGesture {
                val l = LEFT.dp.toPx()
                val w = (size.width - l - RIGHT.dp.toPx()).coerceAtLeast(1f)
                fun cursorAt(x: Float) {
                    val v = viewNow.value
                    onViewNow.value(v.copy(cursorMs = v.fromMs + ((x - l) / w).coerceIn(0f, 1f) * (v.toMs - v.fromMs)))
                }
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                cursorAt(down.position.x)
                while (true) {
                    val ev = awaitPointerEvent()
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        val v = viewNow.value
                        val full = f.endMs - f.startMs
                        if (full > 0) {
                            val span = (v.toMs - v.fromMs).coerceAtLeast(1.0)
                            val newSpan = (span / ev.calculateZoom()).coerceIn(minOf(full, 2000.0), full)
                            val at = v.fromMs + ((ev.calculateCentroid().x - l) / w).coerceIn(0f, 1f) * span
                            val from = (at - (at - v.fromMs) * newSpan / span - ev.calculatePan().x / w * newSpan)
                                .coerceIn(f.startMs, f.endMs - newSpan)
                            onViewNow.value(v.copy(fromMs = from, toMs = from + newSpan))
                        }
                    } else cursorAt(pressed[0].position.x)
                    ev.changes.forEach { it.consume() }
                }
            }
        },
    ) {
        val l = LEFT.dp.toPx()
        val r = size.width - RIGHT.dp.toPx()
        val top = 4.dp.toPx()
        val bottom = size.height - 20.dp.toPx()
        if (r <= l || bottom <= top) return@Canvas
        val span = (view.toMs - view.fromMs).takeIf { it > 0 } ?: 1.0
        fun x(t: Double) = (l + (t - view.fromMs) / span * (r - l)).toFloat()
        val small = TextStyle(color = INK2, fontSize = 10.sp)
        if (selected.isEmpty()) {
            text(tm, "Pick channels to show.", small, (l + r) / 2, (top + bottom) / 2, Align.CENTER)
        }
        val i0 = (f.indexAt(view.fromMs)).coerceAtLeast(0)
        val i1 = (f.indexAt(view.toMs) + 1).coerceAtMost(f.rows - 1)
        val cursorIndex = view.cursorMs?.let { f.indexAt(it) }
        val laneH = (bottom - top) / selected.size.coerceAtLeast(1)
        selected.forEachIndexed { k, ci ->
            val ch = f.channels[ci]
            val color = LINES[k % LINES.size]
            val laneTop = top + k * laneH
            val lt = laneTop + (if (laneH < 70.dp.toPx()) 13.dp else 16.dp).toPx()
            val lb = laneTop + laneH - 4.dp.toPx()
            if (k > 0) drawLine(GRID, Offset(0f, laneTop), Offset(size.width, laneTop), 1.dp.toPx())
            var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
            for (i in i0..i1) { val v = ch.values[i]; if (!v.isNaN()) { if (v < lo) lo = v; if (v > hi) hi = v } }
            text(tm, ch.title, small, l + 4.dp.toPx(), laneTop + 2.dp.toPx(), Align.LEFT)
            cursorIndex?.let { text(tm, value(ch.values[it]), TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold), r - 2.dp.toPx(), laneTop + 1.dp.toPx(), Align.RIGHT) }
            if (lo > hi || lb <= lt) {
                if (lb > lt) text(tm, "No data here", small, (l + r) / 2, (lt + lb) / 2 - 6.dp.toPx(), Align.CENTER)
                return@forEachIndexed
            }
            val s = Scale.around(lo, hi, steps = 2)
            fun y(v: Double) = (lb - (v - s.min) / (s.max - s.min) * (lb - lt)).toFloat()
            // A scale number stays inside its own lane, clear of the line under it.
            val labelH = tm.measure("0", small).size.height.toFloat()
            fun labelTop(at: Float) = (at - labelH / 2).coerceIn(laneTop + 1.dp.toPx(), laneTop + laneH - labelH - 2.dp.toPx())
            if (lb - lt >= 36.dp.toPx()) for (t in s.ticks) {
                drawLine(GRID, Offset(l, y(t)), Offset(r, y(t)), 1f)
                text(tm, tick(t, s.decimals), small, l - 4.dp.toPx(), labelTop(y(t)), Align.RIGHT)
            } else {
                // Too short for a scale: the lowest and highest in view instead.
                text(tm, tick(hi, s.decimals), small, l - 4.dp.toPx(), labelTop(lt), Align.RIGHT)
                text(tm, tick(lo, s.decimals), small, l - 4.dp.toPx(), labelTop(lb), Align.RIGHT)
            }
            clipRect(l, lt - 2, r, lb + 2) { trace(f, ch.values, i0, i1, ::x, ::y, color, (r - l).toInt()) }
        }
        // Time along the bottom, from the start of the recording.
        val stepS = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 1200.0, 1800.0, 3600.0)
            .firstOrNull { span / 1000 / it <= 5 } ?: 7200.0
        val stepMs = stepS * 1000
        // The cursor's time box first, so the time labels it would cover can be left out.
        val cursor = view.cursorMs?.takeIf { it in view.fromMs..view.toMs }
        val cursorLabel = cursor?.let { tm.measure(LogFile.clock(it - f.startMs), TextStyle(color = SURFACE, fontSize = 10.sp, fontWeight = FontWeight.Bold)) }
        val cursorLeft = if (cursor != null && cursorLabel != null) (x(cursor) - cursorLabel.size.width / 2f).coerceIn(0f, size.width - cursorLabel.size.width) else 0f
        var t = Math.ceil((view.fromMs - f.startMs) / stepMs) * stepMs + f.startMs
        while (t <= view.toMs) {
            drawLine(GRID, Offset(x(t), bottom), Offset(x(t), bottom + 3.dp.toPx()), 1f)
            val s = tm.measure(LogFile.clock(t - f.startMs, tenths = stepS < 10), small, maxLines = 1)
            val sl = x(t) - s.size.width / 2f
            val covered = cursorLabel != null && sl < cursorLeft + cursorLabel.size.width + 6.dp.toPx() && sl + s.size.width > cursorLeft - 6.dp.toPx()
            if (!covered) drawText(s, topLeft = Offset(sl, bottom + 4.dp.toPx()))
            t += stepMs
        }
        if (cursor != null && cursorLabel != null) {
            drawLine(CURSOR, Offset(x(cursor), top), Offset(x(cursor), bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            drawRect(CURSOR, Offset(cursorLeft - 3, bottom + 2.dp.toPx()), androidx.compose.ui.geometry.Size(cursorLabel.size.width + 6f, cursorLabel.size.height.toFloat()))
            drawText(cursorLabel, topLeft = Offset(cursorLeft, bottom + 2.dp.toPx()))
        }
    }
}

/** One channel's line. With more rows than pixels, each pixel column shows the lowest and highest, so a knock spike isn't lost. */
private fun DrawScope.trace(f: LogFile, values: DoubleArray, i0: Int, i1: Int, x: (Double) -> Float, y: (Double) -> Float, color: Color, px: Int) {
    val path = Path()
    var started = false
    if (i1 - i0 <= px * 2) {
        for (i in i0..i1) {
            val v = values[i]
            if (v.isNaN()) { started = false; continue }
            if (started) path.lineTo(x(f.timeMs[i]), y(v)) else { path.moveTo(x(f.timeMs[i]), y(v)); started = true }
        }
    } else {
        var col = Int.MIN_VALUE; var lo = 0.0; var hi = 0.0; var cx = 0f
        fun flush() {
            if (col == Int.MIN_VALUE) return
            if (started) path.lineTo(cx, y(lo)) else { path.moveTo(cx, y(lo)); started = true }
            path.lineTo(cx, y(hi))
        }
        for (i in i0..i1) {
            val v = values[i]
            if (v.isNaN()) { flush(); col = Int.MIN_VALUE; started = false; continue }
            val xi = x(f.timeMs[i])
            val c = xi.toInt()
            if (c != col) { flush(); col = c; lo = v; hi = v; cx = xi } else { if (v < lo) lo = v; if (v > hi) hi = v }
        }
        flush()
    }
    drawPath(path, color, style = Stroke(1.6.dp.toPx()))
}

private enum class Align { LEFT, CENTER, RIGHT }

private fun DrawScope.text(tm: TextMeasurer, s: String, style: TextStyle, x: Float, y: Float, align: Align) {
    val m = tm.measure(s, style, maxLines = 1)
    val left = when (align) { Align.LEFT -> x; Align.CENTER -> x - m.size.width / 2f; Align.RIGHT -> x - m.size.width }
    drawText(m, topLeft = Offset(left, y))
}

private fun value(v: Double): String = when {
    v.isNaN() -> "—"
    abs(v) >= 100 -> String.format(Locale.US, "%.0f", v)
    abs(v) >= 10 -> String.format(Locale.US, "%.1f", v)
    else -> String.format(Locale.US, "%.2f", v)
}

private fun tick(v: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals.coerceAtMost(3)}f", v)
