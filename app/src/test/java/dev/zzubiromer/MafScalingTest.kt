package dev.zzubiromer

import dev.zzubiromer.logger.LogFile
import dev.zzubiromer.logger.MafScaling
import dev.zzubiromer.logger.MafScaling.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MafScalingTest {
    /** A row every 50 ms: [row] gives (volts, airflow, correction, learning, status, coolant, throttle, commanded, wideband) at a time in s. */
    private fun log(seconds: Double, row: (Double) -> List<Double>): LogFile {
        val sb = StringBuilder("Time (msec),Mass Airflow Sensor Voltage (V),Mass Airflow (g/s),A/F Correction #1 (%),A/F Learning #1 (%),CL/OL Fueling* (status),Coolant Temperature (C),Throttle Opening Angle (%),Final Fueling Base (4-byte)* (estimated AFR),Innovate Wideband AFR (AFR Gasoline)\r\n")
        var t = 0.0
        while (t <= seconds) {
            sb.append((t * 1000).toLong()).append(',').append(row(t).joinToString(",") { if (it.isNaN()) "" else it.toString() }).append("\r\n")
            t += 0.05
        }
        return LogFile.parse("test.csv", sb.toString())
    }

    @Test fun closedLoopAddsCorrectionAndLearning() {
        val f = log(20.0) { listOf(2.0, 12.0, 3.0, 1.0, 8.0, 90.0, 10.0, 14.7, 14.7) }
        val r = MafScaling.points(listOf(f), Mode.CLOSED, MafScaling.Filters())
        assertTrue(r.points.size > 300)
        assertEquals(4.0, r.points.map { it.percent }.average(), 1e-9)
        assertTrue(r.missing.isEmpty())
    }

    @Test fun leavesOutColdEngineThrottleMovesAndChangingAirflow() {
        val f = log(20.0) { t ->
            when {
                t < 5 -> listOf(2.0, 12.0, 3.0, 1.0, 8.0, 40.0, 10.0, 14.7, 14.7)              // cold
                t < 10 -> listOf(2.0, 12.0 + (t - 5) * 8, 9.0, 1.0, 8.0, 90.0, 10.0, 14.7, 14.7)     // airflow climbing fast
                t < 11 -> listOf(2.0, 12.0, 9.0, 1.0, 8.0, 90.0, 10.0 + (t - 10) * 20, 14.7, 14.7) // throttle moving
                t < 12.5 -> listOf(2.0, 12.0, 9.0, 1.0, 8.0, 90.0, 30.0, 14.7, 14.7)           // settling
                else -> listOf(2.0, 12.0, 3.0, 1.0, 8.0, 90.0, 30.0, 14.7, 14.7)
            }
        }
        val r = MafScaling.points(listOf(f), Mode.CLOSED, MafScaling.Filters())
        assertTrue(r.points.isNotEmpty())
        assertTrue(r.points.all { it.percent == 4.0 })
    }

    @Test fun openLoopComparesTheWidebandWithTheCommandedMixture() {
        // Commanded 11.0, the wideband reads 5 % leaner; learning +1 %.
        val f = log(10.0) { t ->
            if (t < 2) listOf(2.0, 12.0, 0.0, 1.0, 8.0, 90.0, 10.0, 14.7, 14.7)
            else listOf(3.5, 90.0, 0.0, 1.0, 10.0, 90.0, 100.0, 11.0, 11.55)
        }
        val r = MafScaling.points(listOf(f), Mode.OPEN, MafScaling.Filters())
        assertTrue(r.points.size > 100)
        assertTrue(r.points.all { it.open })
        assertEquals(6.0, r.points.map { it.percent }.average(), 1e-6)
        // The first second of open loop is left out.
        val all = MafScaling.points(listOf(f), Mode.OPEN, MafScaling.Filters(openSettleSeconds = 0.0)).points.size
        assertEquals(20.0, (all - r.points.size).toDouble(), 1.0)
    }

    @Test fun openLoopLeavesOutLiftingOff() {
        // A pull, then a lift: still open loop, the wideband way off the commanded mixture.
        val f = log(10.0) { t ->
            if (t < 6) listOf(3.5, 90.0, 0.0, 0.0, 10.0, 90.0, 100.0, 11.0, 11.0)
            else listOf(1.6, 9.0, 0.0, 0.0, 10.0, 90.0, 0.0, 14.0, 11.5)
        }
        val r = MafScaling.points(listOf(f), Mode.OPEN, MafScaling.Filters())
        assertTrue(r.points.isNotEmpty())
        assertTrue(r.points.all { it.volts == 3.5 && it.percent == 0.0 })
    }

    @Test fun saysWhatsMissing() {
        val f = LogFile.parse("x", "Time (msec),Mass Airflow Sensor Voltage (V),Coolant Temperature (C)\r\n0,1.5,90\r\n")
        val r = MafScaling.points(listOf(f), Mode.BOTH, MafScaling.Filters())
        assertTrue(r.points.isEmpty())
        assertTrue(r.missing.containsAll(listOf("CL/OL Fueling", "A/F Learning #1", "A/F Correction #1", "Final Fueling Base", "a wideband")))
    }

    @Test fun binsAverageAtTheNearestVoltageAndChangeTheValue() {
        val volts = doubleArrayOf(1.0, 1.5, 2.0, 2.5)
        val now = doubleArrayOf(5.0, 8.0, 12.0, 20.0)
        val pts = List(30) { MafScaling.Point(1.98, 4.0, false) } + List(30) { MafScaling.Point(2.6, -2.0, false) } + List(3) { MafScaling.Point(1.0, 9.0, false) }
        val b = MafScaling.bins(pts, volts, now, minRows = 10, smooth = false, limit = null)
        assertNull(b[0].percent)            // only 3 readings
        assertEquals(5.0, b[0].new!!, 1e-9) // unchanged
        assertEquals(4.0, b[2].percent!!, 1e-9)
        assertEquals(12.48, b[2].new!!, 1e-9)
        assertEquals(-2.0, b[3].percent!!, 1e-9)
        assertTrue(b[2].changes)
        // Capped at 3 %, and smoothed with the neighbour: (4 + 4 - 2) / 3 = 2.
        assertEquals(3.0, MafScaling.bins(pts, volts, now, 10, smooth = false, limit = 3.0)[2].percent!!, 1e-9)
        assertEquals(2.0, MafScaling.bins(pts, volts, now, 10, smooth = true, limit = null)[2].percent!!, 1e-9)
    }

    @Test fun oddReadingsDontPullTheAverage() {
        val pts = List(18) { MafScaling.Point(2.0, 2.0, false) } + MafScaling.Point(2.0, 40.0, false) + MafScaling.Point(2.0, -40.0, false)
        assertEquals(2.0, MafScaling.bins(pts, doubleArrayOf(2.0), null, 10, false, null)[0].percent!!, 1e-9)
    }

    @Test fun findsWhereTheNewCurveStopsRising() {
        val bins = listOf(
            MafScaling.Bin(1.0, 0, null, 5.0, 5.0),
            MafScaling.Bin(1.1, 50, 30.0, 5.2, 6.76),
            MafScaling.Bin(1.2, 0, null, 5.4, 5.4),
        )
        assertEquals(listOf(1.2), MafScaling.notRising(bins))
    }
}
