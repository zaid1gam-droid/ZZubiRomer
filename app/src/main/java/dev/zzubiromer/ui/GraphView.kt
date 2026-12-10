package dev.zzubiromer.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.Alarm
import dev.zzubiromer.logger.Points
import dev.zzubiromer.logger.Redline
import dev.zzubiromer.logger.Scale
import dev.zzubiromer.logger.Series
import java.util.Locale

// Graphs are dark in every skin, like RomRaider's. The line colours are a fixed,
// colour-blind-checked set made for this surface.
private val SURFACE = Color(0xFF1A1A19)
private val INK = Color(0xFFF0EFEC)
private val INK2 = Color(0xFFC3C2B7)
private val GRID = Color(0xFF383835)
private val ALARM = Color(0xFFFF5A52)
private val LINES = listOf(0xFF3987E5, 0xFFD95926, 0xFF199E70, 0xFFC98500, 0xFFD55181, 0xFF0CA30C, 0xFF9085E9, 0xFFE66767).map { Color(it) }
private val NIGHT_INK = Color(0xFFD9822B)
private val NIGHT_INK2 = Color(0xFF9A6228)
private val NIGHT_GRID = Color(0xFF2A1D10)

private val WINDOWS = listOf(10, 30, 60, 120)

private class Trace(val p: LoggerParam, val conv: Conversion?, val units: String, val key: String) {
    val isSwitch = p is LoggerParam.Switch
    fun text(v: Float): String = when {
        v.isNaN() -> "—"
        isSwitch -> if (v > 0.5f) "On" else "Off"
        conv != null -> conv.format(v.toDouble())
        else -> String.format(Locale.US, "%.0f", v)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GraphView(vm: LoggerEngine, shown: List<LoggerParam>, night: Boolean, textColor: Color, online: Boolean, resets: Int, modifier: Modifier = Modifier) {
    val units by vm.units.collectAsStateWithLifecycle()
    val alarms by vm.alarms.collectAsStateWithLifecycle()
    val seconds by vm.graphSeconds.collectAsStateWithLifecycle()
    val combine by vm.graphCombine.collectAsStateWithLifecycle()

    val traces = shown.map { p ->
        val conv = p.conversions.getOrNull(units[p.id] ?: 0)
        // Must match the units of the readings (a parameter without conversions reads "raw").
        val u = if (p is LoggerParam.Switch) "" else conv?.units ?: "raw"
        Trace(p, conv, u, Redline.key(p.id, u))
    }

    // Paused: the history is copied, so the picture stays put while logging carries on.
    var frozen by remember { mutableStateOf<Map<String, Series>?>(null) }
    val now = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(frozen != null, online, resets) {
        if (!online) {
            // Nothing new is coming: stay at the end of the last session.
            frozen = null
            now.longValue = vm.telemetry.lastTime() ?: SystemClock.elapsedRealtime()
            return@LaunchedEffect
        }
        if (frozen != null) return@LaunchedEffect
        var last = 0L
        while (true) withFrameMillis { if (it - last >= 30) { last = it; now.longValue = SystemClock.elapsedRealtime() } }
    }
    val seriesOf: (Trace) -> Series? = { t -> frozen.let { if (it != null) it[t.key] else vm.telemetry.series(t.key) } }

    // The crosshair's position across the graph (0..1), shared by all graphs.
    val cross = remember { mutableStateOf<Float?>(null) }
    // Colours stick to a parameter while the view is open, whatever else is added or removed.
    val slots = remember { mutableStateMapOf<String, Int>() }
    val hidden = remember { mutableStateMapOf<String, Boolean>() }

    val ink = if (night) NIGHT_INK else INK
    val ink2 = if (night) NIGHT_INK2 else INK2
    val grid = if (night) NIGHT_GRID else GRID
    val surface = if (night) Color.Black else SURFACE

    val compact = isCompact()
    // Sideways, the graphs sit two across and as tall as the screen allows.
    val tall = if (compact) (LocalConfiguration.current.screenHeightDp - 205).coerceIn(110, 300).dp else 150.dp
    Column(modifier.fillMaxSize()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            LabeledSwitch("Combine", combine, night) { vm.setGraphCombine(it) }
            TextButton(onClick = { vm.setGraphSeconds(WINDOWS[(WINDOWS.indexOf(seconds) + 1) % WINDOWS.size]) }) {
                Text("Last $seconds s", color = textColor)
            }
            if (online) TextButton(onClick = {
                frozen = if (frozen != null) null else {
                    now.longValue = SystemClock.elapsedRealtime()
                    traces.mapNotNull { t -> vm.telemetry.series(t.key)?.let { t.key to it.copy() } }.toMap()
                }
            }) { Text(if (frozen == null) "Pause" else "Resume", color = textColor) }
        }

        if (combine) {
            val known = traces.map { it.p.id }.toSet()
            (slots.keys - known).forEach { slots.remove(it) }
            traces.forEach { t ->
                if (t.p.id !in slots) (LINES.indices - slots.values.toSet()).firstOrNull()?.let { slots[t.p.id] = it }
            }
            val drawn = traces.filter { it.p.id in slots }
            val rest = traces.filter { it.p.id !in slots }
            val legend: @Composable () -> Unit = {
                Text("Each line has its own scale. Tap a name to hide it.", color = ink2, fontSize = 11.sp)
                LazyColumn(if (compact) Modifier.fillMaxSize() else Modifier.height(minOf(drawn.size * 26 + (if (rest.isEmpty()) 0 else 34), 180).dp)) {
                    items(drawn, key = { it.p.id }) { t ->
                        val off = hidden[t.p.id] == true
                        Row(
                            Modifier.fillMaxWidth().height(26.dp).clickable { hidden[t.p.id] = !off },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(width = 14.dp, height = 4.dp).background(if (off) grid else LINES[slots[t.p.id] ?: 0]))
                            Spacer(Modifier.width(8.dp))
                            Text(t.p.name, color = if (off) ink2.copy(alpha = 0.5f) else ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Value(t, seriesOf, now, seconds, cross, ink, 13)
                        }
                    }
                    if (rest.isNotEmpty()) item {
                        Text("Not drawn (8 lines at most): " + rest.joinToString { it.p.name }, color = ink2, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val plot: @Composable (Modifier) -> Unit = { m ->
                Plot(
                    drawn.filter { hidden[it.p.id] != true }, seriesOf, { LINES[slots[it.p.id] ?: 0] }, emptyMap(),
                    now, seconds, cross, ink2, grid, combined = true, m,
                )
            }
            val card = Modifier.fillMaxSize().padding(if (compact) 4.dp else 8.dp).background(surface, RoundedCornerShape(12.dp)).padding(8.dp)
            if (compact) Row(card) {
                plot(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(8.dp))
                Column(Modifier.width(250.dp).fillMaxHeight()) { legend() }
            } else Column(card) {
                plot(Modifier.weight(1f).fillMaxWidth())
                legend()
            }
        } else {
            LazyVerticalGrid(
                GridCells.Fixed(if (compact && traces.size > 1) 2 else 1),
                Modifier.fillMaxSize().padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(traces, key = { it.p.id }) { t ->
                    Column(
                        Modifier.fillMaxWidth().background(surface, RoundedCornerShape(12.dp))
                            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.p.name, color = if (vm.telemetry.latched(t.key)) ALARM else ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { vm.cycleUnits(t.p) })
                            Spacer(Modifier.width(8.dp))
                            Value(t, seriesOf, now, seconds, cross, ink, 15)
                        }
                        Plot(
                            listOf(t), seriesOf, { if (night) NIGHT_INK else LINES[0] }, alarms,
                            now, seconds, cross, ink2, grid, combined = false,
                            Modifier.fillMaxWidth().height(if (compact) tall else if (t.isSwitch) 90.dp else if (traces.size == 1) 360.dp else tall),
                        )
                    }
                }
            }
        }
    }
}

/** The value now, or under the crosshair. Reads the clock here so only this text recomposes. */
@Composable
private fun Value(t: Trace, seriesOf: (Trace) -> Series?, now: State<Long>, seconds: Int, cross: State<Float?>, color: Color, size: Int) {
    val end = now.value
    val at = cross.value?.let { end - ((1 - it) * seconds * 1000).toLong() } ?: end
    val v = seriesOf(t)?.valueBefore(at) ?: Float.NaN
    Text("${t.text(v)} ${t.units}", color = color, fontSize = size.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** A scrolling line graph. [combined] draws several lines, each on its own scale, with no value axis. */
@Composable
private fun Plot(
    traces: List<Trace>,
    seriesOf: (Trace) -> Series?,
    colorOf: (Trace) -> Color,
    alarms: Map<String, Alarm>,
    now: State<Long>,
    seconds: Int,
    cross: androidx.compose.runtime.MutableState<Float?>,
    ink2: Color,
    grid: Color,
    combined: Boolean,
    modifier: Modifier,
) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    val isCombined = rememberUpdatedState(combined)
    Canvas(
        modifier
            .pointerInput(Unit) {
                val frac = { x: Float ->
                    val left = if (isCombined.value) 4.dp.toPx() else LEFT.dp.toPx()
                    ((x - left) / (size.width - left - RIGHT.dp.toPx())).coerceIn(0f, 1f)
                }
                detectTapGestures { cross.value = if (cross.value == null) frac(it.x) else null }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val left = if (isCombined.value) 4.dp.toPx() else LEFT.dp.toPx()
                    cross.value = ((change.position.x - left) / (size.width - left - RIGHT.dp.toPx())).coerceIn(0f, 1f)
                }
            },
    ) {
        val left = if (combined) 4.dp.toPx() else LEFT.dp.toPx()
        val right = size.width - RIGHT.dp.toPx()
        val top = 6.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return@Canvas
        val to = now.value
        val span = seconds * 1000L
        val from = to - span
        val step = (span / 300).coerceAtLeast(1)

        // Time axis: seconds ago.
        val each = when { seconds <= 10 -> 2; seconds <= 30 -> 5; seconds <= 60 -> 10; else -> 20 }
        for (s in 0..seconds step each) {
            val x = right - w * s / seconds
            drawLine(grid, Offset(x, top), Offset(x, bottom), 1f)
            label(tm, if (s == 0) "now" else "-${s}s", ink2, x, bottom + 7.dp.toPx(), center = true)
        }

        for (t in traces) {
            val pts = seriesOf(t)?.points(from, to, step)
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            if (pts != null) for (i in 0 until pts.size) {
                val v = pts.values[i].toDouble()
                if (!v.isNaN() && !v.isInfinite()) { if (v < lo) lo = v; if (v > hi) hi = v }
            }
            val empty = lo > hi
            val scale = when {
                t.isSwitch -> Scale(-0.15, 1.15, listOf(0.0, 1.0), 0)
                empty -> null
                else -> Scale.around(lo, hi)
            }
            val y = { v: Double -> (bottom - h * ((v - scale!!.min) / (scale.max - scale.min))).toFloat() }
            if (!combined && scale != null) {
                for (v in scale.ticks) {
                    drawLine(grid, Offset(left, y(v)), Offset(right, y(v)), 1f)
                    val text = if (t.isSwitch) (if (v > 0) "On" else "Off") else tick(v, scale.decimals)
                    label(tm, text, ink2, left - 4.dp.toPx(), y(v), center = false)
                }
                // The alarm threshold, when it's within view.
                alarms[t.key]?.takeIf { it.enabled && it.threshold >= scale.min && it.threshold <= scale.max }?.let {
                    drawLine(
                        ALARM, Offset(left, y(it.threshold)), Offset(right, y(it.threshold)), 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    )
                }
            }
            if (empty && !combined) {
                label(tm, "No data", ink2, left + w / 2, top + h / 2, center = true)
            } else if (!empty && pts != null && scale != null) {
                clipRect(left, top - 2, right, bottom + 2) { line(pts, from, span, left, w, t.isSwitch, colorOf(t), y) }
            }
        }

        cross.value?.let { f ->
            val x = left + w * f
            drawLine(ink2, Offset(x, top), Offset(x, bottom), 1.dp.toPx())
            val ago = (1 - f) * seconds
            label(tm, String.format(Locale.US, "-%.1fs", ago), ink2, x, top, center = true)
        }
    }
}

private const val LEFT = 52
private const val RIGHT = 14

private fun tick(v: Double, decimals: Int): String {
    if (kotlin.math.abs(v) >= 1e6) return String.format(Locale.US, "%.1e", v)
    val s = String.format(Locale.US, "%.${decimals.coerceAtMost(4)}f", v)
    return if (s.startsWith("-") && s.none { it in '1'..'9' }) s.drop(1) else s
}

private fun DrawScope.line(pts: Points, from: Long, span: Long, left: Float, w: Float, steps: Boolean, color: Color, y: (Double) -> Float) {
    val path = Path()
    var pen = false
    var lastY = 0f
    for (i in 0 until pts.size) {
        val v = pts.values[i]
        if (v.isNaN() || v.isInfinite()) { pen = false; continue }
        val x = left + w * (pts.times[i] - from).toFloat() / span
        val yy = y(v.toDouble())
        if (!pen) path.moveTo(x, yy) else {
            if (steps) path.lineTo(x, lastY)
            path.lineTo(x, yy)
        }
        pen = true
        lastY = yy
    }
    drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** [center]: centred on x, top at y, kept on the canvas. Otherwise right-aligned to x, centred on y. */
private fun DrawScope.label(tm: TextMeasurer, text: String, color: Color, x: Float, y: Float, center: Boolean) {
    val m = tm.measure(text, TextStyle(color = color, fontSize = 10.sp), maxLines = 1)
    val w = m.size.width
    val at = if (center) Offset((x - w / 2).coerceIn(0f, (size.width - w).coerceAtLeast(0f)), y)
    else Offset((x - w).coerceAtLeast(0f), (y - m.size.height / 2).coerceAtLeast(0f))
    drawText(m, topLeft = at)
}
