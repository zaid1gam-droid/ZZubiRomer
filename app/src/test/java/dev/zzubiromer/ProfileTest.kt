package dev.zzubiromer

import dev.zzubiromer.logger.Alarm
import dev.zzubiromer.logger.Profile
import dev.zzubiromer.logger.Telemetry
import dev.zzubiromer.logger.movedTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
    private val full = Profile(
        mapOf("linkKind" to "OPENPORT_DUAL", "fastPoll" to "true", "skin" to "STI"),
        listOf("P8", "E31", "S7", "P2"),
        mapOf("P2" to "C"),
        mapOf("P8|rpm" to Alarm(true, true, 6500.0, true), "E41|degrees" to Alarm(false, false, -1.4, false)),
        mapOf("P8|rpm" to 7000.0), mapOf("P8|rpm" to false),
        mapOf("E35|psi relative sea level" to (-12.5 to 20.0)),
        mapOf(dev.zzubiromer.logger.CarProfile.STI.let { it.name to it.encode() }),
    )

    @Test fun survivesSaving() = assertEquals(full, Profile.decode(full.encode()))

    @Test fun survivesWindowsLineEndingsAndAByteOrderMark() =
        assertEquals(full, Profile.decode("﻿" + full.encode().replace("\n", "\r\n")))

    @Test fun otherFilesAreRefused() {
        assertNull(Profile.decode("Time (msec),Engine Speed (rpm)\n20,737"))
        assertNull(Profile.decode(""))
    }

    @Test fun badLinesAreSkipped() {
        val p = Profile.decode(Profile.HEADER + "\nparam\tP8\nalarm\tP8|rpm\trubbish\nscale\tP8|rpm\t5|1\nfuture\ta\tb\n\nredline\tP8|rpm\tNaN\nparam\tP8\n")!!
        assertEquals(Profile(params = listOf("P8")), p)
    }

    @Test fun oldRrLoggerProfilesStillOpen() {
        assertEquals(Profile(params = listOf("P8")), Profile.decode("RRLogger profile 1\nparam\tP8\n"))
    }

    @Test fun names() {
        assertEquals("Track day", Profile.cleanName("  Track day.zzprofile "))
        assertEquals("Track day", Profile.cleanName("  Track day.rrprofile "))
        assertEquals("ab", Profile.cleanName("a/b:*?"))
        assertNull(Profile.cleanName(" ../ "))
    }

    @Test fun moving() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), movedTo(l, "a", "c"))
        assertEquals(listOf("d", "a", "b", "c"), movedTo(l, "d", "a"))
        assertEquals(l, movedTo(l, "b", "b"))
        assertEquals(l, movedTo(l, "x", "a"))
    }

    @Test fun alarmsStayHighlightedUntilReset() {
        val t = Telemetry()
        val a = Alarm(true, true, 1500.0, true)
        t.checkAlarm("k", 0, a, 1400.0)
        assertFalse(t.latched("k"))
        t.checkAlarm("k", 10, a, 1600.0)
        t.checkAlarm("k", 5000, a, 900.0)
        assertFalse(t.alarmShowing("k", 5000))
        assertTrue(t.latched("k"))
        t.clear() // reconnecting
        assertTrue(t.latched("k"))
        t.reset()
        assertFalse(t.latched("k"))
        t.checkAlarm("k", 6000, a, 1600.0)
        t.clearAlarm("k") // the alarm was changed or turned off
        assertFalse(t.latched("k"))
    }
}
