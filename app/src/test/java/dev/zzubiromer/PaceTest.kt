package dev.zzubiromer

import dev.zzubiromer.logger.Pace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceTest {
    @Test fun fastReadingsAreShownTwentyTimesASecond() {
        val pace = Pace(50)
        // 62 readings a second for 10 seconds.
        assertEquals(200, (0 until 10_000 step 16).count { pace.due(it.toLong()) })
    }

    @Test fun slowReadingsAreAllShown() {
        val pace = Pace(50)
        assertEquals(20, (0 until 20).count { pace.due(it * 120L) })
    }

    @Test fun noBurstAfterAPause() {
        val pace = Pace(50)
        assertTrue(pace.due(0))
        assertTrue(pace.due(5000))
        assertFalse(pace.due(5016))
        assertTrue(pace.due(5050))
    }
}
