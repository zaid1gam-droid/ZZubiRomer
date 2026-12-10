package dev.zzubiromer

import dev.zzubiromer.logger.IgnitionWatch
import dev.zzubiromer.logger.IgnitionWatch.Event.OFF
import dev.zzubiromer.logger.IgnitionWatch.Event.ON
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IgnitionWatchTest {
    private val w = IgnitionWatch()

    /** The shape of the 2026-11-29 15:38:27 recording: 0 rpm for 2 s, a gap, then cranking. */
    @Test fun engineStopAndRestart() {
        assertNull(w.update(0, 780.0, null))
        assertNull(w.update(5943, 0.0, null))
        assertNull(w.update(6900, 0.0, null))
        assertEquals(OFF, w.update(6943, 0.0, null))
        assertNull(w.update(7947, 0.0, null))
        assertEquals(ON, w.update(9271, 178.0, null))
        assertNull(w.update(9300, 328.0, null))
    }

    @Test fun ignitionOnWithoutStartingIsNotOff() {
        for (t in 0L..60_000L step 500) assertNull(w.update(t, 0.0, true))
    }

    @Test fun ignitionSwitchWithoutTheEngineEverRunning() {
        w.update(0, 0.0, true)
        assertNull(w.update(100, 0.0, false))
        assertEquals(OFF, w.update(1100, 0.0, false))
        assertNull(w.update(1200, 0.0, false))
        assertEquals(ON, w.update(1300, 0.0, true))
        assertNull(w.update(5000, 0.0, true)) // ignition on, engine not started yet
    }

    @Test fun switchThatNeverReadsOnIsIgnored() {
        for (t in 0L..60_000L step 500) assertNull(w.update(t, 0.0, false))
    }

    @Test fun runningEngineOverrulesTheSwitch() {
        w.update(0, 800.0, true)
        for (t in 100L..60_000L step 500) assertNull(w.update(t, 800.0, false))
    }

    @Test fun stallWithIgnitionOnNeedsTheEngineToTurnAgain() {
        w.update(0, 800.0, true)
        w.update(100, 0.0, true)
        assertEquals(OFF, w.update(1100, 0.0, true))
        assertNull(w.update(1200, 0.0, true))
        assertEquals(ON, w.update(1300, 200.0, true))
    }

    @Test fun aBriefZeroIsIgnored() {
        w.update(0, 800.0, null)
        w.update(100, 0.0, null)
        assertNull(w.update(900, 700.0, null))
        assertNull(w.update(1000, 0.0, null))
        assertNull(w.update(1900, 0.0, null))
    }

    @Test fun missingValuesDoNothing() {
        w.update(0, 800.0, true)
        for (t in 100L..60_000L step 500) assertNull(w.update(t, null, null))
    }
}
