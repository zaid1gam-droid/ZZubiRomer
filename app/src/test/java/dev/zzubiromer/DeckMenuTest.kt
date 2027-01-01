package dev.zzubiromer

import dev.zzubiromer.logger.BoostSource
import dev.zzubiromer.logger.DeckPage
import dev.zzubiromer.logger.LogFile
import dev.zzubiromer.logger.LogSummary
import dev.zzubiromer.logger.ParkedWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckMenuTest {
    @Test fun parkedNeedsAWhileAtZeroAndFreshReadings() {
        val w = ParkedWatch()
        assertFalse(w.parked(0, false))
        for (t in 0L..1400 step 100) w.update(t, 0.0)
        assertFalse("too soon", w.parked(1400, false))
        w.update(1500, 0.0)
        assertTrue(w.parked(1500, false))
        assertTrue("one late reading", w.parked(4400, false))
        assertFalse("no speed any more", w.parked(4600, false))
        assertTrue("reading codes", w.parked(4600, true))
        assertTrue("just after the codes", w.parked(7000, false))
        assertFalse("no reading came after them", w.parked(7700, false))
        assertFalse("far too long", w.parked(22_000, true))
        w.update(30_000, null)
        assertFalse("not read isn't zero", w.parked(30_000, false))
    }

    @Test fun movingEndsItAtOnce() {
        val w = ParkedWatch()
        for (t in 0L..3000 step 100) w.update(t, 0.0)
        assertTrue(w.parked(3000, true))
        w.update(3100, 1.0)
        assertFalse(w.parked(3100, true))
        w.update(3200, 0.0)
        assertFalse(w.parked(3200, true))
        w.update(4700, 0.0)
        assertTrue(w.parked(4700, false))
        w.reset()
        assertFalse(w.parked(4700, true))
    }

    @Test fun puttingAGaugeInAPlace() {
        assertEquals(listOf("a", "x", "c", "", "", ""), DeckPage.put(listOf("a", "b", "c"), 1, "x"))
        assertEquals("swaps", listOf("c", "b", "a", "", "", ""), DeckPage.put(listOf("a", "b", "c"), 0, "c"))
        assertEquals("same place", listOf("a", "b", "", "", "", ""), DeckPage.put(listOf("a", "b"), 0, "a"))
        assertEquals(listOf("a", "b", "", "", "", "x"), DeckPage.put(listOf("a", "b"), 5, "x"))
    }

    @Test fun boostPrefersTheReadingWithoutALimit() {
        val both = mapOf("E113" to (22.4 to "psi relative"), "P25" to (18.43 to "psi"))
        val b = BoostSource(setOf("P25", "E51", "E113"))
        assertEquals("until it answers", listOf("E113", "P25"), b.needs())
        assertEquals("refused over CAN", 18.43, b.psi(101.0) { id -> both[id]?.takeIf { id == "P25" } }, 0.001)
        assertEquals(listOf("E113", "P25"), b.needs())
        assertEquals(22.4, b.psi(Double.NaN, both::get), 0.001)
        assertEquals("then alone", listOf("E113"), b.needs())

        val old = BoostSource(setOf("P25", "E20"))
        assertEquals("absolute, less 101 kPa", 22.0, old.psi(101.0) { if (it == "E20") 36.6488 to "psi absolute" else 18.43 to "psi" }, 0.01)
        assertEquals("no air pressure", 18.43, BoostSource(setOf("E20")).psi(Double.NaN) { if (it == "E20") 36.6 to "psi absolute" else 18.43 to "psi" }, 0.001)
        assertEquals(listOf("P25"), BoostSource(setOf("P25")).needs())
        assertTrue(BoostSource(emptySet()).psi(101.0) { null }.isNaN())
    }

    @Test fun logsPreferItToo() {
        val f = LogFile.parse(
            "x.csv", "Time (msec),Boost Error* (psi),Manifold Relative Pressure (psi),Manifold Relative Pressure (4-byte)* (psi relative)\n0,30,1,1\n100,30,18.43,22.1\n",
        )
        assertEquals("Highest boost" to "22.10 psi relative", LogSummary.of(f)[1])
        assertEquals(2, f.suggested(1).single())
    }

    @Test fun summaryOfALog() {
        val f = LogFile.parse(
            "x.csv",
            "Time (msec),Engine Speed (rpm),Manifold Relative Pressure (psi),Innovate Wideband AFR (AFR Gasoline),Feedback Knock Correction (1-byte)** (degrees),Coolant Temperature (C)\n" +
                "0,800,-9.5,,0,88\n30000,6512,21.84,11.02,-1.41,90\n65000,900,-9.1,14.7,0,90\n",
        )
        assertEquals(
            listOf(
                "Length" to "1:05, 3 rows", "Highest rpm" to "6512 rpm", "Highest boost" to "21.84 psi",
                "Richest A/F ratio" to "11.02 AFR Gasoline", "Lowest knock correction" to "-1.41 degrees",
            ),
            LogSummary.of(f),
        )
    }
}
