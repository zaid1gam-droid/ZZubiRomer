package dev.zzubiromer.ui

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import dev.zzubiromer.logger.Profile

/** Android's file picker, opened in Download/ZZubiRomer (or a folder in it). */
private fun folder(sub: String): Uri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents", "primary:Download/ZZubiRomer$sub",
)

class PickProfile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder("/profiles"))
}

class PickLogs : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder(""))
}

/** The picker for one log, opened in Download/ZZubiRomer, where recordings are saved. */
class PickLog : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder(""))
}

/** Several dyno sheets' readings to compare, from Download/ZZubiRomer/performance. */
class PickDynoRuns : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder("/performance"))
}

/** The picker, opened in Download/ZZubiRomer/performance, where the sheets and readings are saved. */
class PickPerformance : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder("/performance"))
}

/** Opens [uri] in an app that shows that kind of file: a picture in the gallery, a CSV in a spreadsheet. */
fun viewFile(context: Context, uri: Uri) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(view)
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app on this phone opens this kind of file.", android.widget.Toast.LENGTH_LONG).show()
    }
}

/** Opens Android's share sheet for [uris]. */
fun shareFiles(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.type = uris.map { context.contentResolver.getType(it) }.distinct().singleOrNull() ?: "*/*"
    // The app chosen may read these files, and only these.
    send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share logs"))
}

/** The recordings this app made, newest first: file name and address. */
fun recordings(context: Context): List<Pair<String, Uri>> {
    val found = mutableListOf<Pair<String, Uri>>()
    context.contentResolver.query(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
        "${MediaStore.Downloads.RELATIVE_PATH} = ?", arrayOf(Environment.DIRECTORY_DOWNLOADS + "/ZZubiRomer/"), null,
    )?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(1) ?: continue
            if (!name.startsWith("zzubiromerLog_") || !name.endsWith(".csv")) continue
            found += name to Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0).toString())
        }
    }
    return found.sortedByDescending { it.first } // the date is in the name
}

/**
 * Profile files in Download/ZZubiRomer/profiles. Android shows an app only the files it made
 * itself, so ones from another phone (or from before a reinstall) are opened with the picker.
 */
object ProfileStore {
    private val path = Environment.DIRECTORY_DOWNLOADS + "/ZZubiRomer/profiles/"

    fun list(context: Context): List<Pair<String, Uri>> {
        val found = mutableListOf<Pair<String, Uri>>()
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH} = ?", arrayOf(path), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (!name.endsWith(Profile.EXTENSION)) continue
                found += name.removeSuffix(Profile.EXTENSION) to
                    Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0).toString())
            }
        }
        return found.sortedBy { it.first.lowercase() }
    }

    /** Writes the profile, replacing one of that name; returns the name it really got. */
    fun save(context: Context, name: String, profile: Profile): String {
        val resolver = context.contentResolver
        val old = list(context).firstOrNull { it.first.equals(name, ignoreCase = true) }
        val uri = old?.second ?: resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name + Profile.EXTENSION)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, path.trimEnd('/'))
            },
        ) ?: throw IllegalStateException("Could not create $name")
        try {
            (resolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Could not open $name"))
                .use { it.write(profile.encode().toByteArray()) }
        } catch (e: Exception) {
            if (old == null) runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return list(context).firstOrNull { it.second == uri }?.first ?: name
    }

    fun read(context: Context, uri: Uri): Profile {
        val bytes = (context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open the file"))
            .use { it.readNBytesCompat(1_000_000) }
        return Profile.decode(String(bytes)) ?: throw IllegalStateException("This isn't a ZZubiRomer profile.")
    }

    /** Enough for any profile; a picked file could be anything. */
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
