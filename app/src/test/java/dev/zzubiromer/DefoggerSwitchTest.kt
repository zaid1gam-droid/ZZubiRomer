package dev.zzubiromer

import dev.zzubiromer.logger.DefoggerSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefoggerSwitchTest {
    @Test
    fun startsOnSwitchOnAndStopsOnSwitchOff() {
        val d = DefoggerSwitch()
        assertNull(d.update(false))
        assertNull(d.update(false))
        assertNull(d.update(true))          // one reading isn't enough
        assertEquals(true, d.update(true))  // start
        assertNull(d.update(true))
        assertNull(d.update(false))
        assertEquals(false, d.update(false)) // stop
        assertNull(d.update(false))
    }

    @Test
    fun ignoresGlitchesAndMissingReadings() {
        val d = DefoggerSwitch()
        assertNull(d.update(true))
        assertNull(d.update(false))  // glitch: back to off
        assertNull(d.update(null))
        assertNull(d.update(true))
        assertNull(d.update(null))   // no reading doesn't break the count
        assertEquals(true, d.update(true))
    }

    @Test
    fun alreadyOnStartsAndResetForgets() {
        val d = DefoggerSwitch()
        d.update(true)
        assertEquals(true, d.update(true))
        d.reset()
        d.update(true)
        assertEquals(true, d.update(true))
    }
}
