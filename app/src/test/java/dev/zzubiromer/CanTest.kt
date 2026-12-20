package dev.zzubiromer

import dev.zzubiromer.can.CanCode
import dev.zzubiromer.can.CanCodesCsv
import dev.zzubiromer.can.CanFinder
import dev.zzubiromer.can.CanFrame
import dev.zzubiromer.can.CanHex
import dev.zzubiromer.can.CanLive
import dev.zzubiromer.can.CanRecording
import dev.zzubiromer.can.CanReplay
import dev.zzubiromer.can.CanSend
import dev.zzubiromer.can.KnownCan
import dev.zzubiromer.can.ReplaySearch
import dev.zzubiromer.can.SavedFrame
import dev.zzubiromer.can.SavedFramesCsv
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanCodeTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun readsIntelValuesAcrossBytes() {
        // 0x0D1 speed: (B2 * 256 + B1) * 0.05625 -> the 2016 WRX example, 0x040F = 1039 -> about 58 km/h.
        val speed = KnownCan.codes.first { it.id == 0x0D1 && it.name == "Vehicle speed" }
        assertEquals(58.44, speed.value(bytes(0x0F, 0x04, 0, 0, 0, 0, 0, 0))!!, 0.01)
        assertEquals("58.44 km/h", speed.text(bytes(0x0F, 0x04, 0, 0, 0, 0, 0, 0)))
    }

    @Test fun readsTheEngineSpeedBitsOf0x140() {
        // Engine_RPM : 16|14@1+ -> 850 rpm = 0x0352 in bits 16..29.
        val d = bytes(0, 0, 0x52, 0x03, 0, 0, 0, 0)
        assertEquals(850.0, KnownCan.engineSpeed.value(d)!!, 0.0)
        // Bits 30 and 31 (Off_Throttle and another) aren't part of it.
        d[3] = (0x03 or 0xC0).toByte()
        assertEquals(850.0, KnownCan.engineSpeed.value(d)!!, 0.0)
    }

    @Test fun readsMotorolaSignedValues() {
        // Steering_Angle : 7|16@0- (0.1): big-endian bytes 0-1. -45.0 degrees = -450 = 0xFE3E.
        val steer = KnownCan.codes.first { it.id == 0x002 }
        assertEquals(-45.0, steer.value(bytes(0xFE, 0x3E, 0, 0, 0, 0, 0, 0))!!, 1e-9)
        assertEquals(listOf(8, 9, 10, 11, 12, 13, 14, 15, 0, 1, 2, 3, 4, 5, 6, 7), steer.bits())
    }

    @Test fun namesValuesAndSetsThemInAFrame() {
        val locks = KnownCan.codes.first { it.id == 0x375 && it.name == "Door locks" }
        assertEquals("unlocked", locks.text(bytes(0x03, 0, 0, 0, 0, 0, 0, 0)))
        val set = locks.encode(bytes(0xF3, 0x05), 2)
        assertArrayEquals(bytes(0xF2, 0x05), set)
        // A code beyond the end makes the frame just long enough.
        assertEquals(4, KnownCan.codes.first { it.id == 0x374 && it.name == "Front left door" }.encode(bytes(1), 1).size)
        assertEquals("driver locked", locks.text(set))
        val doorFl = KnownCan.codes.first { it.id == 0x374 && it.name == "Front left door" }
        assertEquals("byte 3 bit 1", doorFl.where())
    }

    @Test fun theCodesSeenOnTheStiAreTheBitsFoundThere() {
        // 2014 EDM STI, 2026-12-19: the brake ones with Find, the rest watched on the Codes tab.
        val seen = KnownCan.codes.filter { it.checked }.map { it.id to it.where() }.toSet()
        assertEquals(
            setOf(0x0D3 to "byte 2 bit 5", 0x144 to "byte 1 bit 0", 0x144 to "byte 6 bit 3", 0x152 to "byte 6 bit 4",
                0x281 to "byte 1 bit 3", 0x281 to "byte 1 bit 4", 0x281 to "byte 1 bit 5", 0x282 to "byte 5 bit 0",
                0x374 to "byte 3 bit 0", 0x374 to "byte 3 bit 1", 0x374 to "byte 3 bit 2", 0x374 to "byte 3 bit 3",
                0x374 to "byte 1 bit 5",
                0x375 to "byte 0 bits 0-1"), seen,
        )
        // The rear doors are the other way round from opendbc.
        assertEquals("byte 3 bit 3", KnownCan.codes.first { it.id == 0x374 && it.name == "Rear left door" }.where())
    }

    @Test fun tooShortAFrameReadsNothing() {
        assertNull(KnownCan.codes.first { it.id == 0x0D4 && it.name == "Rear right" }.value(bytes(1, 2, 3, 4)))
    }

    @Test fun savedCodesComeBackTheSame() {
        val codes = listOf(
            CanCode("Door lock, driver", 0x375, 1, 1, values = mapOf(0L to "Locked", 1L to "Unlocked"), notes = "Found with 3 presses, \"lock\" button", checked = true),
            CanCode("Steering", 0x002, 7, 16, intel = false, signed = true, factor = 0.1, unit = "°", source = KnownCan.OPENDBC),
            CanCode("Odd one", 0x18FF1234, 0, 8, offset = -40.0, unit = "°C"),
        )
        val back = CanCodesCsv.read(CanCodesCsv.write(codes))
        assertEquals(codes, back)
    }

    @Test fun readsHex() {
        assertEquals(0x375, CanHex.parseId("375"))
        assertEquals(0x375, CanHex.parseId("0x375"))
        assertNull(CanHex.parseId("xyz"))
        assertArrayEquals(bytes(0x00, 0x01, 0xFF), CanHex.parseBytes("00 01 ff"))
        assertArrayEquals(bytes(0x00, 0x01, 0xFF), CanHex.parseBytes("0001FF"))
        assertNull(CanHex.parseBytes("0 1 2"))
        assertNull(CanHex.parseBytes("00 11 22 33 44 55 66 77 88"))
        assertEquals("375", CanHex.id(0x375))
    }
}

class CanFinderTest {
    private fun frame(id: Int, t: Long, vararg b: Int) = CanFrame(id, ByteArray(8) { if (it < b.size) b[it].toByte() else 0 }, t)

    @Test fun findsTheBitThatFollowsEachPress() {
        val f = CanFinder()
        f.startQuiet(0)
        // Quiet: 0x140 byte 2 counts up (noise); 0x375 stays put.
        for (t in 0L until 5000L step 20) {
            f.feed(frame(0x140, t, 0, 0, (t / 20).toInt() and 0xFF))
            f.feed(frame(0x375, t, 0x03))
        }
        f.startAct()
        var locked = false
        for (t in 5000L until 30000L step 20) {
            // Press every 4 s: lock, unlock, lock, ...; the app is told 300 ms after the car changes.
            val press = (t - 5000) / 4000
            if ((t - 5000) % 4000 == 1000L && press < 6) {
                locked = press % 2 == 0L
                f.mark(t + 300, if (locked) "Lock" else "Unlock")
            }
            f.feed(frame(0x140, t, 0, 0, (t / 20).toInt() and 0xFF))
            f.feed(frame(0x375, t, if (locked) 0x00 else 0x03))
        }
        val r = f.results()
        assertTrue(f.noisyBits >= 8)
        // Both lock bits (byte 0 bits 0 and 1) follow all 6 presses, the same way each time.
        val top = r.take(2)
        assertEquals(setOf(0, 1), top.map { it.bit }.toSet())
        top.forEach {
            assertEquals(0x375, it.id)
            assertEquals(6, it.hits)
            assertEquals(0, it.outside)
            assertTrue(it.consistent)
            assertEquals(mapOf("Lock" to 0, "Unlock" to 1), it.after)
            // Whole frames, as the car sent them after each button.
            assertEquals(listOf(0, 3), listOf("Lock", "Unlock").map { l -> it.frames[l]!![0].toInt() })
            assertEquals(8, it.frames["Lock"]!!.size)
        }
        // The counter never shows up: it was noise.
        assertTrue(r.none { it.id == 0x140 && it.byte == 2 })
    }

    @Test fun aBitThatChangesOnItsOwnScoresLower() {
        val f = CanFinder()
        f.startQuiet(0)
        for (t in 0L until 2000L step 50) f.feed(frame(0x100, t, 0, 0))
        f.startAct()
        var a = 0; var b = 0
        for (t in 2000L until 20000L step 50) {
            if (t % 3000 == 0L) { a = a xor 1; f.mark(t, "Press") }   // follows the presses
            if (t % 1100 == 0L) b = b xor 1                             // changes on its own
            f.feed(frame(0x100, t, a, b))
        }
        // A narrow window, as the marks are 3 s apart and the other bit changes every 1.1 s.
        val r = f.results(beforeMs = 200, afterMs = 500)
        assertEquals(0, r.first().byte)
        assertTrue(r.first().outside < r.first { it.byte == 1 }.outside)
    }

    @Test fun nothingWithoutMarks() {
        val f = CanFinder()
        f.startQuiet(0); f.startAct()
        f.feed(frame(0x100, 10, 1)); f.feed(frame(0x100, 20, 0))
        assertTrue(f.results().isEmpty())
    }
}

class CanSendTest {
    private val d = ByteArray(8)

    @Test fun refusesUnsafeSends() {
        assertNotNull(CanSend.problem(0x375, d, 100, parked = false, rpm = null))
        assertTrue(CanSend.problem(0x375, d, 100, parked = true, rpm = 780.0)!!.contains("running"))
        assertNotNull(CanSend.problem(0x7E0, d, 100, parked = true, rpm = null))
        assertNotNull(CanSend.problem(0x7DF, d, 100, parked = true, rpm = null))
        assertNotNull(CanSend.problem(0x375, d, 10, parked = true, rpm = null))
        assertNotNull(CanSend.problem(null, d, 100, parked = true, rpm = null))
        assertNull(CanSend.problem(0x375, d, 100, parked = true, rpm = 0.0))
        assertNull(CanSend.problem(0x375, d, 100, parked = true, rpm = null))
    }

    @Test fun knowsWhenAFrameOnlyRepeatsWhatTheCarSays() {
        fun b(s: String) = CanHex.parseBytes(s)!!
        val dash = KnownCan.codes.filter { it.id == 0x282 }
        // What was sent on 2026-12-19 and did nothing: other bytes had moved on, but both indicators were still off.
        val sent = b("45 C1 00 8A 8A 81 9A 04")
        assertTrue(CanSend.sameAsCar(sent, b("47 71 00 8A 8A 81 9A 04"), dash))
        val left = dash.first { it.name == "Left indicator" }.encode(sent, 1)
        assertEquals("45 C1 00 8A 8A 91 9A 04", CanHex.bytes(left))
        assertFalse(CanSend.sameAsCar(left, sent, dash))
        // No named values to go by: any byte counts.
        assertTrue(CanSend.sameAsCar(b("01 02"), b("01 02"), emptyList()))
        assertFalse(CanSend.sameAsCar(b("01 03"), b("01 02"), emptyList()))
    }

    @Test fun demisterFramesSayOnAndOff() {
        fun b(s: String) = CanHex.parseBytes(s)!!
        val on374 = KnownCan.codes.filter { it.id == 0x374 }
        val state = on374.first { it.name == "Rear demister" }
        assertEquals(listOf("on", "off"), KnownCan.frames.map { state.text(b(it.bytes)) })
        val car = b("00 08 00 00 00 00 00 00")
        assertEquals("00 28 00 00 00 00 00 00", CanHex.bytes(state.encode(car, 1)))
        assertFalse(CanSend.sameAsCar(b(KnownCan.frames[0].bytes), car, on374))
        assertTrue(CanSend.sameAsCar(car, car, on374))
        // Typed short: the rest comes from the car.
        assertEquals("00 08 00 00 80 00 00 00", CanHex.bytes(CanSend.fill(b("00 08 00 00 80"), car)))
    }

    @Test fun keepsSavedFrames() {
        val list = listOf(SavedFrame("Demister, \"rear\"", 0x374, "00 08 00 00 80 00 00 00"), SavedFrame("One byte", 0x376, "AD"))
        assertEquals(list, SavedFramesCsv.read(SavedFramesCsv.write(list)))
        assertTrue(SavedFramesCsv.read("").isEmpty())
    }

    @Test fun reportsBytesThatChangedAfterSending() {
        val live = CanLive()
        // 0x140 byte 2 changes all the time; 0x375 is steady until after the send.
        for (t in 0L..3000L step 20) {
            live.feed(CanFrame(0x140, byteArrayOf(0, 0, (t / 20).toByte()), t))
            live.feed(CanFrame(0x375, byteArrayOf(3, 0), t))
        }
        val before = live.tick(0)
        for (t in 3020L..4000L step 20) {
            live.feed(CanFrame(0x140, byteArrayOf(0, 0, (t / 20).toByte()), t))
            live.feed(CanFrame(0x375, byteArrayOf(if (t > 3200) 0 else 3, 0), t))
        }
        val changed = CanSend.changedAfter(before, live.tick(1000), 3000, 1000, sentId = 0x281)
        assertEquals(listOf("375 byte 0"), changed)
        assertFalse(changed.any { it.startsWith("140") })
    }
}

class CanReplayTest {
    private fun f(id: Int, t: Long, s: String) = CanFrame(id, CanHex.parseBytes(s)!!, t)

    @Test fun recordingsAreInSavvyCansFormat() {
        val a = f(0x374, 12, "00 28 00 00 80 00 00 00")
        assertEquals("12000,00000374,false,Rx,0,8,00,28,00,00,80,00,00,00,", CanRecording.line(a, 12, sent = false))
        val text = listOf(CanRecording.HEADER, CanRecording.line(a, 12, false), CanRecording.line(a, 13, true),
            "rubbish", CanRecording.line(f(0x376, 0, "AD"), 40, false))
        val back = CanRecording.read(text.asSequence())
        // The app's own sent frame is left out, and times count from the first frame.
        assertEquals(listOf("374 0 00 28 00 00 80 00 00 00", "376 28 AD"), back.map { "${CanHex.id(it.id)} ${it.timeMs} ${CanHex.bytes(it.data)}" })
    }

    @Test fun readsOldRecordingsAndRefusesOtherFiles() {
        val old = CanRecording.read(sequenceOf("Time (ms),Dir,ID,Len,Data", "5,Rx,374,2,00 28", "9,Tx,374,2,00 08", "70000,Rx,374,2,00 08"))
        assertEquals(1, old.size) // the sent one, and the one past a minute, are left out
        assertEquals(0x374, old[0].id)
        assertTrue(CanRecording.read(sequenceOf("Name,ID,Start bit", "a,b,c")).isEmpty())
    }

    @Test fun neverPlaysSteeringBrakesOrEngine() {
        val unsafe = KnownCan.codes.map { it.id }.filter { it < 0x200 || it == 0x360 } + listOf(0x160, 0x164, 0x25C, 0x370, 0x371, 0x513, 0x7E0, 0x7DF, 0x18DA10F1, 0x1FF)
        unsafe.forEach { assertTrue(CanHex.id(it), CanReplay.refused(it)) }
        listOf(0x281, 0x282, 0x374, 0x375, 0x376).forEach { assertFalse(CanReplay.refused(it)) }
        assertEquals(listOf(0x281, 0x374), CanReplay.schedule(listOf(f(0x144, 0, "01"), f(0x281, 5, "01"), f(0x374, 9, "01"))).map { it.second.id })
    }

    @Test fun findsTheFrameTheCarReactsTo() {
        val on = "00 28 00 00 80 00 00 00"
        val frames = (0 until 200).flatMap { i ->
            listOf(0x281, 0x282, 0x375, 0x376, 0x380).map { id -> f(id, i * 50L, "%02X 00".format(i % 7)) } +
                f(0x374, i * 50L + 3, if (i in 60..90) on else "00 08 00 00 %02X 00 00 00".format(i % 5))
        }
        var s = ReplaySearch(frames)
        var steps = 0
        while (s.result == null && steps < 30) {
            s = s.answer(CanReplay.schedule(s.current).any { (_, x) -> x.id == 0x374 && CanHex.bytes(x.data) == on })
            steps++
        }
        assertEquals(ReplaySearch.Result.FOUND, s.result)
        assertEquals("374 $on", "${CanHex.id(s.frames[0].id)} ${CanHex.bytes(s.frames[0].data)}")
        assertTrue("$steps steps", steps <= 12)
        assertEquals(ReplaySearch.Result.NOTHING, ReplaySearch(frames).answer(false).result)
        assertEquals(ReplaySearch.Result.TOGETHER, ReplaySearch(frames).answer(true).answer(false).answer(false).result)
    }

    @Test fun aSingleFrameIsPlayedLongEnoughToSee() {
        val plan = CanReplay.schedule(listOf(f(0x374, 400, "00 28"), f(0x374, 900, "00 28")))
        assertEquals(60, plan.size)
        assertEquals(0L, plan.first().first)
        assertEquals(2950L, plan.last().first)
        // Several IDs keep the recording's own timing.
        assertEquals(listOf(0L, 7L), CanReplay.schedule(listOf(f(0x374, 400, "00"), f(0x375, 407, "00"))).map { it.first })
        assertEquals(setOf(0x374), CanReplay.changing(listOf(f(0x374, 0, "00"), f(0x375, 0, "00"), f(0x374, 9, "01"), f(0x375, 9, "00"))))
    }
}
