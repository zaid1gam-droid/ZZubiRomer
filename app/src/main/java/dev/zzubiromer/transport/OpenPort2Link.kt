package dev.zzubiromer.transport

import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.transport.OpenPort2.Companion as OP
import dev.zzubiromer.transport.OpenPortStreamParser.Companion as P

/** First bytes of a request for error messages, e.g. "80 10 F0 FE A8 00 FF 2E … (259 bytes)". */
internal fun shortHex(b: ByteArray): String =
    if (b.size <= 12) Hex.toHex(b, " ") else Hex.toHex(b.copyOfRange(0, 9), " ") + " … (${b.size} bytes)"

/**
 * SSM over K-line (ISO9141 4800 8N1) through the OpenPort 2.0. Channel set up the same
 * way as RomRaider's J2534ConnectionISO9141.
 */
class OpenPort2KLineLink(private val op: OpenPort2, private val module: ModuleDef) : EcuLink {
    override val description = "OpenPort 2.0 K-line (ISO9141)"
    private val channel = OP.PROTOCOL_ISO9141
    private var filterId = -1
    private var connected = false

    // Received K-line bytes; SSM frames are cut out of this stream.
    private var rx = ByteArray(0)

    override fun open() {
        op.openDevice()
        op.connect(channel, OP.FLAG_ISO9141_NO_CHECKSUM, 4800)
        connected = true
        op.setConfig(channel, OP.P1_MAX, 1)
        op.setConfig(channel, OP.P3_MIN, 1)
        op.setConfig(channel, OP.P4_MIN, 0)
        op.setConfig(channel, OP.LOOPBACK, 1)
        op.setConfig(channel, OP.DATA_BITS, 0) // 8 data bits
        op.setConfig(channel, OP.PARITY, 0)
        filterId = op.startFilter(channel, OP.PASS_FILTER, 0, byteArrayOf(0), byteArrayOf(0), null)
    }

    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        op.clearData(P.ISO9141)
        rx = ByteArray(0)
        op.writeMsg(channel, 0, request)
        return readFrame(timeoutMs) { "No ECU response (K-line) to ${shortHex(request)}" }
    }

    private fun readFrame(timeoutMs: Long, error: () -> String): ByteArray {
        extractFrame()?.let { return it }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) throw LinkException(error())
            val pkt = op.pollData(P.ISO9141, left) ?: continue
            if (!acceptPacket(pkt)) continue
            extractFrame()?.let { return it }
        }
    }

    /** Adds a received K-line packet's bytes to [rx]; false if it isn't ECU data. */
    private fun acceptPacket(pkt: OpenPortPacket.Data): Boolean {
        if (pkt.channel != P.ISO9141) return false
        // Loopback echoes of our own request arrive as TX_LB_* packets: ignore them.
        if (pkt.type != P.NORM_MSG) return false
        rx += pkt.body
        return true
    }

    // ---- fast poll (RomRaider J2534ConnectionISO9141 STATE_1) ------------------------

    override val supportsContinuous: Boolean get() = true

    override fun startContinuous(request: ByteArray) {
        op.clearData(P.ISO9141)
        rx = ByteArray(0)
        op.writeMsg(channel, 0, request)
    }

    override fun nextFrame(timeoutMs: Long): ByteArray {
        var frame = readFrame(timeoutMs) { "No ECU response (K-line fast poll)" }
        // The ECU keeps streaming; if we fell behind, skip to the newest complete frame.
        while (true) {
            val pkt = op.pollData(P.ISO9141, 0) ?: break
            acceptPacket(pkt)
        }
        while (true) frame = extractFrame() ?: break
        return frame
    }

    /** RomRaider clearLine: a 20-byte break stops the ECU streaming, then drain what's left. */
    override fun stopContinuous() {
        runCatching { op.writeMsg(channel, 0, ByteArray(20)) }
        val giveUp = System.currentTimeMillis() + 2000
        while (op.pollData(P.ISO9141, 100) != null && System.currentTimeMillis() < giveUp) Unit
        op.clearData(P.ISO9141)
        rx = ByteArray(0)
    }

    /** Returns the first complete, checksum-valid frame addressed to the tester; drops echoes. */
    private fun extractFrame(): ByteArray? {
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

    override fun close() {
        if (filterId >= 0) runCatching { op.stopFilter(channel, filterId) }
        if (connected) runCatching { op.disconnect(channel) }
        op.close()
    }
}

/**
 * SSM over CAN (ISO15765, 500 kbps) through the OpenPort 2.0. Channel set up the same
 * way as RomRaider's J2534ConnectionISO15765 (flow-control filter 7E8 -> 7E0).
 */
class OpenPort2CanLink(private val op: OpenPort2, private val module: ModuleDef) : EcuLink {
    override val description = "OpenPort 2.0 CAN (ISO15765)"
    /** The size of each packet the last reply came in, for the flash log when one is wrong. */
    val packets = ArrayList<Int>()
    private val channel = OP.PROTOCOL_ISO15765
    private var filterId = -1
    private var connected = false

    override fun open() {
        op.openDevice()
        op.connect(channel, 0, 500000)
        connected = true
        op.setConfig(channel, OP.LOOPBACK, 0)
        op.setConfig(channel, OP.ISO15765_BS, 0)
        op.setConfig(channel, OP.ISO15765_STMIN, 0)
        op.setConfig(channel, OP.BS_TX, 0xFFFF)
        op.setConfig(channel, OP.STMIN_TX, 0xFFFF)
        op.setConfig(channel, OP.ISO15765_WFT_MAX, 0)
        val mask = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        filterId = op.startFilter(
            channel, OP.FLOW_CONTROL_FILTER, OP.TX_ISO15765_FRAME_PAD,
            mask, pad4(module.address), pad4(module.tester),
        )
    }

    private fun pad4(b: ByteArray): ByteArray =
        if (b.size >= 4) b.copyOfRange(b.size - 4, b.size) else ByteArray(4 - b.size) + b

    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        op.clearData(P.ISO15765)
        packets.clear()
        op.writeMsg(channel, OP.TX_ISO15765_FRAME_PAD, request)
        val expectId = pad4(module.address)
        var msg = ByteArray(0)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) {
                if (msg.size > 4 && msg.copyOfRange(0, 4).contentEquals(expectId)) return msg
                throw LinkException("No ECU response (CAN) to ${shortHex(request)}")
            }
            val pkt = op.pollData(P.ISO15765, left) ?: continue
            if (pkt.channel != P.ISO15765) continue
            // CAN packet bodies start with a 4-byte timestamp.
            var payload = if (pkt.body.size > 4) pkt.body.copyOfRange(4, pkt.body.size) else ByteArray(0)
            packets += pkt.body.size
            // A long reply comes in several packets and the cable repeats the CAN id in each (FastECU
            // J2534_linux.cpp does the same; seen in the car 2026-12-14 as 56 extra bytes in a 1 KB read).
            if (msg.isNotEmpty() && payload.size >= 4 && payload.copyOfRange(0, 4).contentEquals(expectId)) {
                payload = payload.copyOfRange(4, payload.size)
            }
            when (pkt.type) {
                P.NORM_MSG_START_IND -> { msg = ByteArray(0); packets.clear() }
                P.NORM_MSG -> msg += payload
                P.RX_MSG_END_IND, P.EXT_ADDR_MSG_END_IND -> {
                    msg += payload
                    // 7F xx 78 = "request received, answer pending": not a refusal, keep waiting.
                    val pending = msg.size >= 7 && msg[4] == 0x7F.toByte() && msg[6] == 0x78.toByte()
                    if (!pending && msg.size > 4 && msg.copyOfRange(0, 4).contentEquals(expectId)) return msg
                    msg = ByteArray(0)
                }
                else -> Unit // TX done / loopback
            }
        }
    }

    override fun close() {
        if (filterId >= 0) runCatching { op.stopFilter(channel, filterId) }
        if (connected) runCatching { op.disconnect(channel) }
        op.close()
    }
}
