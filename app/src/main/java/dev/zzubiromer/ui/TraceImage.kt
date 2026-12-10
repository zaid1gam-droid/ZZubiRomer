package dev.zzubiromer.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import dev.zzubiromer.core.rom.RomAxis
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.TableValues
import java.util.Locale

/**
 * A map with its recorded trace, as a picture: the cells in EcuFlash's colours, cells never visited
 * dimmed, visited ones outlined (more thickly where the engine spent longer) with the share of the
 * time spent there in the corner.
 */
object TraceImage {
    fun draw(t: TableValues, hits: IntArray, romName: String, savedAt: String): Bitmap {
        val table = t.table
        val three = table.kind == TableKind.THREE_D
        val colAxis: RomAxis? = if (three) table.x else table.y
        val rowAxis: RomAxis? = if (three) table.y else null
        val cols = if (three) table.sizeX else table.sizeY
        val rows = if (three) table.sizeY else 1
        fun cx(c: Int) = if (three) c else 0
        fun cy(r: Int, c: Int) = if (three) r else c

        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        val cellText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; typeface = mono }
        val headText = Paint(cellText).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 19f; typeface = Typeface.DEFAULT_BOLD }
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; color = Color.rgb(60, 60, 60) }
        val fill = Paint()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        val texts = Array(rows) { r -> Array(cols) { c -> t.text(cx(c), cy(r, c)) } }
        val colLabels = List(cols) { c -> colAxis?.let { t.axisText(it, c) } ?: "Value" }
        val rowLabels = rowAxis?.let { a -> List(rows) { t.axisText(a, it) } }
        val cellW = maxOf(90f, (texts.flatten() + colLabels).maxOf { headText.measureText(it) } + 30f)
        val headW = rowLabels?.let { r -> maxOf(90f, r.maxOf { headText.measureText(it) } + 30f) } ?: 0f
        val cellH = 74f
        val pad = 28f

        val total = hits.sum().coerceAtLeast(1)
        val visited = hits.count { it > 0 }
        val most = (hits.maxOrNull() ?: 0).coerceAtLeast(1)
        fun units(a: RomAxis?) = a?.scaling?.units?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val lines = listOf(
            listOfNotNull(
                table.scaling.units.takeIf { it.isNotBlank() },
                colAxis?.let { "across: ${it.name}${units(it)}" },
                rowAxis?.let { "down: ${it.name}${units(it)}" },
            ).joinToString(" · "),
            "$romName · trace saved $savedAt · ${hits.sum()} samples in $visited of ${hits.size} cells",
            "Dimmed: never visited. Outline and % show how long the engine spent in a cell.",
        )

        val gridW = headW + cols * cellW
        val width = maxOf(gridW, title.measureText(table.name), lines.maxOf { body.measureText(it) }) + pad * 2
        val top = pad + 44f + lines.size * 34f + 16f
        val height = top + (rows + 1) * cellH + pad
        val bmp = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.rgb(240, 240, 240))
        cv.drawText(table.name, pad, pad + 36f, title)
        lines.forEachIndexed { i, s -> cv.drawText(s, pad, pad + 44f + 28f + i * 34f, body) }

        val (lo, hi) = t.range()
        val headBg = Color.rgb(225, 232, 240)
        fun centred(s: String, x: Float, y: Float, w: Float, p: Paint, at: Float = 0.5f) =
            cv.drawText(s, x + (w - p.measureText(s)) / 2, y + cellH * at + p.textSize * 0.35f, p)

        // Headers.
        val gx = pad
        var y = top
        if (rowLabels != null) { fill.color = headBg; cv.drawRect(gx, y, gx + headW, y + cellH, fill) }
        colLabels.forEachIndexed { c, s ->
            val x = gx + headW + c * cellW
            fill.color = headBg; cv.drawRect(x, y, x + cellW, y + cellH, fill)
            headText.color = Color.BLACK; centred(s, x, y, cellW, headText)
        }
        y += cellH
        for (r in 0 until rows) {
            rowLabels?.let {
                fill.color = headBg; cv.drawRect(gx, y, gx + headW, y + cellH, fill)
                centred(it[r], gx, y, headW, headText)
            }
            for (c in 0 until cols) {
                val x = gx + headW + c * cellW
                val v = t.value(cx(c), cy(r, c))
                var bg = heat(if (hi > lo) ((v - lo) / (hi - lo)).toFloat() else 0.5f)
                val k = hits.getOrElse(r * cols + c) { 0 }
                if (k == 0) bg = mix(bg, Color.rgb(40, 40, 40), 0.6f)
                fill.color = bg
                cv.drawRect(x, y, x + cellW, y + cellH, fill)
                stroke.color = Color.argb(70, 0, 0, 0); stroke.strokeWidth = 1f
                cv.drawRect(x, y, x + cellW, y + cellH, stroke)
                val dark = luminance(bg) > 0.45f
                cellText.color = if (dark) Color.BLACK else Color.WHITE
                if (k == 0) cellText.color = Color.argb(150, 255, 255, 255)
                // Visited cells keep the bottom for the time spent there.
                centred(texts[r][c], x, y, cellW, cellText, if (k > 0) 0.4f else 0.5f)
                if (k > 0) {
                    val w = 2f + 6f * k / most
                    stroke.color = Color.BLACK; stroke.strokeWidth = w + 2f
                    cv.drawRect(x + w / 2, y + w / 2, x + cellW - w / 2, y + cellH - w / 2, stroke)
                    stroke.color = Color.WHITE; stroke.strokeWidth = w
                    cv.drawRect(x + w / 2, y + w / 2, x + cellW - w / 2, y + cellH - w / 2, stroke)
                    val pct = 100.0 * k / total
                    val s = if (pct >= 10) String.format(Locale.US, "%.0f%%", pct) else String.format(Locale.US, "%.1f%%", pct)
                    small.color = cellText.color
                    cv.drawText(s, x + (cellW - small.measureText(s)) / 2, y + cellH - w - 5f, small)
                }
            }
            y += cellH
        }
        return bmp
    }

    /** EcuFlash's colours, as in the map view. */
    private fun heat(t: Float): Int {
        val low = Color.rgb(0x3A, 0x56, 0xE8); val mid = Color.rgb(0xD9, 0x48, 0x3B); val high = Color.rgb(0xF6, 0xD7, 0x43)
        val f = t.coerceIn(0f, 1f)
        return if (f < 0.5f) mix(low, mid, f * 2) else mix(mid, high, (f - 0.5f) * 2)
    }

    private fun mix(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
    )

    private fun luminance(c: Int): Float {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return (0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))).toFloat()
    }
}
