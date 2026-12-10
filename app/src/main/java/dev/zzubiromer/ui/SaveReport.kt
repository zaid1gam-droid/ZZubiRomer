package dev.zzubiromer.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dev.zzubiromer.logger.LearningResult
import dev.zzubiromer.logger.Reports
import java.io.OutputStream

object SaveReport {
    /** Writes a file to Download/[folder]; a failed one is removed again. Returns its address. */
    fun save(context: Context, name: String, mime: String, folder: String = "ZZubiRomer", write: (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create $name")
        try {
            (resolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open $name")).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    /** The learning view as a picture, laid out like the one desktop RomRaider saves. */
    fun learningImage(r: LearningResult, readAt: String): Bitmap {
        val info = listOf(r.vehicleInfo.map { it.first }, r.vehicleInfo.map { it.second })
        val af = if (r.afRows.isEmpty()) null else listOf(listOf("Bank") + r.afHeaders) + r.afRows
        val fl = if (r.flkc.isEmpty()) null else listOf(listOf("RPM") + r.flkcLoad) +
            r.flkc.mapIndexed { i, row -> listOf(r.flkcRpm.getOrElse(i) { "" }) + row.map(Reports::flkcText) }
        val tables = listOfNotNull(
            Triple("Vehicle Information", info, false),
            af?.let { Triple("A/F Learning (Stored): airflow ranges (g/s)", it, true) },
            fl?.let { Triple("Fine Learning Knock Correction (° of correction): engine load (g/rev) across, RPM down", it, true) },
        )
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; color = Color.BLACK }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val line = Paint().apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 2f }
        val fill = Paint()
        val pad = 24f
        val rowH = 48f

        fun widths(rows: List<List<String>>) = List(rows.maxOf { it.size }) { c ->
            rows.maxOf { bold.measureText(it.getOrElse(c) { "" }) } + 36f
        }
        val width = maxOf(
            tables.maxOf { maxOf(widths(it.second).sum(), bold.measureText(it.first)) },
            text.measureText("Read $readAt"),
        ) + pad * 2
        val height = pad * 2 + 40f + tables.sumOf { (54f + it.second.size * rowH + 28f).toDouble() }.toFloat()
        val bmp = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(240, 240, 240))
        var y = pad
        for ((title, rows, signed) in tables) {
            c.drawText(title, pad, y + 32f, bold)
            y += 54f
            val w = widths(rows)
            rows.forEachIndexed { ri, row ->
                var x = pad
                w.forEachIndexed { ci, cw ->
                    val s = row.getOrElse(ci) { "" }
                    val head = ri == 0 || (signed && ci == 0)
                    fill.color = if (head) Color.rgb(225, 232, 240) else Color.WHITE
                    c.drawRect(x, y, x + cw, y + rowH, fill)
                    c.drawRect(x, y, x + cw, y + rowH, line)
                    val p = Paint(if (head) bold else text)
                    // RomRaider's colours: negative red; positive blue (A/F learning only).
                    if (!head && signed) {
                        val v = s.substringBefore(' ').toDoubleOrNull() ?: 0.0
                        if (v < 0) p.color = Color.rgb(200, 0, 0) else if (v > 0 && s.contains('%')) p.color = Color.rgb(0, 0, 220)
                    }
                    c.drawText(s, x + (cw - p.measureText(s)) / 2, y + 33f, p)
                    x += cw
                }
                y += rowH
            }
            y += 28f
        }
        c.drawText("Read $readAt", pad, y + 28f, text)
        return bmp
    }
}
