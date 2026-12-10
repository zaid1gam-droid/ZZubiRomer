package dev.zzubiromer

import dev.zzubiromer.core.EcuDefinitionParser
import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.LoggerDefinitionParser
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.logger.LearningReader
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.transport.SimulatedEcuLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SsmWriteAndFastPollTest {
    private val kModule = ModuleDef("ecu", "", byteArrayOf(0x10), byteArrayOf(0xF0.toByte()))
    private val canModule = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))

    @Test fun kLineResetMatchesRomRaider() {
        // RomRaider comment: 80 10 F0 05 B8 00 00 60 40 DD
        assertEquals("8010F005B800006040DD", Hex.toHex(SsmKLine(kModule).ecuResetRequest()))
    }

    @Test fun canResetMatchesRomRaider() {
        // RomRaider comment: 000007E0 B8 000060 40
        assertEquals("000007E0B800006040", Hex.toHex(SsmCan(canModule).ecuResetRequest()))
    }

    @Test fun continuousReadUsesPadByte01() {
        val req = SsmKLine(kModule).readAddressRequest(listOf(0x08), continuous = true)
        assertEquals("8010F005A801000008", Hex.toHex(req).dropLast(2))
        assertEquals(SsmKLine.checksum(req), req.last())
        assertFalse(SsmCan(canModule).supportsContinuousRead)
    }
}

class DiagnosticsSessionTest {
    private fun sample() = File("src/test/resources/sample_logger.xml").inputStream().use { LoggerDefinitionParser.parse(it) }.protocol("SSM")!!

    private fun session(): LoggerSession {
        val ssm = sample()
        val module = ssm.transport("iso9141")!!.modules[0]
        return LoggerSession(SimulatedEcuLink(simulateBaudDelay = false), SsmKLine(module), ssm).also { it.connect() }
    }

    @Test fun kLineReadsStayWithinFortyAddresses() {
        val ssm = sample()
        val module = ssm.transport("iso9141")!!.modules[0]
        val sizes = mutableListOf<Int>()
        val sim = SimulatedEcuLink(simulateBaudDelay = false)
        val counting = object : dev.zzubiromer.transport.EcuLink by sim {
            override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
                if (request[4] == 0xA8.toByte()) sizes += (request.size - 7) / 3
                return sim.exchange(request, timeoutMs)
            }
        }
        val s = LoggerSession(counting, SsmKLine(module), ssm).also { it.connect() }
        val mem = s.readAddresses((0 until 100).map { 0xFF6000 + it })
        assertEquals(100, mem.size)
        assertEquals(listOf(40, 40, 20), sizes)
    }

    @Test fun sampleHasCodesAndFastPollModule() {
        val ssm = sample()
        assertEquals(6, ssm.dtcs.size)
        assertTrue(ssm.transport("iso9141")!!.modules[0].fastPoll)
        assertFalse(ssm.transport("iso15765")!!.modules[0].fastPoll)
    }

    @Test fun fastPollStreamsValues() {
        val s = session()
        val pick = s.supportedParams().filter { it.id in setOf("P8", "P2") }
        val first = s.poll(pick, fastPoll = true) { 0 }
        assertTrue(s.fastPollActive)
        val second = s.poll(pick, fastPoll = true) { 0 }
        assertEquals(first.keys, second.keys)
        // Turning fast poll off goes back to single reads.
        s.poll(pick, fastPoll = false) { 0 }
        assertFalse(s.fastPollActive)
    }

    @Test fun readsAndClearsTroubleCodes() {
        val s = session()
        val dtcs = sample().dtcs
        val set = s.readTroubleCodes(dtcs).associateBy { it.dtc.id }
        assertEquals(setOf("D4", "D5", "D6"), set.keys)
        assertTrue(set.getValue("D4").current && set.getValue("D4").stored)
        assertTrue(!set.getValue("D5").current && set.getValue("D5").stored)
        s.resetEcu()
        assertTrue(s.readTroubleCodes(dtcs).isEmpty())
    }

    @Test fun readsLearningTables() {
        val s = session()
        val romDef = File("src/test/resources/sample_ecu_defs.xml").inputStream().use {
            EcuDefinitionParser.parse(it, "2F12785206", LearningReader.ALL_TABLE_NAMES)
        }
        assertNotNull(romDef)
        assertEquals("SIM00001", romDef!!.calId)
        assertEquals("2006 USDM Simulator 2.5T 5MT", romDef.description)

        val r = LearningReader(s, s.supportedParams(), romDef) { 0 }.read()
        assertEquals("1.000", r.vehicleInfo.toMap()["IAM"])
        assertEquals(listOf("0.00 - 7.99", "8.00 - 22.99", "23.00 - 36.99", "37.00+"), r.afHeaders)
        assertEquals(listOf("#1", "2.34 %", "-1.17 %", "0.78 %", "3.91 %"), r.afRows.single())
        assertEquals(9, r.flkcRpm.size)
        assertEquals(8, r.flkcLoad.size)
        assertEquals(9, r.flkc.size)
        assertEquals(8, r.flkc[0].size)
        assertTrue(r.flkc.flatten().any { it < 0 })
        assertTrue(r.notes.toString(), r.notes.isEmpty())

        // Without an ECU definition the A/F values still come back, the knock table doesn't.
        val bare = LearningReader(s, s.supportedParams(), null) { 0 }.read()
        assertEquals(listOf("A", "B", "C", "D"), bare.afHeaders)
        assertTrue(bare.flkc.isEmpty())
    }
}

class BuiltInEcuDefsTest {
    private fun rom(ecuId: String) = File("src/main/assets/ecu_defs_combined.xml").inputStream().use {
        EcuDefinitionParser.parse(it, ecuId, LearningReader.ALL_TABLE_NAMES)
    }

    @Test fun addedRomsResolveThroughTheirOwnBase() {
        for ((ecuId, calId) in listOf("8B32783107" to "AZ1N100M", "7452584007" to "AZ1G900C")) {
            val r = rom(ecuId)
            assertNotNull(ecuId, r)
            assertEquals(calId, r!!.calId)
            for (names in listOf(LearningReader.AF_TABLE_NAMES, LearningReader.FLKC_LOAD_TABLE_NAMES, LearningReader.FLKC_RPM_TABLE_NAMES)) {
                val t = r.table(names)
                assertNotNull("$calId $names", t)
                assertNotNull("$calId $names sizey", t!!["sizey"])
            }
        }
    }

    @Test fun az1n100mAxesMatchRomRaiderLayout() {
        // RomRaider on the car: 4 A/F ranges (3 breakpoints), 5 load columns (4), 7 RPM rows (6).
        val r = rom("8B32783107")!!
        val af = r.table(LearningReader.AF_TABLE_NAMES)!!
        val load = r.table(LearningReader.FLKC_LOAD_TABLE_NAMES)!!
        val rpm = r.table(LearningReader.FLKC_RPM_TABLE_NAMES)!!
        println("AF $af\nLOAD $load\nRPM $rpm")
        assertEquals("3", af["sizey"])
        assertEquals("4", load["sizey"])
        assertEquals("6", rpm["sizey"])
        assertEquals(
            listOf("0.00 - 5.59", "5.60 - 9.99", "10.00 - 39.99", "40.00+"),
            LearningReader.formatRanges(listOf(5.6, 10.0, 40.0), "%.2f"),
        )
        assertEquals(
            listOf("0 - 2399", "2400 - 3399", "3400 - 5399", "5400 - 9999", "10000 - 10999", "11000 - 11999", "12000+"),
            LearningReader.formatRpmRanges(listOf(2400.0, 3400.0, 5400.0, 10000.0, 11000.0, 12000.0)),
        )
    }

    @Test fun originalRomsStillResolve() {
        val r = rom("1B14400305")
        assertNotNull(r)
        assertNotNull(r!!.table(LearningReader.FLKC_RPM_TABLE_NAMES))
    }
}

class BuiltInDefinitionTest {
    @Test fun parsesBundledRomRaiderDefinition() {
        val def = File("src/main/assets/logger_STD_EN_v370.xml").inputStream().use { LoggerDefinitionParser.parse(it) }
        val ssm = def.protocol("SSM")!!
        assertEquals("370", def.version?.filter { it.isDigit() }?.takeLast(3))
        assertTrue(ssm.params.size > 500)
        // 590 dtcode lines in the file, but one protocol section repeats some; SSM has 589.
        assertEquals(589, ssm.dtcs.size)
        assertEquals("D1", ssm.dtcs.first().id)
        assertTrue(ssm.transport("iso9141")!!.modules.first { it.id == "ecu" }.fastPoll)
    }
}
