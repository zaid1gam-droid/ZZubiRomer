package dev.zzubiromer.transport

import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.SsmKLine
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Cuts SSM K-line frames out of a stream of received bytes. */
internal class KLineFrames(private val module: ModuleDef) {
    private var rx = ByteArray(0)

    fun add(bytes: ByteArray) { rx += bytes }

    fun clear() { rx = ByteArray(0) }

    /** Returns the first complete, checksum-valid frame addressed to the tester; drops echoes. */
    fun next(): ByteArray? {
        var i = 0
        while (i < rx.size) {
            val flen = SsmKLine.frameLength(rx, i, rx.size - i)
            if (flen < 0) {
                if (rx[i] == 0x80.toByte() && rx.size - i < 4) break // header incomplete
                i++
                continue
            }
            if (rx.size - i < flen) break // wait for more bytes
            val frame = rx.copyOfRange(i, i + flen)
            if (SsmKLine.checksum(frame) != frame.last()) { i++; continue }
            rx = rx.copyOfRange(i + flen, rx.size)
            i = 0
            if (frame[1] == module.tester.last() && frame[2] == module.address.last()) return frame
            // otherwise it was an echo of the request; keep scanning
        }
        if (i > 0) rx = rx.copyOfRange(i, rx.size)
        return null
    }
}

/**
 * SSM over K-line (4800 8N1) through a plain USB-to-serial K-line cable, such as a VAG KKL 409.1.
 * The cable only joins the serial line to the K-line, so everything sent comes back as an echo
 * before the ECU's reply. That also shows whether the cable has power and a K-line at all.
 */
class SerialKLineLink(
    private val io: SerialIo,
    private val module: ModuleDef,
    private val cable: String,
) : EcuLink {
    override val description = "K-line cable (${cable})"

    private val frames = KLineFrames(module)
    private val incoming = LinkedBlockingQueue<ByteArray>()
    @Volatile private var failure: Exception? = null
    @Volatile private var closing = false
    private var closed = false

    // One long read after another: Android can lose bytes when a short USB read times out.
    private val reader = Thread({
        val buf = ByteArray(1024)
        while (!closing) {
            try {
                val n = io.read(buf, READ_MS)
                if (n > 0) incoming += buf.copyOf(n)
            } catch (e: Exception) {
                failure = e
                break
            }
        }
    }, "kline-reader").apply { isDaemon = true }

    override fun open() {
        reader.start()
        // An ECU left in fast poll by a lost connection keeps sending: stop it first.
        if (poll(LISTEN_MS) != null) stopContinuous()
    }

    private fun poll(timeoutMs: Long): ByteArray? {
        incoming.poll(timeoutMs, TimeUnit.MILLISECONDS)?.let { return it }
        failure?.let { throw lost(it) }
        return null
    }

    private fun lost(e: Exception) =
        CableException("The K-line cable stopped responding (${e.message ?: e.javaClass.simpleName}). Check that it's plugged in, then connect again.")

    private fun write(bytes: ByteArray) {
        failure?.let { throw lost(it) }
        try { io.write(bytes) } catch (e: Exception) { throw lost(e) }
    }

    private fun clear() {
        incoming.clear()
        frames.clear()
    }

    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        clear()
        write(request)
        // The write returns before the bytes have gone out at 4800 baud.
        return readFrame(timeoutMs + wireMs(request.size)) { got ->
            if (got == 0) "Nothing came back from the K-line cable ($cable), not even an echo. " +
                "Check that it's in the car's OBD port with the ignition on, and that it's the right adapter."
            else "No ECU response (K-line cable) to ${shortHex(request)}. The cable works: $got bytes came back."
        }
    }

    private fun readFrame(timeoutMs: Long, error: (received: Int) -> String): ByteArray {
        frames.next()?.let { return it }
        var received = 0
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0) throw LinkException(error(received))
            val bytes = poll(left) ?: continue
            received += bytes.size
            frames.add(bytes)
            frames.next()?.let { return it }
        }
    }

    override val supportsContinuous: Boolean get() = true

    override fun startContinuous(request: ByteArray) {
        clear()
        write(request)
        // The first nextFrame() also has to wait for the request to go out.
        wireDelay = wireMs(request.size)
    }

    private var wireDelay = 0L

    override fun nextFrame(timeoutMs: Long): ByteArray {
        var frame = readFrame(timeoutMs + wireDelay) { "No ECU response (K-line cable, fast poll)" }
        wireDelay = 0
        // The ECU keeps streaming; if we fell behind, skip to the newest complete frame.
        while (true) frames.add(incoming.poll() ?: break)
        while (true) frame = frames.next() ?: break
        return frame
    }

    /** RomRaider clearLine: a 20-byte break stops the ECU streaming, then drain what's left. */
    override fun stopContinuous() {
        runCatching {
            write(ByteArray(20))
            val giveUp = System.nanoTime() + 2_000_000_000
            while (poll(QUIET_MS) != null && System.nanoTime() < giveUp) Unit
        }
        clear()
    }

    override fun close() {
        if (closed) return
        closed = true
        closing = true
        // Let the reader finish its read: closing the port under it isn't safe.
        if (reader.isAlive) reader.join(READ_MS * 3L)
        io.close()
    }

    companion object {
        const val BAUD = 4800
        private const val READ_MS = 250
        private const val LISTEN_MS = 150L
        private const val QUIET_MS = 100L

        /** How long [bytes] take on the wire: 10 bits each. */
        private fun wireMs(bytes: Int): Long = bytes * 10_000L / BAUD

        /**
         * Which adapter is the K-line cable: the one chosen, else the first that no plugin has been
         * given, FTDI ones first (what most KKL cables use). [only] is set while a connection is being
         * reopened, so another adapter isn't taken for the cable. Null if there's none.
         */
        fun pick(all: List<SerialAdapter>, chosen: String?, pluginKeys: Collection<String>, only: String? = null): SerialAdapter? {
            val free = all.filter { it.key !in pluginKeys }
            (only ?: chosen)?.let { id -> return free.firstOrNull { it.id == id } ?: all.firstOrNull { it.id == id } }
            return free.firstOrNull { it.chip == "Ftdi" } ?: free.firstOrNull()
        }
    }
}
