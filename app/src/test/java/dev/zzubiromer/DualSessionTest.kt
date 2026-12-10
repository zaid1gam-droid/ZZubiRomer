package dev.zzubiromer

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.EcuAddress
import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ProtocolDef
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.u
import dev.zzubiromer.logger.DualSession
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.logger.Reading
import dev.zzubiromer.transport.EcuLink
import dev.zzubiromer.transport.LinkException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Either half of the car: answers add+offset; the CAN half refuses RAM like the real ECU. */
private class HalfEcu(val offset: Int, val refuseRam: Boolean, val delayMs: Long = 5) : EcuLink {
    override val description = "half"
    @Volatile var dead = false
    @Volatile var closed = false
    private val id = Hex.parseBytes("0x000007E8")
    override fun open() { if (dead) throw LinkException("cannot open") }
    override fun close() { closed = true }
    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        Thread.sleep(delayMs)
        if (dead) throw LinkException("dead")
        if (request[4] == 0xAA.toByte()) {
            return id + byteArrayOf(0xEA.toByte(), 0xA2.toByte(), 0x10, 0x11, 0x8B.toByte(), 0x32, 0x78, 0x31, 0x07) + ByteArray(48) { -1 }
        }
        val a = (6 until request.size step 3).map { (request[it].u() shl 16) or (request[it + 1].u() shl 8) or request[it + 2].u() }
        if (refuseRam && a.any { it >= 0xFF0000 }) return id + byteArrayOf(0x7F, 0xA8.toByte(), 0x12)
        return id + byteArrayOf(0xE8.toByte()) + a.map { ((it and 0x0F) + offset).toByte() }
    }
}

class DualSessionTest {
    private val conv = Conversion("u", "x", "0", null, false, null, null, emptyMap())
    private val p1: LoggerParam = LoggerParam.Standard("P1", "P1", "", 1, EcuAddress(listOf(1)), null, null, listOf(conv))
    private val e1: LoggerParam = LoggerParam.Extended("E1", "E1", "", 1, mapOf("8B32783107" to EcuAddress(listOf(0xFF0002))), listOf(conv))
    private val protocol = ProtocolDef("SSM", null, emptyList(), listOf(p1, e1))
    private val module = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))
    private val logs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val can = HalfEcu(0, true)
    private val k = HalfEcu(100, false)
    private fun dual() = DualSession(
        LoggerSession(can, SsmCan(module), protocol), LoggerSession(k, SsmCan(module), protocol),
        emptySet(), false, { logs += it }, staleMs = 300, retryDelayMs = 10,
    )

    private fun await(what: String, ms: Long = 8000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return; Thread.sleep(20) }
        throw AssertionError("timed out: $what; log=$logs")
    }

    private fun DualSession.read(vararg p: LoggerParam): Map<String, Reading> = poll(p.toList(), false) { 0 }

    @Test fun standardOverCanAndExtendedOverK() {
        val d = dual()
        d.connect()
        assertEquals(listOf("P1", "E1"), d.supportedParams(protocol.params).map { it.id })
        await("extended value") { d.read(p1, e1).getValue("E1").value == 102.0 }
        assertEquals(1.0, d.read(p1, e1).getValue("P1").value, 1e-9) // from the CAN half
        assertTrue(d.rejectedParams.isEmpty()) // CAN was never asked for the Extended one
        await("k rate") { d.read(p1, e1); d.kRate > 0 }
        assertEquals(102.0, d.read(e1).getValue("E1").value, 1e-9) // Extended alone works too
        assertTrue(d.scan(listOf(p1, e1), { false }) { _, _ -> }.isEmpty())
        d.close()
        assertTrue(can.closed && k.closed)
    }

    @Test fun kLineDyingLeavesCanLoggingAndNeverShowsOldValues() {
        val d = dual()
        d.connect()
        await("extended value") { d.read(p1, e1).getValue("E1").value == 102.0 }
        k.dead = true
        await("extended goes N/A") { d.read(p1, e1).getValue("E1").text == "N/A" }
        assertEquals(1.0, d.read(p1, e1).getValue("P1").value, 1e-9)
        await("logged") { d.read(p1, e1); logs.any { "stopped answering" in it } }
        k.dead = false
        await("recovers") { d.read(p1, e1).getValue("E1").value == 102.0 }
        d.close()
    }

    /** Car test 2026-11-29: CAN fell to 2-6 samples/s waiting for the busy K-line session's lock. */
    @Test fun busyKLineDoesNotSlowCan() {
        val slowK = HalfEcu(100, false, delayMs = 45)
        val d = DualSession(
            LoggerSession(can, SsmCan(module), protocol), LoggerSession(slowK, SsmCan(module), protocol),
            emptySet(), false, { logs += it },
        )
        d.connect()
        await("extended value") { d.read(p1, e1).getValue("E1").value == 102.0 }
        var n = 0
        var worst = 0L
        val end = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < end) {
            val t = System.nanoTime()
            d.read(p1, e1)
            d.fastPollActive // what the engine asks after every sample
            d.rejectedParams
            worst = maxOf(worst, (System.nanoTime() - t) / 1_000_000)
            n++
        }
        d.close()
        println("CAN samples in 2 s: $n, worst gap $worst ms")
        assertTrue("only $n CAN samples in 2 s, worst gap $worst ms", n >= 60 && worst < 300)
    }
    @Test fun kLineThatWontOpenFallsBackToCan() {
        k.dead = true
        val d = dual()
        d.connect()
        assertNull(d.k)
        assertTrue(k.closed)
        assertTrue(logs.any { "CAN only" in it })
        assertEquals(1.0, d.read(p1).getValue("P1").value, 1e-9)
        d.close()
    }

    /** Car test 2026-12-03: after the cable was re-plugged, K-line didn't answer the first time. */
    @Test fun kLineThatIsSlowToWakeIsRetried() {
        var tries = 0
        val sleepyK = object : EcuLink by k {
            override fun open() { if (++tries < 2) throw LinkException("no answer yet") }
        }
        val d = DualSession(
            LoggerSession(can, SsmCan(module), protocol), LoggerSession(sleepyK, SsmCan(module), protocol),
            emptySet(), false, { logs += it }, retryDelayMs = 10,
        )
        d.connect()
        assertTrue(d.k != null)
        assertTrue(logs.any { "on try 2" in it })
        assertTrue(logs.none { "CAN only" in it })
        await("extended value") { d.read(p1, e1).getValue("E1").value == 102.0 }
        d.close()
    }
}