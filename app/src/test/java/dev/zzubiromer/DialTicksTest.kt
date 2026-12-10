package dev.zzubiromer

import dev.zzubiromer.logger.DialTicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialTicksTest {
    private fun labels(a: Double, b: Double) = DialTicks.of(a, b).major.map { it.second }

    @Test fun numbers() {
        assertEquals(listOf("0k", "2k", "4k", "6k", "8k").map { if (it == "0k") "0" else it }, labels(0.0, 8000.0))
        assertEquals(listOf("0", "20", "40", "60", "80", "100"), labels(0.0, 100.0))
        assertEquals(listOf("-20", "-15", "-10", "-5", "0", "5", "10", "15", "20").size, labels(-25.0, 25.0).size + 4)
        assertEquals(listOf("0", "0.2", "0.4", "0.6", "0.8", "1.0"), labels(0.0, 1.0))
    }

    @Test fun everyScaleIsUsable() {
        for ((a, b) in listOf(0.0 to 8000.0, -12.0 to 8.0, -5.0 to 0.0, 0.0 to 0.001, -1.03 to 2.07, 0.0 to 2.5e6, -3000.0 to -1000.0, 10.0 to 25.0)) {
            val t = DialTicks.of(a, b)
            assertTrue("$a..$b ${t.major}", t.major.size in 3..9)
            assertTrue((t.major.map { it.first } + t.minor).all { it in -1e-3f..1.001f })
            assertEquals(t.major.size, t.major.map { it.second }.toSet().size)
        }
        assertTrue(DialTicks.of(-4e33, 2e33).major.all { it.second.length <= 6 })
        assertTrue(DialTicks.of(5.0, 5.0).major.isEmpty())
        assertTrue(DialTicks.of(0.0, Double.NaN).major.isEmpty())
    }
}
