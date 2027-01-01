package dev.zzubiromer

import dev.zzubiromer.logger.DeckPage
import dev.zzubiromer.logger.CarProfile
import dev.zzubiromer.logger.DragTimer
import dev.zzubiromer.logger.DynoResult
import org.junit.Assert.assertEquals
import org.junit.Test

class DeckPageTest {
    private val ids = listOf("a", "b", "c", "d", "e", "f", "g")

    @Test fun firstTwoAreDialsAndTheNextFourTiles() =
        assertEquals(listOf("a", "b") to listOf("c", "d", "e", "f"), DeckPage.pick(ids, emptySet()))

    @Test fun biggerGaugesBecomeTheDials() {
        assertEquals(listOf("a", "g") to listOf("b", "c", "d", "e"), DeckPage.pick(ids, setOf("g")))
        assertEquals(listOf("d", "g") to listOf("a", "b", "c", "e"), DeckPage.pick(ids, setOf("g", "d")))
        assertEquals(listOf("c", "d") to listOf("a", "b", "e", "f"), DeckPage.pick(ids, setOf("c", "d", "e")))
    }

    @Test fun switchesAreNeverDials() {
        assertEquals(listOf("b", "c") to listOf("a", "d", "e", "f"), DeckPage.pick(ids, setOf("a"), noDial = setOf("a")))
        assertEquals(emptyList<String>() to listOf("a"), DeckPage.pick(listOf("a"), emptySet(), noDial = setOf("a")))
    }

    @Test fun fewOrNone() {
        assertEquals(listOf("a") to emptyList<String>(), DeckPage.pick(listOf("a"), emptySet()))
        assertEquals(emptyList<String>() to emptyList<String>(), DeckPage.pick(emptyList(), setOf("a")))
    }

    @Test fun resultsOfARun() {
        assertEquals(listOf("–", "–", "–", "–"), DeckPage.results(null).map { it.time })
        // A steady 14 km/h a second from rest: 100 km/h after 7.14 s, 60 mph after 6.90 s.
        val t = DragTimer()
        for (i in 0..400) t.feed(i * 0.05, maxOf(0.0, (i * 0.05 - 1) * 14))
        val r = DeckPage.results(t.result)
        assertEquals(listOf("0-100 km/h", "0-60 mph", "1/8 mile", "1/4 mile"), r.map { it.label })
        assertEquals(7.14, r[0].time.toDouble(), 0.06)
        assertEquals(6.90, r[1].time.toDouble(), 0.06)
        assertEquals("s", r[0].note)
        assertEquals(true, Regex("s at \\d+ km/h").matches(r[3].note))
    }

    @Test fun resultsOfADynoPull() {
        assertEquals(listOf("–", "–", "–", "–"), DeckPage.dynoResults(null, false).map { it.time })
        // Peaks at 5050 rpm; no boost reading, and A/F only there.
        val r = DynoResult(
            CarProfile.STI, 4, listOf(4050.0, 5050.0, 6050.0), listOf(150.0, 223.7, 200.0), listOf(354.0, 423.0, 316.0),
            listOf(Double.NaN, 11.234, Double.NaN), List(3) { Double.NaN }, 1.2, 1.0, "Uncorrected", 25.0, 101.0, 0L, emptyList(),
            "Innovate Wideband AFR",
        )
        assertEquals("300.0" to "whp at 5050 rpm", DeckPage.power(r, false))
        assertEquals("223.7" to "kW at 5050 rpm", DeckPage.power(r, true))
        val us = DeckPage.dynoResults(r, false)
        assertEquals(DeckPage.Result("Peak torque", "312", "lb-ft at 5050 rpm"), us[0])
        assertEquals(DeckPage.Result("Peak boost", "–", "psi"), us[2])
        assertEquals(DeckPage.Result("A/F at peak power", "11.23", "wideband"), us[3])
        assertEquals(DeckPage.Result("Peak torque", "423", "Nm at 5050 rpm"), DeckPage.dynoResults(r, true)[0])
        assertEquals("kW", DeckPage.dynoResults(r, true)[1].note)
    }

    @Test fun aShortRunHasDashes() {
        val t = DragTimer()
        for (i in 0..120) t.feed(i * 0.05, maxOf(0.0, (i * 0.05 - 1) * 14))
        t.cancel()
        assertEquals(listOf("–", "–", "–", "–"), DeckPage.results(t.result).map { it.time })
    }
}
