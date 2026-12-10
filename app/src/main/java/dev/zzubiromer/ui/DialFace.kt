package dev.zzubiromer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import dev.zzubiromer.logger.DialTicks
import kotlin.math.cos
import kotlin.math.sin

private const val START = 135f
private const val SWEEP = 270f

// Fractions of the dial's radius.
private const val FACE = 0.925f
private const val ARC = 0.825f
private const val ARC_WIDTH = 0.075f
private const val TICK = 0.765f
private const val LABEL = 0.565f

private fun at(center: Offset, r: Float, frac: Float): Offset {
    val a = Math.toRadians((START + SWEEP * frac).toDouble())
    return Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
}

private fun DrawScope.ring(color: Color, r: Float, width: Float, from: Float, to: Float, cap: StrokeCap = StrokeCap.Butt) {
    if (to <= from) return
    drawArc(
        color, START + SWEEP * from, SWEEP * (to - from), false,
        Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(width, cap = cap),
    )
}

/**
 * An instrument-style dial: metal rim, shaded face, numbered scale, glowing arc and a tapered
 * needle. The face is drawn once and kept; only the arc and needle are redrawn for each value.
 */
@Composable
internal fun DialFace(
    /** Position of the value along the scale (0..1), or null if there is none. */
    frac: Float?,
    range: Pair<Double, Double>,
    /** Part of the scale marked red (0..1), or null. */
    zone: Pair<Float, Float>?,
    over: Boolean,
    alpha: Float,
    c: GaugeColors,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
    val light = c.text.luminance() < 0.5f
    val ticks = remember(range) { DialTicks.of(range.first, range.second) }
    val measurer = rememberTextMeasurer(cacheSize = 32)

    val rim = when {
        night -> listOf(Color(0xFF2A1C0E), Color(0xFF0C0804), Color(0xFF1C1209), Color(0xFF0C0804), Color(0xFF2A1C0E))
        light -> listOf(Color(0xFFFDFEFF), Color(0xFF9DA9B8), Color(0xFFE6ECF3), Color(0xFF8794A6), Color(0xFFFDFEFF))
        else -> listOf(Color(0xFF8E939B), Color(0xFF2B2D31), Color(0xFF6A6E75), Color(0xFF1E1F22), Color(0xFF8E939B))
    }
    val faceIn = when { night -> Color(0xFF0B0805); light -> Color(0xFFFFFFFF); else -> Color(0xFF2B2E34) }
    val faceOut = when { night -> Color(0xFF000000); light -> Color(0xFFDCE4EE); else -> Color(0xFF0A0B0D) }
    val needle = when { over -> c.warn; night -> c.text; light -> Color(0xFF1B2433); else -> Color(0xFFF5F6F8) }

    Box(modifier) {
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val r = size.minDimension / 2
                val mid = Offset(size.width / 2, size.height / 2)
                val labelStyle = TextStyle(fontSize = (r * 0.135f).toSp(), fontWeight = FontWeight.Medium, color = c.text.copy(alpha = 0.85f))
                val labels = ticks.major.map { it.first to measurer.measure(it.second, labelStyle) }
                val rimBrush = Brush.linearGradient(rim, Offset(mid.x - r * 0.7f, mid.y - r), Offset(mid.x + r * 0.7f, mid.y + r))
                val faceBrush = Brush.radialGradient(0f to faceIn, 0.75f to lerp(faceIn, faceOut, 0.55f), 1f to faceOut, center = Offset(mid.x, mid.y - r * 0.15f), radius = r)
                val glass = Path().apply { addOval(Rect(mid, r * FACE)) }
                val shine = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (night) 0.03f else if (light) 0.55f else 0.11f), Color.Transparent),
                    startY = mid.y - r * FACE, endY = mid.y + r * 0.05f,
                )
                onDrawBehind {
                    // Shadow under the rim, the rim itself, and a dark line where the face meets it.
                    drawCircle(Color.Black.copy(alpha = if (light) 0.10f else 0.35f), r * 0.985f, Offset(mid.x, mid.y + r * 0.02f))
                    drawCircle(rimBrush, r * 0.98f, mid)
                    drawCircle(Color.Black.copy(alpha = if (light) 0.25f else 0.7f), r * (FACE + 0.012f), mid)
                    drawCircle(faceBrush, r * FACE, mid)

                    ring(c.track, r * ARC, r * ARC_WIDTH, 0f, 1f)
                    zone?.let { ring(c.warn.copy(alpha = if (light) 0.45f else 0.55f), r * (ARC + 0.028f), r * 0.03f, it.first, it.second) }

                    fun tick(f: Float, length: Float, width: Float, color: Color) {
                        val red = zone != null && f >= zone.first - 0.001f && f <= zone.second + 0.001f
                        drawLine(if (red) c.warn else color, at(mid, r * TICK, f), at(mid, r * (TICK - length), f), r * width, StrokeCap.Round)
                    }
                    ticks.minor.forEach { tick(it, 0.045f, 0.010f, c.subText.copy(alpha = 0.7f)) }
                    ticks.major.forEach { tick(it.first, 0.085f, 0.022f, c.text) }
                    labels.forEach { (f, text) ->
                        val p = at(mid, r * LABEL, f)
                        drawText(text, topLeft = Offset(p.x - text.size.width / 2f, p.y - text.size.height / 2f))
                    }
                    clipPath(glass) {
                        drawOval(shine, Offset(mid.x - r * 1.1f, mid.y - r * 1.35f), Size(r * 2.2f, r * 1.45f))
                    }
                }
            },
        )
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val f = frac ?: return@Canvas
            val arc = if (over) c.warn.copy(alpha = alpha) else c.accent
            // The arc, with a soft glow around it and a lighter core.
            if (f > 0f) {
                ring(arc.copy(alpha = arc.alpha * 0.22f), r * ARC, r * ARC_WIDTH * 1.9f, 0f, f)
                ring(arc, r * ARC, r * ARC_WIDTH, 0f, f)
                ring(Color.White.copy(alpha = (if (night) 0.08f else 0.28f) * arc.alpha), r * (ARC + 0.016f), r * 0.016f, 0f, f)
            }
            fun shape(dx: Float, dy: Float) = Path().apply {
                moveTo(center.x + r * 0.755f + dx, center.y + dy)
                lineTo(center.x + dx, center.y - r * 0.038f + dy)
                lineTo(center.x - r * 0.17f + dx, center.y - r * 0.024f + dy)
                lineTo(center.x - r * 0.17f + dx, center.y + r * 0.024f + dy)
                lineTo(center.x + dx, center.y + r * 0.038f + dy)
                close()
            }
            val angle = START + SWEEP * f
            rotate(angle, Offset(center.x, center.y + r * 0.025f)) { drawPath(shape(0f, r * 0.025f), Color.Black.copy(alpha = if (light) 0.18f else 0.45f)) }
            rotate(angle) {
                drawPath(shape(0f, 0f), Brush.verticalGradient(listOf(needle, lerp(needle, Color.Black, 0.28f)), center.y - r * 0.04f, center.y + r * 0.04f))
                if (!over) drawRoundRect(c.accent, Offset(center.x + r * 0.60f, center.y - r * 0.009f), Size(r * 0.13f, r * 0.018f), CornerRadius(r * 0.009f))
            }
            // Hub.
            drawCircle(Color.Black.copy(alpha = if (light) 0.18f else 0.5f), r * 0.105f, Offset(center.x, center.y + r * 0.015f))
            drawCircle(Brush.linearGradient(rim, Offset(center.x - r * 0.1f, center.y - r * 0.1f), Offset(center.x + r * 0.1f, center.y + r * 0.1f)), r * 0.10f)
            drawCircle(Brush.radialGradient(listOf(lerp(c.accent, Color.White, if (night) 0.1f else 0.35f), c.accent), Offset(center.x - r * 0.02f, center.y - r * 0.02f), r * 0.075f), r * 0.07f)
        }
    }
}
