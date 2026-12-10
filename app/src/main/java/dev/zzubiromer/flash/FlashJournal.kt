package dev.zzubiromer.flash

import dev.zzubiromer.core.Hex
import java.io.File
import java.io.FileOutputStream

/**
 * What survives the app being killed in the middle of a flash: that a session was running
 * (which ROM, which mode) and the erase or commit message that was on its way to the kernel.
 * Recovery uses the message to finish it with its own bytes rather than with filler, because
 * filler can turn a half-received erase into an erase of FB01 (see [Recovery]).
 */
interface FlashJournal {
    data class Session(
        val romSha256: String,
        val romName: String,
        val mode: FlashMode,
        val startedAt: Long,
        /** A real write has started erasing: the ECU mustn't be reset until a write is verified. */
        val erasing: Boolean = false,
    )

    val session: Session?
    /** The ISO-TP payload of the erase/commit/validate being sent, or null between them. */
    val inflight: ByteArray?

    fun begin(session: Session)
    fun setInflight(payload: ByteArray?)
    /** The flash finished (or was never started): nothing to resume. */
    fun end()
}

class MemoryJournal : FlashJournal {
    override var session: FlashJournal.Session? = null
        private set
    override var inflight: ByteArray? = null
        private set

    override fun begin(session: FlashJournal.Session) { this.session = session; inflight = null }
    override fun setInflight(payload: ByteArray?) { inflight = payload?.copyOf() }
    override fun end() { session = null; inflight = null }
}

/** A small text file in the app's private storage, synced to disk on every change. */
class FileJournal(private val file: File) : FlashJournal {
    override var session: FlashJournal.Session? = null
        private set
    override var inflight: ByteArray? = null
        private set

    init { load() }

    private fun load() {
        val lines = runCatching { file.readLines() }.getOrNull() ?: return
        val m = lines.mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
        val mode = m["mode"]?.let { runCatching { FlashMode.valueOf(it) }.getOrNull() }
        val sha = m["rom"]
        if (mode != null && sha != null) {
            session = FlashJournal.Session(sha, m["name"].orEmpty(), mode, m["started"]?.toLongOrNull() ?: 0L, m["erasing"] == "true")
            inflight = m["inflight"]?.takeIf { it.isNotEmpty() && it.length % 2 == 0 }?.let { h ->
                runCatching { ByteArray(h.length / 2) { i -> h.substring(i * 2, i * 2 + 2).toInt(16).toByte() } }.getOrNull()
            }
        }
    }

    private fun save() {
        val s = session
        if (s == null) { file.delete(); return }
        val text = "rom=${s.romSha256}\nname=${s.romName.replace('\n', ' ')}\nmode=${s.mode}\nstarted=${s.startedAt}\nerasing=${s.erasing}\n" +
            "inflight=${inflight?.let { Hex.toHex(it) } ?: ""}\n"
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    override fun begin(session: FlashJournal.Session) { this.session = session; inflight = null; save() }
    override fun setInflight(payload: ByteArray?) { inflight = payload?.copyOf(); save() }
    override fun end() { session = null; inflight = null; save() }
}
