package dev.zzubiromer.flash

import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.transport.LinkException
import dev.zzubiromer.transport.OpenPort2
import dev.zzubiromer.transport.OpenPort2CanLink
import java.io.Closeable

/**
 * What the flasher needs from the cable: ISO-TP requests to the ECU on 7E0/7E8, the battery
 * voltage, and raw CAN frames to un-stick a kernel that is waiting for the rest of a message.
 */
interface FlashLink : Closeable {
    /**
     * Sends [payload] (ISO-TP data, no CAN id) to 7E0 and returns the reply's data from 7E8,
     * without the CAN id. Throws [LinkException] when nothing comes back in [timeoutMs], and
     * [dev.zzubiromer.transport.CableException] when the cable itself is gone.
     */
    fun request(payload: ByteArray, timeoutMs: Long): ByteArray

    /** How the last reply arrived from the cable, for the log when it was wrong. */
    fun replyShape(): String = ""

    /** Battery voltage at the OBD socket, in volts. */
    fun batteryVolts(): Double

    /** Sends each of [frames] (8 data bytes) as a plain CAN frame on 0x7E0, outside ISO-TP. */
    fun sendRawFrames(frames: List<ByteArray>)
}

/** The OpenPort 2.0 as a [FlashLink], reusing the logger's ISO15765 channel set-up (500 kbit/s, 7E0/7E8). */
class OpenPortFlashLink(private val op: OpenPort2) : FlashLink {
    private var can: OpenPort2CanLink? = null
    private var deviceOpen = false

    /** Opens the cable and the ISO15765 channel. */
    fun open() {
        // Set first: after a failed open, close() must still let go of the USB connection. Left open, its
        // reader thread could take the answers meant for the next try (seen in the car, 2026-12-13).
        deviceOpen = true
        op.openDevice()
        openIso()
    }

    private fun openIso() {
        can = OpenPort2CanLink(op, ECU)
        can!!.open() // kept in can even if this fails, so close() counts it out
    }

    override fun request(payload: ByteArray, timeoutMs: Long): ByteArray {
        val link = can ?: throw LinkException("The CAN channel isn't open")
        val reply = link.exchange(TESTER + payload, timeoutMs)
        return reply.copyOfRange(4, reply.size)
    }

    override fun replyShape(): String = can?.packets?.let { " (cable packets: ${it.joinToString(" ")})" } ?: ""

    override fun batteryVolts(): Double = op.batteryMillivolts() / 1000.0

    /**
     * The ISO15765 channel is closed while the raw CAN channel (J2534 protocol 5) sends, then
     * opened again: the cable would otherwise do flow control on the frames itself.
     */
    override fun sendRawFrames(frames: List<ByteArray>) {
        can?.close()
        can = null
        val ch = OpenPort2.PROTOCOL_CAN
        try {
            op.connect(ch, 0, 500000)
            try {
                for (f in frames) {
                    require(f.size == 8)
                    op.writeMsg(ch, 0, TESTER + f)
                    Thread.sleep(2)
                }
                Thread.sleep(50)
            } finally {
                runCatching { op.disconnect(ch) }
            }
        } finally {
            openIso()
        }
    }

    override fun close() {
        runCatching { can?.close() }
        can = null
        if (deviceOpen) { deviceOpen = false; runCatching { op.close() } }
    }

    companion object {
        private val TESTER = byteArrayOf(0, 0, 0x07, 0xE0.toByte())
        private val ECU = ModuleDef("ecu", "Engine Control Unit", byteArrayOf(0, 0, 0x07, 0xE8.toByte()), TESTER)
    }
}
