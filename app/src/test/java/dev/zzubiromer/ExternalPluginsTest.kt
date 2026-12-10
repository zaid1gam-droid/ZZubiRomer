package dev.zzubiromer

import dev.zzubiromer.logger.external.ExternalDecoder
import dev.zzubiromer.logger.external.ExternalPlugins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class ExternalPluginsTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** Feeds [data] and returns the last value of each key, and what the decoder sent back. */
    private fun run(d: ExternalDecoder, data: ByteArray): Pair<Map<String, Double>, List<ByteArray>> {
        val got = LinkedHashMap<String, Double>()
        val sent = ArrayList<ByteArray>()
        d.emit = { k, v -> got[k] = v }
        data.forEach { b -> d.push(b)?.let(sent::add) }
        return got to sent
    }

    private fun convert(pluginId: String, key: String, x: Double, unit: Int = 0): Double {
        val p = ExternalPlugins.plugin(pluginId)!!
        val s = p.sensors.first { p.key(it) == key }
        return s.conversions[unit].evaluate(x)
    }

    @Test fun everyPluginFromRomRaidersMenuIsListed() {
        val names = ExternalPlugins.all.map { it.name }
        listOf(
            "AEM UEGO AFR [9600 baud]", "AEM X-Wifi Controller", "AEM UEGO Lambda [19200]", "APSX D1|D2 WBO2",
            "ECOTRONS Accurate Lambda Meter", "14Point7 NAW_7S UEGO", "Innovate Wideband AFR", "MRF Stealth Gauge",
            "Phidget InterfaceKit", "PLX SM-AFR", "Tech Edge (Format 2.0)", "TXS Tuner Logger", "TXS UTEC Logger", "Zeitronix ZT-2",
        ).forEach { assertTrue(it, it in names) }
        assertEquals(23, ExternalPlugins.plugin("PLX")!!.sensors.size)
        // Every conversion parses, and ids are unique.
        ExternalPlugins.sensors.forEach { s -> s.conversions.forEach { assertNotNull("${s.name} ${it.units}", it.expr) } }
        assertEquals(ExternalPlugins.sensors.size, ExternalPlugins.sensors.map { it.id }.toSet().size)
    }

    @Test fun innovateLc1PacketGivesAfr() {
        // Header for 2 words, then status 000 with AF 147, then lambda 500 (lambda 1.00).
        val (got, _) = run(ExternalPlugins.InnovateDecoder(), bytes(0x13, 0xB2, 0x82, 0x43, 0x13, 0x03, 0x74))
        assertEquals(14.7, got["AFR"]!!, 1e-9)
        assertEquals(1.0, convert("INNOVATE", "AFR", 14.7, unit = 1), 1e-9)
        // Rich: lambda 0.80 (raw 300) is AFR 11.76.
        val (rich, _) = run(ExternalPlugins.InnovateDecoder(), bytes(0xB2, 0x82, 0x43, 0x13, 0x02, 0x2C))
        assertEquals(11.76, rich["AFR"]!!, 1e-9)
    }

    @Test fun innovateWarmingUpGivesNothingAndErrorsAreNegative() {
        // Status 100 (warming up).
        val (warm, _) = run(ExternalPlugins.InnovateDecoder(), bytes(0xB2, 0x82, 0x53, 0x13, 0x03, 0x74))
        assertTrue(warm.isEmpty())
        // Status 110 (error), code 5.
        val notes = ArrayList<String>()
        val d = ExternalPlugins.InnovateDecoder().also { it.note = { m -> notes += m } }
        val (err, _) = run(d, bytes(0xB2, 0x82, 0x5B, 0x13, 0x00, 0x05))
        assertEquals(-5.0, err["AFR"]!!, 0.0)
        assertEquals(1, notes.size)
    }

    @Test fun innovateSaysWhatItIsDoing() {
        val said = ArrayList<String?>()
        val d = ExternalPlugins.InnovateDecoder().also { it.says = { s -> said += s } }
        // Status 011 (needs free-air calibration), then 001 (O2 20.9 %), then a normal reading.
        run(d, bytes(0xB2, 0x82, 0x4F, 0x13, 0x03, 0x74) + bytes(0xB2, 0x82, 0x47, 0x13, 0x01, 0x51) + bytes(0xB2, 0x82, 0x43, 0x13, 0x03, 0x74))
        assertEquals(listOf("Needs free-air calibration", "In free air: O2 20.9 %, no AFR", null), said)
        assertEquals("Error code 2 (see the controller's manual)", ExternalPlugins.InnovateDecoder.statusText(6, 2))
    }

    @Test fun plxPacketGivesWidebandAndBoost() {
        // Wideband raw 255 = AFR (255/2.55+100)/10 = 20.0; boost raw 227 = 9.99 psi.
        val (got, _) = run(
            ExternalPlugins.PlxDecoder(),
            bytes(0x80, 0x00, 0x00, 0x00, 0x03, 0x3F, 0x00, 0x04, 0x00, 0x03, 0x23, 0x40),
        )
        assertEquals(255.0, got["WIDEBAND"]!!, 0.0)
        assertEquals(227.0, got["BOOST"]!!, 0.0)
        assertEquals(20.0, convert("PLX", "WIDEBAND", 255.0), 1e-9)
        assertEquals(9.987, convert("PLX", "BOOST", 227.0), 1e-3)
    }

    @Test fun techEdgeFrameWithGoodChecksum() {
        val f = ByteArray(28)
        f[0] = 0x5A; f[1] = 0xA5.toByte(); f[2] = 7
        f[5] = 0x10; f[6] = 0x00 // wideband 4096 = lambda 1.0
        f[9] = 0x20; f[10] = 0x00 // user 1: 8192 counts
        var sum = 0
        for (i in 0 until 27) sum += f[i]
        f[27] = sum.inv().toByte()
        val (got, _) = run(ExternalPlugins.TechEdgeDecoder(), bytes(0x00, 0x5A) + f.copyOfRange(1, 28))
        assertEquals(4096.0, got["WIDEBAND"]!!, 0.0)
        assertEquals(1.0, convert("TE", "WIDEBAND", 4096.0), 1e-9)
        assertEquals(5.0, convert("TE", "USER1", got["USER1"]!!), 0.01)
        // A bad checksum is ignored.
        f[27] = (f[27] + 1).toByte()
        assertTrue(run(ExternalPlugins.TechEdgeDecoder(), f).first.isEmpty())
    }

    @Test fun zt2FrameIsLittleEndianWithSignedMap() {
        val f = bytes(0x00, 0x01, 0x02, 147, 0x2C, 0x01, 0xE8, 0x03, 0x32, 0x80, 50, 3, 0, 0)
        val (got, _) = run(ExternalPlugins.Zt2Decoder(), f)
        assertEquals(147.0, got["WIDEBAND"]!!, 0.0)
        assertEquals(14.7, convert("ZT2", "WIDEBAND", 147.0), 1e-9)
        assertEquals(300.0, got["EGT"]!!, 0.0)
        assertEquals(1000.0, got["RPM"]!!, 0.0)
        assertEquals(-50.0, got["MAP"]!!, 0.0)
        assertEquals(50.0, got["TPS"]!!, 0.0)
    }

    @Test fun aemLinesAndMrfFields() {
        val (aem, _) = run(ExternalPlugins.plugin("AEM2")!!.decoder(), "1.000\tReady\tNo-errors\r".toByteArray())
        assertEquals(1.0, aem["LAMBDA"]!!, 0.0)
        val (mrf, _) = run(ExternalPlugins.plugin("MRF")!!.decoder(), "190,1400,12.5,60,11.8,43,95\n".toByteArray())
        assertEquals(190.0, mrf["OIL_TEMP"]!!, 0.0)
        assertEquals(11.8, mrf["AFR"]!!, 0.0)
        assertEquals(95.0, mrf["MANIFOLD_TEMP"]!!, 0.0)
    }

    @Test fun nawIsAskedAgainAfterEachReply() {
        val reply = ByteBuffer.allocate(9).putFloat(0f).putFloat(100f).put(15).array()
        val (got, sent) = run(ExternalPlugins.NawDecoder(), reply)
        val ip = 100.0
        assertEquals(0.00003453 * ip * ip - 0.00159 * ip + 0.6368, got["LAMBDA"]!!, 1e-6)
        assertEquals(listOf(7), sent.single().map { it.toInt() })
    }

    @Test fun ecotronsConnectsThenStartsThenReads() {
        val d = ExternalPlugins.EcotronsDecoder()
        fun packet(vararg body: Int): ByteArray {
            val p = bytes(0x80, 0x8F, 0xEA, body.size, *body)
            var sum = 0
            p.forEach { sum += it }
            return p + sum.toByte()
        }
        val (_, sent) = run(d, packet(0xE5, 0x01))
        assertEquals(ExternalPlugins.EcotronsDecoder.START.toList(), sent.single().toList())
        // Lambda 1 = 1.000 (0x03E8), lambda 2 = 0.850, rpm 3000 (75 * 40).
        val (got, _) = run(d, packet(0xE5, 0x0D, 0x03, 0xE8, 0x03, 0x52, 0x00, 75, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0xFF, 0, 0))
        assertEquals(1.0, got["AFR1"]!!, 1e-9)
        assertEquals(0.85, got["AFR2"]!!, 1e-9)
        assertEquals(3000.0, got["RPM"]!!, 0.0)
        assertEquals(-0.001, got["O21"]!!, 1e-9)
    }

    @Test fun txsSendsTheLoggerNumberAfterEachLine() {
        val d = ExternalPlugins.plugin("TXSU")!!.decoder()
        val (got, sent) = run(d, "3000 7.5 2.10 45 60 0 x 25.5 80 28.0 5.00 x 2.20 12.1\r\n".toByteArray())
        assertEquals(3000.0, got["RPM"]!!, 0.0)
        assertEquals(7.5, got["BOOST"]!!, 0.0)
        assertEquals(12.1, got["AFR"]!!, 0.0)
        assertEquals("1", String(sent.single()))
    }
}
