package dev.zzubiromer

import dev.zzubiromer.logger.Redline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedlineTest {
    @Test fun knockGoingNegativeWarns() {
        assertTrue(Redline.warn("Feedback Knock Correction (4-byte)*", -1.41, null))
        assertTrue(Redline.warn("Fine Learning Knock Correction*", -0.35, 10.0))
        assertFalse(Redline.warn("Feedback Knock Correction (4-byte)*", 0.0, null))
        assertFalse(Redline.warn("Feedback Knock Correction (4-byte)*", -0.0, null))
        // Other parameters don't warn just for being negative.
        assertFalse(Redline.warn("Ignition Total Timing", -2.0, 60.0))
        // A knock parameter still warns past its redline too.
        assertTrue(Redline.warn("Knock Correction Advance", 9.0, 8.0))
    }

    @Test fun overAndFraction() {
        assertTrue(Redline.isOver(7200.0, 7200.0))
        assertFalse(Redline.isOver(7199.0, 7200.0))
        assertFalse(Redline.isOver(Double.NaN, 7200.0))
        assertFalse(Redline.isOver(9000.0, null))
        assertEquals(0.5f, Redline.fraction(4000.0, 0.0, 8000.0), 1e-6f)
        assertEquals(1f, Redline.fraction(9000.0, 0.0, 8000.0), 1e-6f)
        assertEquals(0f, Redline.fraction(-5.0, 0.0, 8000.0), 1e-6f)
        assertEquals("P8|rpm", Redline.key("P8", "rpm"))
    }
}
