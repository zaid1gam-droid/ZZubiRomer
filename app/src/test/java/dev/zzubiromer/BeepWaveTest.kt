package dev.zzubiromer

import dev.zzubiromer.logger.BeepWave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeepWaveTest {
    private val rate = 48000
    private fun BeepWave.piece() = ShortArray(rate / 100).also { fill(it) }
    private fun loud(s: ShortArray) = s.any { kotlin.math.abs(it.toInt()) > 10000 }

    @Test fun silentUntilTriggered() {
        val w = BeepWave(rate)
        repeat(100) { assertTrue(w.piece().all { it == 0.toShort() }) }
    }

    @Test fun soundsInTheVeryNextPiece() {
        val w = BeepWave(rate)
        repeat(7) { w.piece() }
        w.trigger()
        assertTrue(loud(w.piece()))
    }

    @Test fun oneSampleGivesOneWholeBeep() {
        val w = BeepWave(rate)
        w.trigger()
        val pieces = List(100) { loud(w.piece()) }
        assertEquals(BeepWave.BEEP_MS / 10, pieces.count { it })
        assertTrue(pieces.drop(BeepWave.BEEP_MS / 10).none { it })
    }

    @Test fun repeatsWhileTheAlarmLastsThenStops() {
        val w = BeepWave(rate)
        val on = List(90) { w.trigger(); loud(w.piece()) } // 0.9 s = 3 beeps
        assertEquals(3 * BeepWave.BEEP_MS / 10, on.count { it })
        val after = List(100) { loud(w.piece()) }
        // At most the one beep already asked for, then silence.
        assertTrue(after.count { it } <= BeepWave.BEEP_MS / 10)
        assertTrue(after.drop(40).none { it })
    }
}
