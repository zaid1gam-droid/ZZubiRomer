package dev.zzubiromer

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.EcuAddress
import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ProtocolDef
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.u
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.transport.EcuLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A CAN ECU that refuses (7F A8 31) any read that includes address 0xFFAA00. */
private class PickyCanEcu : EcuLink {
    override val description = "fake CAN ECU"
    val requests = mutableListOf<List<Int>>()
    private val id = Hex.parseBytes("0x000007E8")

    override fun open() {}
    override fun close() {}

    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray = when (request[4]) {
        0xAA.toByte() -> id + byteArrayOf(0xEA.toByte(), 0xA2.toByte(), 0x10, 0x11, 0x8B.toByte(), 0x32, 0x78, 0x31, 0x07) +
            ByteArray(48) { 0xFF.toByte() }
        0xA8.toByte() -> {
            val addrs = (6 until request.size step 3).map { o ->
                (request[o].u() shl 16) or (request[o + 1].u() shl 8) or request[o + 2].u()
            }
            requests += addrs
            if (BAD in addrs) id + byteArrayOf(0x7F, 0xA8.toByte(), 0x31)
            else id + byteArrayOf(0xE8.toByte()) + addrs.map { (it and 0xFF).toByte() }
        }
        else -> error("unexpected")
    }

    companion object { const val BAD = 0xFFAA00 }
}

class RejectedParamTest {
    private val conv = Conversion("u", "x", "0", null, false, null, null, emptyMap())
    private fun p(id: String, addr: Int) = LoggerParam.Standard(id, id, "", 1, EcuAddress(listOf(addr)), null, null, listOf(conv))

    @Test fun refusedParameterIsDroppedAndTheRestKeepLogging() {
        val params = listOf(p("P1", 0x07), p("KNOCK", PickyCanEcu.BAD), p("P2", 0x08))
        val protocol = ProtocolDef("SSM", null, emptyList(), params)
        val ecu = PickyCanEcu()
        val module = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))
        val s = LoggerSession(ecu, SsmCan(module), protocol)
        s.connect()

        val first = s.poll(params) { 0 }
        assertEquals(7.0, first.getValue("P1").value, 1e-9)
        assertEquals(8.0, first.getValue("P2").value, 1e-9)
        assertEquals("N/A", first.getValue("KNOCK").text)
        assertEquals(setOf("KNOCK"), s.rejectedParams)

        // Later polls leave the refused address out entirely.
        ecu.requests.clear()
        val second = s.poll(params) { 0 }
        assertEquals(7.0, second.getValue("P1").value, 1e-9)
        assertTrue(ecu.requests.isNotEmpty())
        assertFalse(ecu.requests.any { PickyCanEcu.BAD in it })
    }
}
