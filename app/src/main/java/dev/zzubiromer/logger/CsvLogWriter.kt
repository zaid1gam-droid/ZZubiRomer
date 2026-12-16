package dev.zzubiromer.logger

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedWriter
import java.io.Closeable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes a RomRaider-style CSV log ("Time (msec)", then one column per parameter)
 * to Download/ZZubiRomer, so it can be opened with RomRaider, MegaLogViewer, Excel...
 */
class CsvLogWriter(context: Context, private val columns: List<Pair<String, String>>) : Closeable {
    private val resolver = context.contentResolver
    val uri: Uri
    val fileName: String = "zzubiromerLog_" +
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
    private val out: BufferedWriter
    private var flushedMs = 0L
    private val startNanos = System.nanoTime()
    var rows = 0
        private set

    init {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ZZubiRomer")
            // Not IS_PENDING: the file must survive if Android ends the app before it is closed.
        }
        uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create $fileName")
        out = (resolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open $fileName"))
            .bufferedWriter()
        out.write((listOf("Time (msec)") + columns.map { (name, units) ->
            if (units.isBlank()) name else "$name ($units)"
        }).joinToString(",") { csv(it) })
        out.newLine()
    }

    /** [values] keyed by parameter id; columns are matched by id. */
    fun write(ids: List<String>, values: Map<String, Reading>) {
        val ms = (System.nanoTime() - startNanos) / 1_000_000
        val cells = ids.map { id ->
            val r = values[id] ?: return@map ""
            // No value yet (an external sensor not sending): an empty cell, not the screen's dash,
            // which spreadsheets that don't expect UTF-8 show as "â€”".
            if (r.text == "—" || r.text.isBlank()) return@map ""
            if (r.conversion == null && (r.text == "On" || r.text == "Off")) {
                if (r.value != 0.0) "1" else "0"
            } else r.text
        }
        out.write((listOf(ms.toString()) + cells).joinToString(",") { csv(it) })
        out.newLine()
        rows++
        if (ms - flushedMs >= 1000) flush(ms)
    }

    private fun flush(ms: Long) {
        flushedMs = ms
        out.flush()
    }

    override fun close() {
        runCatching { out.close() }
    }

    private fun csv(s: String) =
        if (s.contains(',') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
