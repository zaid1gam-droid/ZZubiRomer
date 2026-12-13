package dev.zzubiromer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.rom.RomAxis
import dev.zzubiromer.core.rom.RomTable
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.niceStep
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/** The arithmetic behind the graphs, apart from any drawing. */
object GraphMath {
    /** Whether [t] has enough points to draw. */
    fun graphable(t: RomTable) = when (t.kind) {
        TableKind.TWO_D -> t.sizeY >= 2
        TableKind.THREE_D -> t.sizeX >= 2 && t.sizeY >= 2
        else -> false
    }

    /**
     * Where each breakpoint of an axis goes, 0 to 1: spaced by its value, so the slopes are true.
     * An axis that isn't numbers going steadily one way (gear names, unused cells) is spaced evenly.
     */
    fun positions(values: DoubleArray?, n: Int): FloatArray {
        val v = values?.takeIf { it.size == n && n > 1 && it.all { d -> d.isFinite() } }
        val steady = v != null && ((1 until n).all { v[it] > v[it - 1] } || (1 until n).all { v[it] < v[it - 1] })
        return FloatArray(n) { i ->
            if (steady) ((v!![i] - v[0]) / (v[n - 1] - v[0])).toFloat() + 0f else if (n > 1) i / (n - 1f) else 0.5f
        }
    }

    /** [at] a fractional index (2.5 is halfway from the third to the fourth), the value between. */
    fun between(a: FloatArray, at: Double): Float {
        val i = floor(at).toInt().coerceIn(0, a.size - 1)
        val j = (i + 1).coerceAtMost(a.size - 1)
        return a[i] + (a[j] - a[i]) * (at - i).toFloat().coerceIn(0f, 1f)
    }

    /** Round numbers covering [lo] to [hi], about [count] of them, the first and last at or beyond the ends. */
    fun ticks(lo: Double, hi: Double, count: Int = 5): List<Double> {
        val span = if (hi > lo) hi - lo else maxOf(kotlin.math.abs(lo) * 0.1, 1.0)
        val (a, b) = if (hi > lo) lo to hi else lo - span / 2 to hi + span / 2
        val step = niceStep(span / (count - 1))
        val first = floor(a / step + 1e-9).toLong()
        val last = ceil(b / step - 1e-9).toLong()
        return (first..last).map { it * step }
    }

    fun tickText(v: Double, step: Double): String {
        val decimals = maxOf(0, -floor(log10(step) + 1e-9).toInt())
        return String.format(Locale.US, "%.${decimals}f", v).let { if (it.trimStart('-').all { c -> c == '0' || c == '.' }) it.trimStart('-') else it }
    }

    /** Breakpoints to label: the first, and each one at least [gap] from the last labelled and from the end. */
    fun labelled(pos: FloatArray, gap: Float): List<Int> {
        val out = ArrayList<Int>()
        val end = pos.size - 1
        for (i in pos.indices) {
            if (out.isEmpty() || i == end || (pos[i] - pos[out.last()] >= gap && pos[end] - pos[i] >= gap)) out += i
        }
        return out
    }

    /** Turns the surface by [yaw] and tips it by [pitch] (radians; 0 is level, π/2 straight down). */
    class View(yaw: Float, pitch: Float) {
        private val cy = cos(yaw); private val sy = sin(yaw)
        private val cp = cos(pitch); private val sp = sin(pitch)
        /** Across the screen, to the right. */
        fun x(x: Float, y: Float) = x * cy - y * sy
        /** Up the screen. */
        fun up(x: Float, y: Float, z: Float) = z * cp + (x * sy + y * cy) * sp
        /** Away from the eye. */
        fun depth(x: Float, y: Float, z: Float) = (x * sy + y * cy) * cp - z * sp
    }
}

/** The map as a graph: a line for a 2D table, a surface that can be turned for a 3D one. */
@Composable
internal fun MapGraph(vm: LoggerEngine, layout: Layout, version: Int, selected: Set<Int>, onTap: (Int) -> Unit, onClear: () -> Unit) {
    val rom = vm.rom
    val now by vm.readings.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val live = if (conn is ConnState.Connected && rom.traceable(layout.table)) rom.live(layout.t, now) else null
    // Which points the recorded trace has been to, or null with no trace. Read afresh at each tick,
    // the counts being changed in place.
    val tick by rom.traceTick.collectAsStateWithLifecycle()
    val visited = remember(layout.table, tick) {
        rom.hits(layout.table)?.takeIf { it.size == layout.cols * layout.rows && it.any { k -> k > 0 } }?.let { h -> BooleanArray(h.size) { h[it] > 0 } }
    }
    if (layout.table.kind == TableKind.THREE_D) Surface3D(layout, version, selected, visited, live, onTap, onClear)
    else Line2D(layout, version, selected, visited, live, onTap, onClear)
}

private fun axisTitle(a: RomAxis?) = a?.let { it.name + (it.scaling.units.takeIf { u -> u.isNotBlank() && u != it.name }?.let { u -> " ($u)" } ?: "") }.orEmpty()

/** "14.10 at 2400 RPM, 1.20 g/rev" for the one cell selected. */
private fun readout(layout: Layout, i: Int): String {
    fun part(a: RomAxis?, at: Int) = a?.let { (layout.t.axisText(it, at) + " " + shortUnits(it.scaling.units)).trim() }
    val where = listOfNotNull(part(layout.rowAxis, i / layout.cols), part(layout.colAxis, i % layout.cols)).joinToString(", ")
    return layout.t.text(layout.cx(i), layout.cy(i)) + if (where.isEmpty()) "" else " at $where"
}

/** "Engine Load (g/rev)" is g/rev. */
private fun shortUnits(u: String) = Regex("\\(([^()]*)\\)$").find(u)?.groupValues?.get(1) ?: u

private val MARK = Color.White
private val LIVE_MARK = Color(0xFF00E5FF)
/** Round what the recorded trace has been to, as on the table. */
private val VISITED = Color.White

private fun DrawScope.dot(at: Offset, r: Float, c: Color) {
    drawCircle(Color.Black, r + 1.5.dp.toPx(), at)
    drawCircle(c, r, at)
}

/** Text centred on [at], kept inside the drawing. */
private fun DrawScope.label(m: TextMeasurer, text: String, at: Offset, style: TextStyle) {
    if (text.isEmpty()) return
    val r = m.measure(text, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = size.width.toInt().coerceAtLeast(1)))
    val x = (at.x - r.size.width / 2).coerceIn(0f, maxOf(0f, size.width - r.size.width))
    val y = (at.y - r.size.height / 2).coerceIn(0f, maxOf(0f, size.height - r.size.height))
    drawText(r, topLeft = Offset(x, y))
}

@Composable
private fun Line2D(layout: Layout, version: Int, selected: Set<Int>, visited: BooleanArray?, live: RomController.Live?, onTap: (Int) -> Unit, onClear: () -> Unit) {
    val t = layout.t
    val n = layout.cols
    val values = remember(t, version) { DoubleArray(n) { t.value(layout.cx(it), layout.cy(it)) } }
    val pos = remember(t, version) { GraphMath.positions(layout.colAxis?.takeIf { it.address != null }?.let(t::axisValues), n) }
    val names = remember(t, version) { List(n) { i -> layout.colAxis?.let { t.axisText(it, i) } ?: "${i + 1}" } }
    val ticks = remember(t, version) {
        val ok = values.filter { it.isFinite() }
        if (ok.isEmpty()) GraphMath.ticks(0.0, 1.0) else GraphMath.ticks(ok.min(), ok.max())
    }
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val line = MaterialTheme.colorScheme.primary
    val small = TextStyle(color = ink.copy(alpha = 0.8f), fontSize = 11.sp)
    val strong = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val tap by rememberUpdatedState(onTap)
    val clear by rememberUpdatedState(onClear)
    val step = if (ticks.size > 1) ticks[1] - ticks[0] else 1.0
    val tickTexts = ticks.map { GraphMath.tickText(it, step) }
    val labelW = remember(tickTexts, small) { tickTexts.maxOf { measurer.measure(it, small).size.width } }

    // The plot's edges, the same for drawing and for finding the point tapped.
    fun left(d: androidx.compose.ui.unit.Density) = with(d) { labelW + 8.dp.toPx() }
    fun right(d: androidx.compose.ui.unit.Density, w: Float) = with(d) { w - 16.dp.toPx() }

    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "Graph of ${layout.table.name}" }
            .pointerInput(t, version, labelW) {
                detectTapGestures { p ->
                    val l = left(this); val r = right(this, size.width.toFloat())
                    val i = pos.indices.minByOrNull { kotlin.math.abs(l + pos[it] * (r - l) - p.x) } ?: return@detectTapGestures
                    if (kotlin.math.abs(l + pos[i] * (r - l) - p.x) < 48.dp.toPx()) tap(i) else clear()
                }
            },
    ) {
        val l = left(this); val r = right(this, size.width)
        val top = 44.dp.toPx(); val bottom = size.height - 42.dp.toPx()
        if (r - l < 20 || bottom - top < 20) return@Canvas
        val lo = ticks.first(); val hi = ticks.last()
        fun x(p: Float) = l + p * (r - l)
        fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()

        label(measurer, layout.table.scaling.units, Offset(size.width / 2, 8.dp.toPx()), small)
        selected.singleOrNull()?.let { label(measurer, readout(layout, it), Offset(size.width / 2, 25.dp.toPx()), strong) }
        ticks.forEachIndexed { i, v ->
            drawLine(ink.copy(alpha = 0.15f), Offset(l, y(v)), Offset(r, y(v)), 1.dp.toPx())
            val m = measurer.measure(tickTexts[i], small)
            drawText(m, topLeft = Offset(l - 6.dp.toPx() - m.size.width, y(v) - m.size.height / 2))
        }
        val widest = names.maxOf { measurer.measure(it, small).size.width } + 10.dp.toPx()
        GraphMath.labelled(pos, widest / (r - l)).forEach { i ->
            drawLine(ink.copy(alpha = 0.08f), Offset(x(pos[i]), top), Offset(x(pos[i]), bottom), 1.dp.toPx())
            label(measurer, names[i], Offset(x(pos[i]), bottom + 11.dp.toPx()), small)
        }
        drawLine(ink.copy(alpha = 0.5f), Offset(l, bottom), Offset(r, bottom), 1.dp.toPx())
        label(measurer, axisTitle(layout.colAxis), Offset((l + r) / 2, size.height - 9.dp.toPx()), small)

        val path = Path()
        var pen = false
        for (i in 0 until n) {
            if (!values[i].isFinite()) { pen = false; continue }
            if (pen) path.lineTo(x(pos[i]), y(values[i])) else path.moveTo(x(pos[i]), y(values[i]))
            pen = true
        }
        // With a trace, what it hasn't been to is faint; the line is bright halfway to the next point.
        val faint = line.copy(alpha = 0.35f)
        drawPath(path, if (visited == null) line else faint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (visited != null) for (i in 0 until n) if (visited[i] && values[i].isFinite()) {
            val here = Offset(x(pos[i]), y(values[i]))
            for (j in listOf(i - 1, i + 1)) if (j in 0 until n && values[j].isFinite()) {
                drawLine(line, here, (here + Offset(x(pos[j]), y(values[j]))) / 2f, 3.5.dp.toPx(), StrokeCap.Round)
            }
        }
        for (i in 0 until n) if (values[i].isFinite()) {
            val at = Offset(x(pos[i]), y(values[i]))
            if (i in selected) dot(at, 6.dp.toPx(), MARK)
            else if (visited == null) drawCircle(line, 4.dp.toPx(), at)
            else if (visited[i]) { dot(at, 6.dp.toPx(), VISITED); drawCircle(line, 4.dp.toPx(), at) }
            else drawCircle(faint, 4.dp.toPx(), at)
        }
        live?.col?.let { c ->
            val px = x(GraphMath.between(pos, c))
            val v = GraphMath.between(FloatArray(n) { values[it].toFloat() }, c)
            drawLine(Color.Black.copy(alpha = 0.6f), Offset(px, top), Offset(px, bottom), 4.dp.toPx())
            drawLine(LIVE_MARK, Offset(px, top), Offset(px, bottom), 2.dp.toPx())
            if (v.isFinite()) dot(Offset(px, y(v.toDouble())), 6.dp.toPx(), LIVE_MARK)
        }
    }
}

private const val BOX = 0.55f // half the surface's height, its sides being 2 long
private const val START_YAW = -0.65f
private const val START_PITCH = 0.55f

@Composable
private fun Surface3D(layout: Layout, version: Int, selected: Set<Int>, visited: BooleanArray?, live: RomController.Live?, onTap: (Int) -> Unit, onClear: () -> Unit) {
    val t = layout.t
    val cols = layout.cols; val rows = layout.rows
    val px = remember(t, version) { GraphMath.positions(layout.colAxis?.takeIf { it.address != null }?.let(t::axisValues), cols).map { it * 2 - 1 }.toFloatArray() }
    val py = remember(t, version) { GraphMath.positions(layout.rowAxis?.takeIf { it.address != null }?.let(t::axisValues), rows).map { it * 2 - 1 }.toFloatArray() }
    val range = remember(t, version) { t.range() }
    // Heights 0 to 1 (a flat map sits in the middle).
    val h = remember(t, version) {
        val (lo, hi) = range
        FloatArray(cols * rows) { i ->
            val v = t.value(layout.cx(i), layout.cy(i))
            if (hi > lo && v.isFinite()) ((v - lo) / (hi - lo)).toFloat() else 0.5f
        }
    }
    val colNames = remember(t, version) { List(cols) { i -> layout.colAxis?.let { t.axisText(it, i) } ?: "${i + 1}" } }
    val rowNames = remember(t, version) { List(rows) { i -> layout.rowAxis?.let { t.axisText(it, i) } ?: "${i + 1}" } }

    var yaw by rememberSaveable { mutableFloatStateOf(START_YAW) }
    var pitch by rememberSaveable { mutableFloatStateOf(START_PITCH) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val small = TextStyle(color = ink.copy(alpha = 0.85f), fontSize = 11.sp)
    val strong = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val tap by rememberUpdatedState(onTap)
    val clear by rememberUpdatedState(onClear)

    fun scale(w: Float, hgt: Float) = minOf(w / 3.5f, hgt / 3.1f) * zoom
    fun z(height: Float) = (height * 2 - 1) * BOX

    Canvas(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "3D graph of ${layout.table.name}" }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, by, _ ->
                    // A drag across the width is half a turn.
                    yaw += pan.x / size.width * Math.PI.toFloat()
                    pitch = (pitch + pan.y / size.width * Math.PI.toFloat()).coerceIn(0.1f, 1.5f)
                    zoom = (zoom * by).coerceIn(0.6f, 4f)
                }
            }
            .pointerInput(t, version) {
                detectTapGestures(
                    onDoubleTap = { yaw = START_YAW; pitch = START_PITCH; zoom = 1f },
                    onTap = { p ->
                        val v = GraphMath.View(yaw, pitch)
                        val s = scale(size.width.toFloat(), size.height.toFloat())
                        fun away(i: Int): Float {
                            val x = px[i % cols]; val y = py[i / cols]
                            return hypot(size.width / 2f + v.x(x, y) * s - p.x, size.height / 2f - v.up(x, y, z(h[i])) * s - p.y)
                        }
                        val d = FloatArray(h.size) { away(it) }
                        val best = d.min()
                        // Of points about as close to the finger, the one in front.
                        if (best > 40.dp.toPx()) clear()
                        else tap(d.indices.filter { d[it] <= best + 5.dp.toPx() }.minBy { v.depth(px[it % cols], py[it / cols], z(h[it])) })
                    },
                )
            },
    ) {
        val v = GraphMath.View(yaw, pitch)
        val s = scale(size.width, size.height)
        val mid = Offset(size.width / 2, size.height / 2)
        fun at(x: Float, y: Float, z: Float) = Offset(mid.x + v.x(x, y) * s, mid.y - v.up(x, y, z) * s)
        val faint = ink.copy(alpha = 0.18f)
        val edge = ink.copy(alpha = 0.6f)

        // The floor, with a line at each labelled breakpoint.
        val xLabels = GraphMath.labelled(px, 0.42f); val yLabels = GraphMath.labelled(py, 0.42f)
        xLabels.forEach { drawLine(faint, at(px[it], -1f, -BOX), at(px[it], 1f, -BOX), 1.dp.toPx()) }
        yLabels.forEach { drawLine(faint, at(-1f, py[it], -BOX), at(1f, py[it], -BOX), 1.dp.toPx()) }
        // The values' scale stands at the corner furthest left, clear of the surface.
        val (zx, zy) = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).minBy { (x, y) -> v.x(x, y) }
        drawLine(edge, at(zx, zy, -BOX), at(zx, zy, BOX), 1.dp.toPx())

        // Far cells first, so near ones cover them.
        val quads = (0 until (rows - 1) * (cols - 1)).sortedByDescending { q ->
            val c = q % (cols - 1); val r = q / (cols - 1)
            val z = (h[r * cols + c] + h[r * cols + c + 1] + h[(r + 1) * cols + c] + h[(r + 1) * cols + c + 1]) / 4
            v.depth((px[c] + px[c + 1]) / 2, (py[r] + py[r + 1]) / 2, z(z))
        }
        val path = Path()
        val quarter = Path()
        val wire = Stroke(0.75.dp.toPx(), join = StrokeJoin.Round)
        for (q in quads) {
            val c = q % (cols - 1); val r = q / (cols - 1)
            val a = r * cols + c
            val p0 = at(px[c], py[r], z(h[a])); val p1 = at(px[c + 1], py[r], z(h[a + 1]))
            val p2 = at(px[c + 1], py[r + 1], z(h[a + cols + 1])); val p3 = at(px[c], py[r + 1], z(h[a + cols]))
            path.reset()
            path.moveTo(p0.x, p0.y); path.lineTo(p1.x, p1.y); path.lineTo(p2.x, p2.y); path.lineTo(p3.x, p3.y); path.close()
            val colour = heat((h[a] + h[a + 1] + h[a + cols] + h[a + cols + 1]) / 4)
            // The table's cells are this surface's corners, so a visited one lights the quarter of
            // each patch that meets it.
            val corners = intArrayOf(a, a + 1, a + cols + 1, a + cols)
            val been = if (visited == null) 4 else corners.count { visited[it] }
            drawPath(path, if (been == 4) colour else lerp(colour, Color.Black, 0.6f))
            if (visited != null && been in 1..3) {
                val p = arrayOf(p0, p1, p2, p3)
                val edges = Array(4) { (p[it] + p[(it + 1) % 4]) / 2f }
                val centre = (edges[0] + edges[2]) / 2f
                for (i in 0..3) if (visited[corners[i]]) {
                    val before = edges[(i + 3) % 4]
                    quarter.reset()
                    quarter.moveTo(p[i].x, p[i].y); quarter.lineTo(edges[i].x, edges[i].y)
                    quarter.lineTo(centre.x, centre.y); quarter.lineTo(before.x, before.y); quarter.close()
                    drawPath(quarter, colour)
                }
                drawPath(path, Color.Black.copy(alpha = 0.45f), style = wire)
                for (i in 0..3) if (visited[corners[i]] != visited[corners[(i + 1) % 4]]) {
                    drawLine(VISITED, edges[i], centre, 1.5.dp.toPx(), StrokeCap.Round)
                }
            } else drawPath(path, Color.Black.copy(alpha = 0.45f), style = wire)
        }

        // Labels along the two floor edges nearest the eye, pushed outwards.
        val near = if (v.depth(0f, -1f, 0f) < v.depth(0f, 1f, 0f)) -1f else 1f
        val nearX = if (v.depth(-1f, 0f, 0f) < v.depth(1f, 0f, 0f)) -1f else 1f
        // A label goes straight out from its own edge, and is left out if it would cover another.
        val taken = ArrayList<Rect>()
        fun tick(text: String, p: Offset, inside: Offset) {
            val d = p - inside
            val m = measurer.measure(text, small)
            val c = p + d / maxOf(d.getDistance(), 1f) * 16.dp.toPx()
            val box = Rect(c - Offset(m.size.width / 2f, m.size.height / 2f), Size(m.size.width.toFloat(), m.size.height.toFloat()))
            if (taken.any { it.overlaps(box) }) return
            taken += box
            drawText(m, topLeft = box.topLeft)
        }
        val (lo, hi) = range
        if (lo.isFinite() && hi.isFinite()) {
            val marks = if (hi > lo) listOf(0f to lo, 0.5f to (lo + hi) / 2, 1f to hi) else listOf(0.5f to lo)
            marks.forEach { (f, value) ->
                val p = at(zx, zy, z(f))
                val m = measurer.measure(layout.table.scaling.format(value), small)
                drawLine(edge, p, p - Offset(4.dp.toPx(), 0f), 1.dp.toPx())
                // The lowest sits a little high, clear of the floor's labels.
                val up = if (f == 0f) m.size.height * 0.9f else m.size.height / 2f
                val tl = Offset((p.x - 7.dp.toPx() - m.size.width).coerceAtLeast(0f), p.y - up)
                drawText(m, topLeft = tl)
                taken += Rect(tl, Size(m.size.width.toFloat(), m.size.height.toFloat()))
            }
        }
        drawLine(edge, at(-1f, near, -BOX), at(1f, near, -BOX), 1.dp.toPx())
        drawLine(edge, at(nearX, -1f, -BOX), at(nearX, 1f, -BOX), 1.dp.toPx())
        xLabels.forEach { i -> tick(colNames[i], at(px[i], near, -BOX), at(px[i], 0f, -BOX)) }
        yLabels.forEach { i -> tick(rowNames[i], at(nearX, py[i], -BOX), at(0f, py[i], -BOX)) }
        // Both names at the foot, each on its edge's side, rather than tilted along the edges.
        val xOnLeft = at(0f, near, -BOX).x < at(nearX, 0f, -BOX).x
        val names = if (xOnLeft) axisTitle(layout.colAxis) to axisTitle(layout.rowAxis) else axisTitle(layout.rowAxis) to axisTitle(layout.colAxis)
        label(measurer, names.first, Offset(0f, size.height - 25.dp.toPx()), small)
        label(measurer, names.second, Offset(size.width, size.height - 9.dp.toPx()), small)

        label(measurer, layout.table.scaling.units, Offset(size.width / 2, 8.dp.toPx()), small)
        selected.singleOrNull()?.let { label(measurer, readout(layout, it), Offset(size.width / 2, 25.dp.toPx()), strong) }

        selected.forEach { i -> dot(at(px[i % cols], py[i / cols], z(h[i])), if (selected.size == 1) 6.dp.toPx() else 4.dp.toPx(), MARK) }

        // Where the engine is, on the surface between the breakpoints.
        if (live != null && (live.col != null || live.row != null) && !(layout.colAxis?.logParam != null && live.col == null) && !(layout.rowAxis?.logParam != null && live.row == null)) {
            val c = (live.col ?: 0.0).coerceIn(0.0, cols - 1.0); val r = (live.row ?: 0.0).coerceIn(0.0, rows - 1.0)
            val r0 = floor(r).toInt(); val r1 = (r0 + 1).coerceAtMost(rows - 1)
            fun row(k: Int) = GraphMath.between(FloatArray(cols) { h[k * cols + it] }, c)
            val height = row(r0) + (row(r1) - row(r0)) * (r - r0).toFloat()
            val x = GraphMath.between(px, c); val y = GraphMath.between(py, r)
            // A stalk from the floor shows where it is even when the point is behind a ridge.
            drawLine(Color.Black.copy(alpha = 0.6f), at(x, y, -BOX), at(x, y, z(height)), 4.dp.toPx())
            drawLine(LIVE_MARK, at(x, y, -BOX), at(x, y, z(height)), 2.dp.toPx())
            dot(at(x, y, z(height)), 7.dp.toPx(), LIVE_MARK)
        }
    }
}
