package dev.zzubiromer

import dev.zzubiromer.core.DtcDef
import dev.zzubiromer.logger.DtcStatus
import dev.zzubiromer.logger.LearningResult
import dev.zzubiromer.logger.Reports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportsTest {
    @Test fun codes() {
        val c = DtcStatus(DtcDef("D1", "P0102 MAF \"A\", LOW", "", 1, 2, 3), current = false, stored = true)
        val lines = Reports.codesCsv(listOf(c), "8B32783107", "2026-11-29 15:00:00").split("\r\n")
        assertEquals("ECU ID,8B32783107", lines[1])
        assertEquals("Code,Current,Stored", lines[4])
        assertEquals("\"P0102 MAF \"\"A\"\", LOW\",No,Yes", lines[5])
        assertEquals("Trouble codes", lines[0])
        assertTrue(Reports.codesCsv(emptyList(), "x", "y").contains("No trouble codes set"))
    }

    @Test fun learning() {
        val r = LearningResult(
            listOf("IAM" to "1.000"), listOf("0.00 - 5.59", "5.60+"), listOf(listOf("#1", "1.70 %", "-1.20 %")),
            listOf("0.00 - 0.89", "0.90+"), listOf("0 - 2399", "2400+"),
            listOf(listOf(-0.0, -1.41), listOf(0.0, 0.35)), "degrees", listOf("A note"),
        )
        assertTrue(Reports.learningCsv(r, "now").all { it.code < 128 })
        assertTrue(Reports.learningCsv(r, "now").startsWith("Learning values"))
        assertTrue(Reports.learningCsv(r, "now").contains("(deg of correction)"))
        val lines = Reports.learningCsv(r, "now").split("\r\n")
        for (s in listOf("IAM,1.000", "Bank,0.00 - 5.59,5.60+", "#1,1.70 %,-1.20 %", "RPM,0.00 - 0.89,0.90+", "0 - 2399,0.00,-1.41", "2400+,0.00,0.35", "Note,A note"))
            assertTrue(s, s in lines)
    }
}
