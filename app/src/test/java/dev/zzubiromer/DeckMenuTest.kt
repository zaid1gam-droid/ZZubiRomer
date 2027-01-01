package dev.zzubiromer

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
