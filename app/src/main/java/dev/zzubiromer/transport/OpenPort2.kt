package dev.zzubiromer.transport

import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Driver for the Tactrix OpenPort 2.0 over its raw USB bulk interface. This is
 * the J2534 PassThru API of the Windows DLL, re-done as the cable's ASCII
 * command set:
 *
 *  ati / ata       open + version      -> "ari ..." / "aro"
 *  ato<p> f b 0    PassThruConnect     -> "aro"
 *  ats<ch> p v     SET_CONFIG          -> "aro"
 *  atf<ch> t f n   StartMsgFilter      -> "arf<ch> <id>"  (+ raw mask/pattern/flow bytes)
 *  att<ch> n f     WriteMsgs           (+ raw message bytes)
 *  atc<ch>         Disconnect          -> "aro"
 *  atz             Close               -> "aro"
 */
class OpenPort2(private val io: BulkIo) : AutoCloseable {

    private val parser = OpenPortStreamParser()
    private val text = LinkedBlockingQueue<String>()
    /** Received packets, one queue per channel, so CAN and K-line can share the cable. */
    private val data = ConcurrentHashMap<Int, LinkedBlockingQueue<OpenPortPacket.Data>>()
    private fun queue(channel: Int) = data.getOrPut(channel) { LinkedBlockingQueue() }

    /** Links currently using the cable; it is really closed when the last one is done. */
    private var users = 0
    private val commandLock = Any()
    private val writeLock = Any()

    @Volatile private var running = false
    private var reader: Thread? = null

    /** Last non-fatal message for the UI (e.g. firmware version). */
    var firmware: String = ""
        private set

    fun start() {
        if (running) return
        running = true
        reader = Thread({ readLoop() }, "openport-reader").apply { isDaemon = true; start() }
    }

    private fun readLoop() {
        val buf = ByteArray(4096)
        while (running) {
            val t = System.nanoTime()
            val n = try { io.read(buf, 100) } catch (e: Exception) { -1 }
            if (!running) break
            // An instant failure (cable gone) must not spin the CPU; a timeout takes 100 ms.
            if (n < 0 && System.nanoTime() - t < 20_000_000) Thread.sleep(20)
            if (n > 0) {
                for (p in parser.feed(buf, n)) {
                    when (p) {
                        is OpenPortPacket.Text -> text.offer(p.line)
                        is OpenPortPacket.Data -> queue(p.channel).offer(p)
                    }
                }
            }
        }
    }

    /**
     * Sends an AT command and waits for a reply line starting with [expect].
     * An "are" reply is turned into an exception.
     */
    fun command(cmd: String, extra: ByteArray = ByteArray(0), expect: String = "aro", timeoutMs: Long = 2000): String = synchronized(commandLock) {
        text.clear()
        write(cmd.toByteArray(Charsets.ISO_8859_1) + extra)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) throw LinkException("OpenPort: no reply to '${cmd.trim()}'")
            val line = text.poll(left, TimeUnit.MILLISECONDS) ?: continue
            if (line.startsWith("are")) {
                throw LinkException("OpenPort error reply '${line}' to '${cmd.trim()}'")
            }
            if (line.startsWith(expect)) return@synchronized line
            Log.d(TAG, "ignored reply: $line")
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    private fun write(bytes: ByteArray) {
        val n = synchronized(writeLock) { io.write(bytes, 1000) }
        if (n != bytes.size) throw CableException(
            "The OpenPort stopped accepting data ($n/${bytes.size}; ${io.diagnosis}). " +
                "If the car was just switched off, that may be why. Otherwise unplug the cable's USB end, wait 5 s, and plug it back in."
        )
    }

    /** Set if the cable only answered after being revived, for the log. */
    var openNote: String? = null
        private set

    /** PassThruOpen; a second link on the same cable just joins in. */
    @Synchronized
    fun openDevice() {
        if (users++ > 0) return
        start()
        // The cable may still be waiting for the rest of an interrupted command, so ask twice;
        // then try to revive it (seen 2026-11-29: it took data but never answered until replugged).
        var ver: String? = null
        val tried = mutableListOf<String>()
        for (attempt in 1..4) {
            if (attempt > 2) tried += io.recover(attempt - 2)
            try {
                ver = command("\r\n\r\nati\r\n", expect = "ari", timeoutMs = 1000)
                break
            } catch (e: CableException) {
                throw e
            } catch (e: LinkException) {
                if (attempt == 4) throw CableException(
                    "The OpenPort isn't answering (tried: ${tried.joinToString()}). " +
                        "Unplug the cable's USB end from the phone, wait 5 s, plug it back in, then connect again."
                )
            }
        }
        if (tried.isNotEmpty()) openNote = "The OpenPort wasn't answering; it works after: ${tried.joinToString()}"
        ver!!
        firmware = ver.substringAfterLast(':', ver).trim()
        command("ata\r\n")
    }

    fun connect(protocolId: Int, flags: Int, baud: Int) {
        command("ato$protocolId $flags $baud 0\r\n")
    }

    fun setConfig(channel: Int, parameter: Int, value: Int) {
        command("ats$channel $parameter $value\r\n")
    }

    /** Returns the filter id. */
    fun startFilter(channel: Int, type: Int, txFlags: Int, mask: ByteArray, pattern: ByteArray, flow: ByteArray?): Int {
        require(mask.size == pattern.size && mask.size <= 12)
        val raw = mask + pattern + (flow ?: ByteArray(0))
        val reply = command("atf$channel $type $txFlags ${mask.size}\r\n", extra = raw, expect = "arf")
        return reply.split(' ', '\r', '\n').filter { it.isNotEmpty() }.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun stopFilter(channel: Int, filterId: Int) {
        command("atk$channel $filterId\r\n")
    }

    /** PassThruWriteMsgs: header line followed directly by the raw bytes (no CR/LF after). */
    fun writeMsg(channel: Int, txFlags: Int, msg: ByteArray) {
        write("att$channel ${msg.size} $txFlags\r\n".toByteArray(Charsets.ISO_8859_1) + msg)
    }

    fun pollData(channel: Int, timeoutMs: Long): OpenPortPacket.Data? =
        queue(channel).poll(timeoutMs, TimeUnit.MILLISECONDS)

    fun clearData(channel: Int) = queue(channel).clear()

    fun disconnect(channel: Int) {
        command("atc$channel\r\n")
    }

    /**
     * Battery voltage at OBD pin 16 in mV (J2534 READ_VBATT): "atr 16" answers with a text
     * line starting "arr" whose last number is the voltage, as FastECU's Linux J2534 reads it.
     */
    fun batteryMillivolts(): Int {
        val line = command("atr 16\r\n", expect = "arr")
        return line.trim().split(' ').last().toIntOrNull()
            ?: throw LinkException("OpenPort: can't read the battery voltage from '$line'")
    }

    @Synchronized
    override fun close() {
        if (--users > 0) return // the other link still needs the cable
        users = 0
        runCatching { command("atz\r\n", timeoutMs = 500) }
        running = false
        reader?.join(500)
        runCatching { io.close() }
    }

    companion object {
        private const val TAG = "OpenPort2"

        const val VENDOR_ID = 0x0403
        const val PRODUCT_ID = 0xCC4D

        // J2534 protocol ids
        const val PROTOCOL_ISO9141 = 3
        const val PROTOCOL_CAN = 5
        const val PROTOCOL_ISO15765 = 6

        // J2534 connect / tx flags
        const val FLAG_ISO9141_NO_CHECKSUM = 0x0200
        const val TX_ISO15765_FRAME_PAD = 0x0040

        // filter types
        const val PASS_FILTER = 1
        const val FLOW_CONTROL_FILTER = 3

        // J2534 config parameter ids
        const val LOOPBACK = 0x03
        const val P1_MAX = 0x07
        const val P3_MIN = 0x0A
        const val P4_MIN = 0x0C
        const val PARITY = 0x16
        const val ISO15765_BS = 0x1E
        const val ISO15765_STMIN = 0x1F
        const val DATA_BITS = 0x20
        const val BS_TX = 0x22
        const val STMIN_TX = 0x23
        const val ISO15765_WFT_MAX = 0x25
    }
}
