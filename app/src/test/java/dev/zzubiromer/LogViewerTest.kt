package dev.zzubiromer

import dev.zzubiromer.logger.DynoCompare
import dev.zzubiromer.logger.DynoRun
import dev.zzubiromer.logger.LogFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogFileTest {
    private val log = """
        Time (msec),Engine Speed (rpm),Manifold Relative Pressure (psi),Feedback Knock Correction (degrees),"Note, quoted",Innovate Wideband AFR (AFR Gasoline),Defogger Switch
        0,850,-10.1,0,a,14.7,0
        100,3000,5.5,0,b,,1
        200,4000,18.2,-1.4,c,11.4,1
        300,4500,21.0,-1.4,d,11.3,1
        400,5000,21.4,-2.8,e,11.2,0
        500,5200,21.5,0,f,11.2,0
    """.trimIndent().replace("\n", "\r\n")

    @Test fun readsColumnsUnitsAndGaps() {
        val f = LogFile.parse("zzubiromerLog_x.csv", log)
        assertEquals(6, f.rows)
        assertEquals(6, f.channels.size)
        assertEquals("Engine Speed", f.channels[0].name)
        assertEquals("rpm", f.channels[0].units)
        assertEquals("Note, quoted", f.channels[3].name)
        assertTrue(f.channels[3].values.all { it.isNaN() })
        assertTrue(f.channels[4].values[1].isNaN())
        assertEquals(11.4, f.channels[4].values[2], 1e-9)
        assertEquals(1.0, f.channels[5].values[1], 1e-9)
        assertEquals(500.0, f.endMs, 1e-9)
    }

    @Test fun suggestsRpmBoostWidebandAndKnock() {
        val f = LogFile.parse("x", log)
        assertEquals(listOf(0, 1, 4, 2), f.suggested())
    }

    @Test fun findsEachNewKnock() {
        val f = LogFile.parse("x", log)
        assertEquals(2, f.nextKnock(-1))
        // Holding at -1.4 isn't a new knock; going to -2.8 is.
        assertEquals(4, f.nextKnock(2))
        assertNull(f.nextKnock(4))
    }

    @Test fun findsTheRowForATime() {
        val f = LogFile.parse("x", log)
        assertEquals(0, f.indexAt(-5.0))
        assertEquals(2, f.indexAt(250.0))
        assertEquals(5, f.indexAt(9999.0))
    }

    @Test fun refusesAFileThatIsntALog() {
        try { LogFile.parse("x", "RPM,kW\r\n3000,100\r\n"); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("first column"))
        }
    }

    @Test fun clock() {
        assertEquals("1:05.3", LogFile.clock(65_300.0))
        assertEquals("6:12", LogFile.clock(372_400.0, tenths = false))
    }
}

class DynoCompareTest {
    private fun sheet(started: String?, kwAt: (Double) -> Double, from: Int = 3050, to: Int = 6450) = buildString {
        append("Road dyno,Impreza WRX STI 2014\r\nGear,3\r\nCorrection,SAE J1349,1.012\r\n")
        started?.let { append("Started,$it\r\n") }
        append("Car,whatever\r\n\r\nRPM,kW,hp,Nm,lb-ft,AFR (Innovate Wideband AFR),Boost psi\r\n")
        for (r in from..to step 100) {
            val kw = kwAt(r.toDouble()); val nm = kw * 1000 / (r * 2 * Math.PI / 60)
            append("$r,${"%.1f".format(java.util.Locale.US, kw)},0,${"%.1f".format(java.util.Locale.US, nm)},0,11.5,20\r\n")
        }
        append("\r\nSeconds,RPM,km/h,Full-throttle %,Throttle plate %,Intake C,Air kPa,AFR (front sensor),Boost psi\r\n1.0,3000,50,100,100,30,100,11.1,10\r\n")
    }

    @Test fun readsASavedSheet() {
        val run = DynoCompare.parse("zzubiromerDyno_20261216-093947.csv", sheet(null, { it / 30 }))
        assertEquals("Impreza WRX STI 2014", run.car)
        assertEquals(3, run.gear)
        assertEquals("SAE J1349", run.correction)
        assertEquals(35, run.rpm.size)
        assertEquals(215.0, run.peakKw, 0.1)
        assertEquals(6450.0, run.peakKwRpm, 0.1)
        assertTrue(run.label.startsWith("16 Dec 09:39"))
        assertTrue(run.label.endsWith("gear 3"))
    }

    @Test fun startedLineWinsOverTheName() {
        val run = DynoCompare.parse("renamed.csv", sheet("2026-12-02 17:12:00", { 100.0 }))
        assertTrue(run.label, run.label.startsWith("2 Dec 17:12"))
    }

    @Test fun refusesOtherFiles() {
        try { DynoCompare.parse("zzubiromerPull_x.csv", "Pull readings,full throttle\r\n\r\nSeconds,RPM\r\n"); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("zzubiromerDyno_"))
        }
    }

    @Test fun ordersOldestFirstAndAveragesWhereAllReached() {
        val a = DynoCompare.parse("zzubiromerDyno_20261216-093947.csv", sheet(null, { 100.0 }, 3050, 6450))
        val b = DynoCompare.parse("zzubiromerDyno_20261202-171200.csv", sheet(null, { 120.0 }, 3550, 6950))
        val ordered = DynoCompare.ordered(listOf(a, b))
        assertEquals(b, ordered.first())
        val avg = DynoCompare.average(ordered)!!
        assertTrue(avg.isAverage)
        assertEquals(3550.0, avg.rpm.first(), 1e-9)
        assertEquals(6450.0, avg.rpm.last(), 1e-9)
        assertEquals(110.0, avg.kw[5], 1e-9)
        assertNull(DynoCompare.average(listOf(a)))
    }

    @Test fun noAverageWithoutRpmInCommon() {
        val a = DynoRun("", 3, "", 1L, listOf(3050.0, 3150.0, 3250.0), listOf(1.0, 1.0, 1.0), listOf(1.0, 1.0, 1.0))
        val b = a.copy(startedAt = 2L, rpm = listOf(5050.0, 5150.0, 5250.0))
        assertNull(DynoCompare.average(listOf(a, b)))
    }
}
