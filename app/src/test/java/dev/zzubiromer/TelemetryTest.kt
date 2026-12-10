package dev.zzubiromer

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.logger.Alarm
import dev.zzubiromer.logger.MinMax
import dev.zzubiromer.logger.Scale
import dev.zzubiromer.logger.Series
import dev.zzubiromer.logger.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryTest {
    /** Offline, the graphs show the end of the last session. */
    @Test fun knowsWhenItsLastSampleWas() {
        val t = Telemetry()
        assertEquals(null, t.lastTime())
        t.add("a", 100, 1.0); t.add("b", 250, 2.0); t.add("a", 200, 3.0)
        assertEquals(250L, t.lastTime())
        for (i in 0..20_000) t.add("a", 300L + i, 0.0) // more than the ring holds
        assertEquals(20_300L, t.lastTime())
        t.reset()
        assertEquals(null, t.lastTime())
    }

    @Test fun alarmAboveAndBelow() {
        val below = Alarm(true, false, -2.0, true)
        assertTrue(below.triggered(-2.1))
        assertFalse(below.triggered(-2.0))
        assertFalse(below.triggered(0.0))
        val above = Alarm(true, true, 100.0, true)
        assertTrue(above.triggered(100.5))
        assertFalse(above.triggered(100.0))
        assertFalse(above.triggered(Double.NaN))
        assertFalse(above.copy(enabled = false).triggered(200.0))
        assertFalse(below.triggered(Double.NaN))
    }

    @Test fun alarmSavesAndParses() {
        val a = Alarm(true, false, -2.5, false)
        assertEquals(a, Alarm.decode(a.encode()))
        assertNull(Alarm.decode("rubbish"))
        assertNull(Alarm.decode("true|true|NaN|true"))
        assertEquals(-2.0, Alarm.parseThreshold("-2")!!, 0.0)
        assertEquals(-2.5, Alarm.parseThreshold(" −2,5 ")!!, 0.0)
        assertEquals(0.5, Alarm.parseThreshold(".5")!!, 0.0)
        for (bad in listOf("", "-", "NaN", "1e400", "abc", "1.2.3")) assertNull(bad, Alarm.parseThreshold(bad))
    }

    @Test fun minMaxIgnoresMissingValuesAndResets() {
        val t = Telemetry()
        listOf(3.0, Double.NaN, -1.0, 7.0).forEachIndexed { i, v -> t.add("k", i.toLong(), v) }
        assertEquals(MinMax(-1.0, 7.0), t.range("k"))
        assertNull(t.range("other units"))
        t.reset()
        assertNull(t.range("k"))
        assertNull(t.series("k"))
    }

    @Test fun alarmGoesOffOnceAndIsHeldBriefly() {
        val t = Telemetry()
        val a = Alarm(true, false, -2.0, true)
        assertFalse(t.checkAlarm("k", 0, a, 0.0))
        assertTrue(t.checkAlarm("k", 10, a, -3.0))
        assertFalse(t.checkAlarm("k", 500, a, -3.0)) // still the same alarm
        assertTrue(t.alarmShowing("k", 1400))
        assertFalse(t.alarmShowing("k", 1500))
        assertTrue(t.checkAlarm("k", 2000, a, -3.0))
        t.clearAlarm("k")
        assertFalse(t.alarmShowing("k", 2001))
    }

    @Test fun ringKeepsTheNewestSamples() {
        val s = Series(capacity = 1000)
        for (i in 0 until 2500) s.add(i.toLong(), i.toDouble())
        val p = s.points(0, 5000, 1)
        assertEquals(1000, p.size)
        assertEquals(1500L, p.times[0])
        assertEquals(2499f, p.values[p.size - 1], 0f)
        val copy = s.copy()
        s.add(2500, 1.0)
        assertEquals(2499f, copy.valueBefore(2600), 0f)
    }

    @Test fun thinningNeverLosesASpike() {
        val s = Series()
        for (i in 0 until 10000) s.add(i * 10L, if (i == 5003) -8.0 else 0.0)
        val p = s.points(0, 100_000, 400)
        assertTrue("${p.size}", p.size < 600)
        assertTrue((0 until p.size).any { p.values[it] == -8f })
    }

    @Test fun pausesAndMissingValuesBreakTheLine() {
        val s = Series()
        s.add(0, 1.0); s.add(100, 2.0); s.add(9000, 3.0); s.add(9100, Double.NaN); s.add(9200, 4.0)
        val p = s.points(0, 10000, 10)
        assertEquals(listOf("1.0", "2.0", "NaN", "3.0", "NaN", "4.0"), (0 until p.size).map { p.values[it].toString() })
        assertTrue(s.valueBefore(5000).isNaN())
    }

    @Test fun scaleIsReadable() {
        val s = Scale.around(0.0, 5.4)
        assertEquals(0.0, s.min, 0.0)
        assertEquals(6.0, s.max, 1e-9)
        for ((lo, hi) in listOf(-3.2 to 1.1, 842.0 to 842.0, 0.0 to 0.0, -0.35 to -0.35, 0.0 to 8000.0)) {
            val x = Scale.around(lo, hi)
            assertTrue(x.min <= lo && x.max >= hi && x.max > x.min)
            assertTrue("${x.ticks}", x.ticks.size in 2..8)
        }
    }

    @Test fun noNegativeZero() {
        val c = Conversion("degrees", "x", "0.00", null, false, null, null, emptyMap())
        assertEquals("0.00", c.format(-0.001))
        assertEquals("-0.35", c.format(-0.35))
    }
}
