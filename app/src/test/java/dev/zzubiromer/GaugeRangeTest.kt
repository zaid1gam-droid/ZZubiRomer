package dev.zzubiromer

import dev.zzubiromer.core.LoggerDefinitionParser
import dev.zzubiromer.logger.GaugeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GaugeRangeTest {
    @Test fun definitionsScaleIsKept() = assertEquals(-12.0 to 8.0, GaugeRange.of("Knock", "degrees", -12.0, 8.0, null))

    @Test fun usualScales() {
        assertEquals(0.0 to 8000.0, GaugeRange.of("Engine Speed", "rpm", null, null, null))
        assertEquals(0.0 to 100.0, GaugeRange.of("Throttle Opening Angle", "%", null, null, null))
        assertEquals(-25.0 to 25.0, GaugeRange.of("A/F Learning #1 A (Stored)*", "%", null, null, null))
        assertEquals(-20.0 to 20.0, GaugeRange.of("Boost Error*", "psi", null, null, null))
        assertEquals(-15.0 to 30.0, GaugeRange.of("Target Boost (4-byte)*", "psi relative sea level", null, null, null))
    }

    @Test fun scalesSetByTheUser() {
        assertEquals(-12.5 to 8.0, GaugeRange.parse("-12.5", "8"))
        assertEquals(-30.0 to -5.0, GaugeRange.parse("-30", "-5"))
        for ((a, b) in listOf("5" to "5", "8" to "-8", "" to "5", "1" to "", "x" to "2")) assertEquals(null, GaugeRange.parse(a, b))
        assertEquals(-12.5 to 8.0, GaugeRange.decode(GaugeRange.encode(-12.5 to 8.0)))
        assertEquals(null, GaugeRange.decode("rubbish"))
    }

    @Test fun growsToFit() {
        val t = dev.zzubiromer.logger.Telemetry()
        for (v in listOf(-31.0, 5.0, 8400.0)) t.add("k", 0, v)
        assertEquals(-50.0 to 10000.0, GaugeRange.of("Engine Speed", "rpm", null, null, t.range("k")))
        assertEquals(250.0, GaugeRange.niceUp(204.0), 1e-9)
        assertEquals(20.0, GaugeRange.niceUp(20.0), 1e-9)
    }

    /** Every parameter in the bundled definition gets a usable scale in all its units. */
    @Test fun everyParameterHasAScale() {
        val f = listOf("src/main/assets", "app/src/main/assets").map { File(it, "logger_STD_EN_v370.xml") }.first { it.exists() }
        val params = f.inputStream().use { LoggerDefinitionParser.parse(it) }.protocol("SSM")!!.params
        for (p in params) for (c in p.conversions) {
            val (lo, hi) = GaugeRange.of(p.name, c.units, c.gaugeMin, c.gaugeMax, null)
            assertTrue("${p.name} ${c.units}", hi > lo)
        }
    }
}
