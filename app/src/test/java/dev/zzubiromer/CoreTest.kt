package dev.zzubiromer

import dev.zzubiromer.core.Expr
import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.LoggerDefinitionParser
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.EcuInit
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.transport.SimulatedEcuLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExprTest {
    private fun ev(s: String, x: Double = 0.0, vars: Map<String, Double> = emptyMap()) =
        Expr.parse(s).eval { if (it == "x") x else vars.getValue(it) }

    @Test fun arithmetic() {
        assertEquals(1000.0, ev("x/4", 4000.0), 1e-9)
        assertEquals(50.0, ev("(x-128)*100/128", 192.0), 1e-9)
        assertEquals(-40.0, ev("x-40", 0.0), 1e-9)
        assertEquals(212.0, ev("32+9*(x-40)/5", 140.0), 1e-9)
        assertEquals(512.0, ev("2^3^2"), 1e-9)
        assertEquals(-4.0, ev("-2^2"), 1e-9)
        assertEquals(1500.0, ev("1.5e3"), 1e-9)
        assertEquals(255.0, ev("0xFF"), 1e-9)
    }

    @Test fun functionsAndLogic() {
        assertEquals(3.0, ev("sqrt(9)"), 1e-9)
        assertEquals(2.0, ev("log(100)"), 1e-9)
        assertEquals(5.0, ev("max(1, 5, 2)"), 1e-9)
        assertEquals(7.0, ev("if(x > 1 && x < 3, 7, 9)", 2.0), 1e-9)
        assertEquals(1.0, ev("x == 2 || x == 3", 3.0), 1e-9)
    }

    @Test fun derivedVariables() {
        val e = Expr.parse("(P12*60)/P8")
        assertEquals(setOf("P12", "P8"), e.variables)
        assertEquals(3.0, e.eval(mapOf("P12" to 150.0, "P8" to 3000.0)::getValue), 1e-9)
    }
}

class SsmTest {
    private val kModule = ModuleDef("ecu", "", byteArrayOf(0x10), byteArrayOf(0xF0.toByte()))
    private val canModule = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))

    @Test fun kLineInitMatchesRomRaider() {
        // RomRaider comment: 0x80 0x10 0xF0 0x01 0xBF 0x40
        assertEquals("8010F001BF40", Hex.toHex(SsmKLine(kModule).initRequest()))
    }

    @Test fun kLineChecksum() {
        // RomRaider reset example: 80 10 F0 05 B8 00 00 60 40 DD
        val f = byteArrayOf(0x80.toByte(), 0x10, 0xF0.toByte(), 0x05, 0xB8.toByte(), 0, 0, 0x60, 0x40, 0)
        assertEquals(0xDD.toByte(), SsmKLine.checksum(f))
    }

    @Test fun kLineReadRequestAndResponse() {
        val p = SsmKLine(kModule)
        val req = p.readAddressRequest(listOf(0x00000E, 0x00000F))
        assertEquals("8010F008A80000000E00000F", Hex.toHex(req).dropLast(2))
        assertEquals(SsmKLine.checksum(req), req.last())

        val resp = byteArrayOf(0x80.toByte(), 0xF0.toByte(), 0x10, 0x03, 0xE8.toByte(), 0x2E, 0xE0.toByte(), 0)
        resp[resp.size - 1] = SsmKLine.checksum(resp)
        assertEquals("2EE0", Hex.toHex(p.responseData(resp, 0xE8.toByte())))
    }

    @Test fun canRequests() {
        val p = SsmCan(canModule)
        assertEquals("000007E0AA", Hex.toHex(p.initRequest()))
        assertEquals("000007E0A800000008", Hex.toHex(p.readAddressRequest(listOf(0x08))))
        val resp = Hex.parseBytes("0x000007E8") + byteArrayOf(0xE8.toByte(), 0x55)
        assertEquals("55", Hex.toHex(p.responseData(resp, 0xE8.toByte())))
    }

    @Test fun ecuInitId() {
        // RomRaider comment: ... FF A21011315258400673FA... -> ECU id 3152584006
        val data = "A21011315258400673FA".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val init = EcuInit(data)
        assertEquals("3152584006", init.ecuId)
        assertTrue(init.supports(8, 6)) // 0x73 = 0111 0011
        assertTrue(!init.supports(8, 7))
    }
}

class DefinitionAndSessionTest {
    private fun sample() = File("src/test/resources/sample_logger.xml").inputStream().use { LoggerDefinitionParser.parse(it) }

    @Test fun parsesSampleDefinition() {
        val def = sample()
        val ssm = def.protocol("SSM")!!
        assertEquals(2, ssm.transports.size)
        assertEquals("000007E8", Hex.toHex(ssm.transport("iso15765")!!.modules[0].address))
        val rpm = ssm.params.first { it.id == "P8" } as LoggerParam.Standard
        assertEquals(listOf(0x0E, 0x0F), rpm.address.addresses)
        val derived = ssm.params.first { it.id == "P200" } as LoggerParam.Derived
        assertEquals(listOf("P12", "P8"), derived.depends)
        assertTrue(ssm.params.any { it is LoggerParam.Switch })
    }

    @Test fun pollsSimulator() {
        val ssm = sample().protocol("SSM")!!
        val module = ssm.transport("iso9141")!!.modules[0]
        val session = LoggerSession(SimulatedEcuLink(simulateBaudDelay = false), SsmKLine(module), ssm)
        val init = session.connect()
        assertEquals("2F12785206", init.ecuId)
        val supported = session.supportedParams()
        assertEquals(ssm.params.size, supported.size)

        val pick = supported.filter { it.id in setOf("P8", "P200", "P2", "S1") }
        val values = session.poll(pick) { 0 }
        assertEquals(setOf("P8", "P200", "P2", "S1"), values.keys)
        val rpm = values.getValue("P8").value
        assertTrue("rpm $rpm", rpm in 500.0..7000.0)
        assertTrue(values.getValue("P200").value > 0.0)
        // Fahrenheit conversion selected for coolant
        val f = session.poll(pick) { if (it == "P2") 1 else 0 }.getValue("P2")
        assertEquals("F", f.units)
    }
}
