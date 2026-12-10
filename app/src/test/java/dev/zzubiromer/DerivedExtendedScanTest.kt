package dev.zzubiromer

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.EcuAddress
import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.LoggerDefinitionParser
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ProtocolDef
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.ssm.SsmException
import dev.zzubiromer.core.u
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.transport.EcuLink
import dev.zzubiromer.transport.LinkException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/** CAN ECU 8B32783107 with fixed memory; can refuse, ignore, or go completely silent. */
private class FixedEcu(val memory: (Int) -> Int) : EcuLink {
    override val description = "fixed"
    var refuse: Set<Int> = emptySet()
    var silent: Set<Int> = emptySet()
    var dead = false
    private val id = Hex.parseBytes("0x000007E8")
    override fun open() {}
    override fun close() {}
    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        if (dead) throw LinkException("dead")
        if (request[4] == 0xAA.toByte()) {
            return id + byteArrayOf(0xEA.toByte(), 0xA2.toByte(), 0x10, 0x11, 0x8B.toByte(), 0x32, 0x78, 0x31, 0x07) +
                ByteArray(96) { 0xFF.toByte() }
        }
        val a = (6 until request.size step 3).map { (request[it].u() shl 16) or (request[it + 1].u() shl 8) or request[it + 2].u() }
        if (a.any { it in silent }) throw LinkException("no reply")
        if (a.any { it in refuse }) return id + byteArrayOf(0x7F, 0xA8.toByte(), 0x31)
        return id + byteArrayOf(0xE8.toByte()) + a.map { memory(it).toByte() }
    }
}

class DerivedExtendedScanTest {
    private val v370 = File("src/main/assets/logger_STD_EN_v370.xml").inputStream()
        .use { LoggerDefinitionParser.parse(it) }.protocol("SSM")!!
    private val module = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))
    private fun session(e: EcuLink, p: ProtocolDef = v370) = LoggerSession(e, SsmCan(module), p).also { it.connect() }

    @Test fun volumetricEfficiencyUsesTheUnitsItAsksFor() {
        // RPM 3000 (x/4), MAF 100 g/s (x/100), IAT 20 C (x-40), MAP 100 kPa
        val mem = mapOf(0x0D to 100, 0x0E to 0x2E, 0x0F to 0xE0, 0x12 to 60, 0x13 to 0x27, 0x14 to 0x10)
        val s = session(FixedEcu { mem[it] ?: 0 })
        val byId = v370.params.associateBy { it.id }
        val r = s.poll(listOf(byId.getValue("P242"), byId.getValue("P243"))) { 0 }
        val load = 100.0 * 60 / 3000
        fun ve(litres: Double) = (load * 2 * 8.314472 * (20 + 273.15)) / (100 * litres * 28.97) * 100
        assertEquals(ve(2.0), r.getValue("P242").value, 1e-6)
        assertEquals(ve(2.5), r.getValue("P243").value, 1e-6)
    }

    @Test fun everyUnitReferenceInV370Resolves() {
        val byId = v370.params.associateBy { it.id }
        var checked = 0
        for (p in v370.params.filterIsInstance<LoggerParam.Derived>()) for (c in p.conversions) {
            assertNotNull("${p.id}: ${c.exprText}", c.expr)
            for (v in c.expr!!.variables.filter { ':' in it }) {
                val target = byId[v.substringBefore(':')]
                assertTrue("${p.id} uses $v", target != null && target.conversions.any { it.units == v.substringAfter(':') })
                checked++
            }
        }
        assertTrue("checked $checked", checked > 5)
    }

    @Test fun allExtendedParametersOfThisEcuDecode() {
        // Every 4-byte group reads as the float 1.5, whatever the start address.
        val s = session(FixedEcu { 0 })
        val ext = s.supportedParams().filterIsInstance<LoggerParam.Extended>()
        assertEquals(61, ext.size)
        val bytes = ByteBuffer.allocate(4).putFloat(1.5f).array()
        for (p in ext) {
            val start = s.addressOf(p)!!.addresses.first()
            val one = session(FixedEcu { bytes[(it - start).coerceIn(0, 3)].u() })
            val r = one.poll(listOf(p)) { 0 }.getValue(p.id)
            assertTrue("${p.id} ${p.name}: ${r.error}", r.error == null && !r.value.isNaN())
            if (p.conversions[0].storageType == "float" && p.conversions[0].exprText == "x") assertEquals(p.name, 1.5, r.value, 1e-6)
        }
    }

    private val conv = Conversion("u", "x", "0", null, false, null, null, emptyMap())
    private fun p(id: String, a: Int) = LoggerParam.Standard(id, id, "", 1, EcuAddress(listOf(a)), null, null, listOf(conv))

    @Test fun scanFindsRefusedAndSilentParametersOnly() {
        val params: List<LoggerParam> = (1..30).map { p("P$it", it) } +
            LoggerParam.Derived("D1", "D1", "", 1, listOf("P7"), listOf(conv)) +
            LoggerParam.Derived("D2", "D2", "", 1, listOf("D1"), listOf(conv)) +
            LoggerParam.Derived("D3", "D3", "", 1, listOf("P1"), listOf(conv))
        val ecu = FixedEcu { it }.apply { refuse = setOf(7, 22); silent = setOf(15) }
        val s = session(ecu, ProtocolDef("SSM", null, emptyList(), params))
        var last = 0 to 0
        val refused = s.scan(params, { false }) { a, b -> last = a to b }
        assertEquals(setOf("P7", "P15", "P22"), refused)
        assertEquals(30 to 30, last)
        val kept = s.withoutRefused(params, refused).map { it.id }.toSet()
        assertEquals(params.map { it.id }.toSet() - setOf("P7", "P15", "P22", "D1", "D2"), kept)
        // A calculated parameter with a refused input explains itself.
        assertEquals("N/A", s.poll(listOf(params.first { it.id == "D1" })) { 0 }.getValue("D1").text)
    }

    @Test fun scanAbortsWhenTheConnectionDies() {
        val params = (1..30).map { p("P$it", it) }
        val ecu = FixedEcu { it }
        val s = session(ecu, ProtocolDef("SSM", null, emptyList(), params))
        try {
            s.scan(params, { false }) { done, _ -> if (done >= 8) ecu.dead = true }
            fail("should abort")
        } catch (e: LinkException) { /* expected */ }
        assertTrue(s.rejectedParams.isEmpty())
        try { s.scan(params, { true }) { _, _ -> }; fail("should cancel") } catch (e: SsmException) { /* expected */ }
    }
}
