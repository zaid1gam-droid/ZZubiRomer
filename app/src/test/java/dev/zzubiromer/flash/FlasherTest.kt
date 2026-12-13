package dev.zzubiromer.flash

import dev.zzubiromer.flash.SimulatedEcu.Fault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Phases 1–3 against [SimulatedEcu], with drops injected. */
class FlasherTest {

    /** A stock-looking 1 MB ROM: CAL ID at 0x2004, the rest filled from [seed]. */
    private fun rom(seed: Int = 1): ByteArray {
        var x = seed * 2654435761L.toInt() + 7
        val b = ByteArray(Sh7058.ROM_SIZE) { x = x * 1103515245 + 12345; (x ushr 16).toByte() }
        "AZ1N100M".toByteArray().copyInto(b, Sh7058.CAL_ID_ADDRESS)
        return b
    }

    /** [base] with a few bytes changed in each of [blocks]. */
    private fun edited(base: ByteArray, vararg blocks: Int): ByteArray {
        val b = base.copyOf()
        for (i in blocks) {
            val blk = Sh7058.BLOCKS[i]
            for (k in 0 until 64) {
                val at = blk.start + 0x123 + (k * 37) % (blk.length - 0x200)
                b[at] = (b[at] + 1).toByte()
            }
        }
        return b
    }

    private class Run(val ecu: SimulatedEcu, val flasher: Flasher, val journal: FlashJournal)

    private fun setUp(inEcu: ByteArray, journal: FlashJournal = MemoryJournal()): Run {
        val ecu = SimulatedEcu(inEcu).also { it.kernelImage = kernelBin() }
        return Run(ecu, Flasher({ ecu.connect() }, kernelBin(), journal, sleep = {}), journal)
    }

    private fun FlashOutcome.done() = this as? FlashOutcome.Done ?: error("Expected success, got: " + (this as FlashOutcome.Failed).message + "\n" + log.joinToString("\n"))
    private fun FlashOutcome.failed() = this as? FlashOutcome.Failed ?: error("Expected a failure, got success: " + (this as FlashOutcome.Done).summary)

    private fun Run.sentCmds(cmd: Int) = flasher.sent.count { it.size >= 5 && it[0] == 0xBE.toByte() && it[1] == 0xEF.toByte() && (it[4].toInt() and 0xFF) == cmd }
    private fun Run.resetSent() = flasher.sent.any { it.contentEquals(Kernel.RESET) }
    private fun Run.indexOfReset() = flasher.sent.indexOfFirst { it.contentEquals(Kernel.RESET) }
    private fun Run.lastCrcIndex() = flasher.sent.indexOfLast { it.size >= 5 && it[0] == 0xBE.toByte() && it[4].toInt() == Kernel.CRC }

    // ---- reading the ROM ---------------------------------------------------------------

    private val knowsSti = { id: String -> if (id == "AZ1N100M") EcuType(true, "2014 EDM Impreza STI") else null }
    private fun cmd(b: ByteArray) = if (b.size >= 5 && b[0] == 0xBE.toByte() && b[1] == 0xEF.toByte()) b[4].toInt() and 0xFF else -1

    /** Nothing that could change the flash was even sent. */
    private fun Run.onlyRead() {
        for (c in listOf(Kernel.FLASH_ENABLE, Kernel.ERASE_BLOCK, Kernel.WRITE_BUFFER, Kernel.COMMIT_BUFFER)) assertEquals(0, sentCmds(c))
        assertFalse(ecu.flashEnabledEver)
        assertTrue(ecu.eraseCommands.isEmpty())
    }

    @Test fun readCopiesTheWholeRomAndRestartsTheEcu() {
        val car = rom()
        val r = setUp(car)
        val out = r.flasher.read(ecuType = knowsSti).done()
        assertArrayEquals(car, out.image)
        assertEquals(1024, r.ecu.reads.size)
        assertTrue(out.blocks.size == 16 && out.blocks.all { it.same })
        assertEquals(1, r.ecu.resets)
        assertNull(r.journal.session)
        assertArrayEquals(car, r.ecu.flash)
        r.onlyRead()
        // FastECU's bytes: BE EF, length 7, command 03, address, length 0x400.
        assertArrayEquals(byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0, 7, 3, 0, 0x0E, 0x04, 0, 4, 0), Kernel.read(0x0E0400, 0x400))
    }

    @Test fun readAlwaysRefusesAnEcuListedAsAnotherType() {
        for (confirmed in listOf(null, UnlistedEcu("AZ1N100M", "8B32783107"))) {
            val r = setUp(rom())
            val out = r.flasher.read(confirmed) { EcuType(false, "SH7055, flash method sti04") }.failed()
            assertTrue(out.message, out.message.contains("SH7055"))
            assertNull(out.unlisted)
            assertEquals(0, r.ecu.uploads)
            assertFalse(r.flasher.sent.any { it[0] == 0x27.toByte() })
        }
    }

    @Test fun readOfAnUnlistedRomNeedsItsOwnConfirmation() {
        val car = rom()
        val r = setUp(car)
        val out = r.flasher.read { null }.failed()
        assertEquals(UnlistedEcu("AZ1N100M", "8B32783107"), out.unlisted)
        assertEquals(0, r.ecu.uploads)
        assertFalse(r.flasher.sent.any { it[0] == 0x27.toByte() })
        // A yes given for another ECU doesn't count for this one.
        val other = setUp(car)
        assertNotNull(other.flasher.read(UnlistedEcu("SOMEOTHR", "8B32783107")) { null }.failed().unlisted)
        assertEquals(0, other.ecu.uploads)
        // Confirmed: read and checked like any other.
        val yes = setUp(car)
        assertArrayEquals(car, yes.flasher.read(out.unlisted) { null }.done().image)
        assertEquals(1, yes.ecu.resets)
        yes.onlyRead()
    }

    @Test fun readDoesNotOfferToGoOnWhenTheEcuIsSilent() {
        // With a blank block only the bootloader runs, and it answers neither id request.
        val r = setUp(rom())
        Sh7058.BLOCKS[11].let { r.ecu.flash.fill(0xFF.toByte(), it.start, it.end) }
        val out = r.flasher.read { null }.failed()
        assertNull(out.unlisted)
        assertTrue(out.guidance, out.guidance.contains("ignition is ON"))
        assertEquals(0, r.ecu.uploads)
    }

    @Test fun readGetsWrongPagesAgain() {
        val car = rom()
        val r = setUp(car)
        r.ecu.corruptReads += 0x21000 // right length, wrong byte: only the block's CRC shows it
        r.ecu.shortReads += listOf(0x8000, 0x8000)
        assertArrayEquals(car, r.flasher.read(ecuType = knowsSti).done().image)
        assertEquals(1024 + 2 + 128, r.ecu.reads.size)
        // A block that never comes right isn't passed off as a ROM.
        val bad = setUp(car)
        repeat(3) { bad.ecu.corruptReads += 0x21000 }
        val out = bad.flasher.read(ecuType = knowsSti).failed()
        assertTrue(out.message, out.message.contains("FB10"))
        assertFalse(out.erased)
    }

    @Test fun readCarriesOnAfterADrop() {
        val car = rom()
        for (make in listOf<(SimulatedEcu, (ByteArray) -> Boolean) -> Fault>(
            { _, m -> Fault.DropBefore(m) }, { _, m -> Fault.DropAfter(m) }, { _, m -> Fault.Cut(0, m) },
        )) {
            val r = setUp(car)
            r.ecu.faults += make(r.ecu, r.ecu.nth(500) { cmd(it) == Kernel.READ_AREA })
            assertArrayEquals(car, r.flasher.read(ecuType = knowsSti).done().image)
            assertEquals(1, r.ecu.uploads) // the running kernel was found again
            assertTrue("${r.ecu.reads.size}", r.ecu.reads.size <= 1026)
            r.onlyRead()
        }
    }

    @Test fun readKeepsTheRomIfTheCableDropsDuringTheRestart() {
        val car = rom()
        for (make in listOf<((ByteArray) -> Boolean) -> Fault>({ Fault.DropBefore(it) }, { Fault.DropAfter(it) })) {
            val r = setUp(car)
            r.ecu.faults += make { it.contentEquals(Kernel.RESET) }
            val out = r.flasher.read(ecuType = knowsSti).done()
            assertArrayEquals(car, out.image)
            assertTrue(out.summary, out.summary.contains("didn't confirm the restart"))
            assertNull(r.journal.session)
        }
    }

    @Test fun readCanBeStoppedAndRestartsTheEcu() {
        val car = rom()
        val ecu = SimulatedEcu(car).also { it.kernelImage = kernelBin() }
        val journal = MemoryJournal()
        val out = Flasher({ ecu.connect() }, kernelBin(), journal, sleep = {}, cancelled = { ecu.reads.size >= 100 }).read(ecuType = knowsSti).failed()
        assertEquals("Stopped.", out.message)
        assertEquals(100, ecu.reads.size)
        assertEquals(1, ecu.resets)
        assertNull(journal.session)
    }

    @Test fun readNeverRestartsAnEcuThatIsPartWayThroughAWrite() {
        // Our own unfinished write: refused outright.
        val j = MemoryJournal().also { it.begin(FlashJournal.Session("AA", "new.bin", FlashMode.WRITE, 0, erasing = true)) }
        val r = setUp(rom(), j)
        val out = r.flasher.read(ecuType = knowsSti).failed()
        assertTrue(out.erased)
        assertTrue(out.guidance.contains("LEAVE THE IGNITION ON"))
        assertEquals(0, r.ecu.requests)
        assertNotNull(j.session)
        // Another tool's kernel, with a blank block: read, but left running.
        val car = rom().also { b -> Sh7058.BLOCKS[11].let { b.fill(0xFF.toByte(), it.start, it.end) } }
        val ecu = SimulatedEcu(car).also { it.kernelImage = kernelBin() }
        Flasher({ ecu.connect() }, kernelBin(), MemoryJournal(), sleep = {}, cancelled = { ecu.uploads > 0 })
            .run(FlashRom("x.bin", car, null), FlashMode.COMPARE)
        assertTrue(ecu.kernelRunning)
        val read = Flasher({ ecu.connect() }, kernelBin(), MemoryJournal(), sleep = {}).read(ecuType = knowsSti).done()
        assertArrayEquals(car, read.image)
        assertEquals(0, ecu.resets)
        assertTrue(read.summary, read.summary.contains("FB12"))
    }

    @Test fun onlySh7058CanEcusAreKnown() {
        val defs = { File("src/main/assets/ecu_defs_combined.xml").inputStream() }
        fun id(cal: String) = dev.zzubiromer.core.rom.RomDefinitionParser.romId(defs, cal)
        assertEquals(EcuType(true, "2014 EDM Impreza STI MT"), Flasher.ecuType(id("AZ1N100M")))
        assertEquals(false, Flasher.ecuType(id("A2ZJB10J"))?.supported) // SH7058, but flashed over K-line
        assertEquals(false, Flasher.ecuType(id("A2ZJ500J"))?.supported) // SH7055
        assertNull(Flasher.ecuType(id("NOSUCHID")))
    }

    // ---- the restart -------------------------------------------------------------------

    @Test fun restartIsConfirmedByTheEcuItselfWhenTheKernelsReplyIsLost() {
        val car = rom()
        val lost = setUp(car).also { it.ecu.resetReplyLost = true }
        val ok = lost.flasher.run(FlashRom("same.bin", car, null), FlashMode.COMPARE).done()
        assertTrue(ok.summary, ok.summary.contains("The ECU was restarted."))
        val stuck = setUp(car).also { it.ecu.resetFails = true }
        val no = stuck.flasher.run(FlashRom("same.bin", car, null), FlashMode.COMPARE).done()
        assertTrue(no.summary, no.summary.contains("didn't confirm the restart"))
    }

    /** 12.5 V to write, 12.2 V for what changes nothing; and the message doesn't round up to the limit. */
    @Test fun onlyAWriteNeedsTheFullBatteryLimit() {
        val car = rom()
        val rom = FlashRom("new.bin", edited(car, 11), null)
        for (v in listOf(12.48, 12.18)) {
            fun at() = setUp(car).also { it.ecu.defaultVolts = v }
            val outs = listOf(
                at().flasher.run(rom, FlashMode.COMPARE), at().flasher.run(rom, FlashMode.TEST_WRITE), at().flasher.read(ecuType = knowsSti),
            )
            for (o in outs) if (v > 12.2) o.done() else assertTrue(o.failed().message, o.failed().message.contains("12.18 V") && o.failed().message.contains("12.20 V"))
            val w = at()
            val out = w.flasher.run(rom, FlashMode.WRITE, realWriteUnlocked = true).failed()
            assertTrue(out.message, out.message.contains("at least 12.50 V"))
            assertEquals(0, w.ecu.requests)
        }
    }

    // ---- phase 1: compare --------------------------------------------------------------

    @Test fun compareShowsWhichBlocksDifferAndResets() {
        val car = rom()
        val file = edited(car, 9, 11)
        val r = setUp(car)
        val out = r.flasher.run(FlashRom("edited.bin", file, "8B32783107"), FlashMode.COMPARE).done()
        assertEquals(listOf("FB10", "FB12"), out.blocks.filter { !it.same }.map { it.block.name })
        assertEquals(16, out.blocks.count { it.ecu != null })
        assertEquals(1, r.ecu.uploads)
        assertEquals(1, r.ecu.resets)
        assertTrue(r.ecu.eraseCommands.isEmpty())
        assertArrayEquals(car, r.ecu.flash)
        assertEquals(0, r.sentCmds(Kernel.FLASH_ENABLE))
        assertNull(r.journal.session)
    }

    @Test fun compareOfTheSameRomFindsNothing() {
        val car = rom()
        val r = setUp(car)
        val out = r.flasher.run(FlashRom("stock.bin", car, null), FlashMode.COMPARE).done()
        assertTrue(out.blocks.all { it.same })
        assertTrue(out.summary.contains("matches"))
    }

    @Test fun wrongCalIdIsRefusedBeforeLoggingIn() {
        val car = rom()
        val file = car.copyOf().also { "AZ1N200M".toByteArray().copyInto(it, Sh7058.CAL_ID_ADDRESS) }
        val r = setUp(car)
        val out = r.flasher.run(FlashRom("other.bin", file, null), FlashMode.COMPARE).failed()
        assertTrue(out.message, out.message.contains("CAL ID"))
        assertFalse(r.flasher.sent.any { it[0] == 0x27.toByte() })
        assertEquals(0, r.ecu.uploads)
        assertFalse(out.erased)
    }

    @Test fun wrongEcuIdIsRefused() {
        val r = setUp(rom())
        val out = r.flasher.run(FlashRom("x.bin", rom(), "4B12785207"), FlashMode.COMPARE).failed()
        assertTrue(out.message, out.message.contains("ECU's ID"))
        assertEquals(0, r.ecu.uploads)
    }

    @Test fun lowBatteryIsRefusedBeforeAnythingIsSent() {
        val r = setUp(rom())
        r.ecu.defaultVolts = 12.1
        val out = r.flasher.run(FlashRom("x.bin", rom(), null), FlashMode.COMPARE).failed()
        assertTrue(out.message, out.message.contains("12.10 V"))
        assertEquals(0, r.ecu.requests)
    }

    @Test fun wrongSizeAndWrongKernelAreRefused() {
        val r = setUp(rom())
        assertTrue(r.flasher.run(FlashRom("half.bin", rom().copyOf(0x80000), null), FlashMode.COMPARE).failed().message.contains("1 MB"))
        val ecu = SimulatedEcu(rom())
        val bad = kernelBin().copyOf().also { it[100] = (it[100] + 1).toByte() }
        val out = Flasher({ ecu.connect() }, bad, MemoryJournal(), sleep = {}).run(FlashRom("x.bin", rom(), null), FlashMode.COMPARE).failed()
        assertTrue(out.message.contains("kernel"))
        assertEquals(0, ecu.connects)
    }

    @Test fun bootBlockDifferencesStopAnyWrite() {
        val car = rom()
        val file = edited(car, 1, 9)
        val cmp = setUp(car).flasher.run(FlashRom("x.bin", file, null), FlashMode.COMPARE).done()
        assertTrue(cmp.log.any { it.contains("FB02 differ") })
        for (mode in listOf(FlashMode.TEST_WRITE, FlashMode.WRITE)) {
            val r = setUp(car)
            val out = r.flasher.run(FlashRom("x.bin", file, null), mode, realWriteUnlocked = true).failed()
            assertTrue(out.message, out.message.contains("FB02"))
            assertTrue(r.ecu.eraseCommands.isEmpty())
            assertFalse(r.ecu.flashEnabledEver)
            assertArrayEquals(car, r.ecu.flash)
        }
    }

    // ---- phase 2: test write -----------------------------------------------------------

    @Test fun testWriteSendsEverythingAndWritesNothing() {
        val car = rom()
        val file = edited(car, 9, 15)
        val r = setUp(car)
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.TEST_WRITE).done()
        assertTrue(out.summary, out.summary.startsWith("Test write passed"))
        assertArrayEquals(car, r.ecu.flash)
        assertFalse(r.ecu.flashEnabledEver)
        assertTrue(r.ecu.erases.isEmpty())
        assertEquals(listOf(9, 15), r.ecu.eraseCommands)
        assertEquals(0, r.sentCmds(Kernel.COMMIT_BUFFER))
        assertEquals((0x20000 + 0x20000) / 0x1000, r.sentCmds(Kernel.VALIDATE_BUFFER))
        assertEquals((0x20000 + 0x20000) / 0x200, r.sentCmds(Kernel.WRITE_BUFFER))
        assertEquals(1, r.ecu.resets)
        assertTrue(r.indexOfReset() > r.lastCrcIndex())
    }

    @Test fun testWriteResumesAfterADropMidMessage() {
        val car = rom()
        val file = edited(car, 10)
        val r = setUp(car)
        r.ecu.faults += Fault.Cut(20, r.ecu.nth(7) { it.size > 9 && it[4].toInt() == Kernel.WRITE_BUFFER })
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.TEST_WRITE).done()
        assertTrue(out.log.any { it.contains("filler") })
        assertArrayEquals(car, r.ecu.flash)
        assertEquals(1, r.ecu.uploads)
        assertFalse(r.ecu.eraseCommands.contains(0))
    }

    // ---- phase 3: real write -----------------------------------------------------------

    @Test fun realWriteIsRefusedUnlessUnlocked() {
        val r = setUp(rom())
        val out = r.flasher.run(FlashRom("x.bin", edited(rom(), 9), null), FlashMode.WRITE).failed()
        assertTrue(out.message.contains("Bench testing"))
        assertEquals(0, r.ecu.connects)
    }

    @Test fun realWriteWritesOnlyTheChangedBlocksAndResetsLast() {
        val car = rom()
        val file = edited(car, 9, 11)
        val r = setUp(car)
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertTrue(out.summary, out.summary.contains("verified"))
        assertArrayEquals(file, r.ecu.flash)
        assertEquals(listOf(9, 11), r.ecu.erases)
        assertTrue(r.ecu.erases.all { it >= Sh7058.FIRST_WRITABLE })
        assertEquals(2 * 0x20000 / 0x1000, r.ecu.commits.size)
        assertEquals(1, r.ecu.resets)
        assertTrue("reset after the final compare", r.indexOfReset() > r.lastCrcIndex())
        assertNull(r.journal.session)
    }

    @Test fun realWriteOfFb09UsesItsOwnSize() {
        val car = rom()
        val file = edited(car, 8)
        val r = setUp(car)
        r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertEquals(listOf(8), r.ecu.erases)
        assertEquals(0x18000 / 0x1000, r.ecu.commits.size)
        assertArrayEquals(file, r.ecu.flash)
    }

    @Test fun dropMidDataMessageIsRecoveredWithFiller() {
        val car = rom()
        val file = edited(car, 12)
        val r = setUp(car)
        r.ecu.faults += Fault.Cut(30, r.ecu.nth(100) { it.size > 9 && it[4].toInt() == Kernel.WRITE_BUFFER })
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertTrue(out.log.any { it.contains("filler") })
        assertArrayEquals(file, r.ecu.flash)
        assertFalse(r.ecu.erases.contains(0))
        assertEquals(1, r.ecu.uploads) // the kernel was found again, not uploaded again
        assertEquals(listOf(12, 12), r.ecu.erases) // the block was started again
    }

    @Test fun dropMidEraseIsFinishedWithTheEraseItself() {
        val car = rom()
        val file = edited(car, 13)
        val r = setUp(car)
        r.ecu.faults += Fault.Cut(0, r.ecu.nth(1) { it.size > 4 && it[4].toInt() == Kernel.ERASE_BLOCK })
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertTrue(out.log.any { it.contains("journal") })
        assertArrayEquals(file, r.ecu.flash)
        assertTrue(r.ecu.erases.all { it == 13 })
    }

    @Test fun dropMidCommitAndLostRepliesAreRecovered() {
        val car = rom()
        for (fault in listOf<(SimulatedEcu) -> Fault>(
            { e -> Fault.Cut(0, e.nth(5) { it.size > 4 && it[4].toInt() == Kernel.COMMIT_BUFFER }) },
            { e -> Fault.Cut(1, e.nth(5) { it.size > 4 && it[4].toInt() == Kernel.COMMIT_BUFFER }) },
            { e -> Fault.DropAfter(e.nth(5) { it.size > 4 && it[4].toInt() == Kernel.COMMIT_BUFFER }) },
            { e -> Fault.DropBefore(e.nth(2) { it.size > 4 && it[4].toInt() == Kernel.ERASE_BLOCK }) },
            { e -> Fault.DropAfter(e.nth(10) { it.size > 4 && it[4].toInt() == Kernel.CRC }) },
        )) {
            val file = edited(car, 10, 14)
            val r = setUp(car)
            r.ecu.faults += fault(r.ecu)
            r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
            assertArrayEquals(file, r.ecu.flash)
            assertTrue(r.ecu.erases.all { it >= Sh7058.FIRST_WRITABLE })
        }
    }

    /** A journal whose in-flight record was lost (another phone, app data cleared): the session is all it knows. */
    private class ForgetfulJournal : FlashJournal {
        private val inner = MemoryJournal()
        override val session: FlashJournal.Session? get() = inner.session
        override val inflight: ByteArray? get() = null
        override fun begin(session: FlashJournal.Session) = inner.begin(session)
        override fun setInflight(payload: ByteArray?) {}
        override fun end() = inner.end()
    }

    @Test fun lostJournalStillNeverErasesTheBootloader() {
        val car = rom()
        val file = edited(car, 10)
        val r = setUp(car, ForgetfulJournal())
        // The erase of FB11 is cut after its first frame; recovery doesn't know it, so it sends filler,
        // which finishes it as an erase of FB16. The compare then finds FB16 blank and rewrites it too.
        r.ecu.faults += Fault.Cut(0, r.ecu.nth(1) { it.size > 4 && it[4].toInt() == Kernel.ERASE_BLOCK })
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertTrue(out.log.any { it.contains("filler") })
        assertFalse("FB01 was never erased", r.ecu.erases.contains(0))
        assertTrue(r.ecu.erases.contains(15))
        assertTrue(r.ecu.erases.all { it >= Sh7058.FIRST_WRITABLE })
        assertArrayEquals(file, r.ecu.flash)
    }

    @Test fun fillerCompletingAnEraseHitsFb16NotFb01() {
        val car = rom()
        // Leave a kernel running with its flash unlocked: a write whose block won't program.
        val r = setUp(car)
        r.ecu.stuck += 9
        r.flasher.run(FlashRom("x.bin", edited(car, 9), null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertTrue(r.ecu.kernelRunning)
        val cutErase = { Fault.Cut(0) { it.size > 4 && it[4].toInt() == Kernel.ERASE_BLOCK } }

        r.ecu.faults += cutErase()
        runCatching { r.ecu.connect().request(Kernel.erase(0x40000), 1000) }
        r.ecu.connect().sendRawFrames(Recovery.fillerFrames())
        assertEquals(15, r.ecu.eraseCommands.last()) // 0x0E0000 = FB16

        // Whereas zero filler (0xFF too) would have finished it as an erase of FB01: the kernel bug.
        r.ecu.faults += cutErase()
        runCatching { r.ecu.connect().request(Kernel.erase(0x40000), 1000) }
        r.ecu.connect().sendRawFrames(listOf(ByteArray(8).also { it[0] = 0x21 }))
        assertEquals(0, r.ecu.eraseCommands.last())
    }

    @Test fun powerLossMidWriteCanBeFinishedLater() {
        val car = rom()
        val file = edited(car, 11)
        val journal = MemoryJournal()
        val r = setUp(car, journal)
        r.ecu.target = file
        r.ecu.faults += Fault.PowerLoss(r.ecu.nth(3) { it.size > 4 && it[4].toInt() == Kernel.COMMIT_BUFFER })
        val first = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertTrue(first.erased)
        assertTrue(first.guidance, first.guidance.startsWith("LEAVE THE IGNITION ON"))
        assertFalse(r.ecu.kernelRunning)
        assertNotNull(journal.session)
        // Resume: the ECU's program is broken, so it doesn't give its ids; the journal says it's this ROM.
        val again = Flasher({ r.ecu.connect() }, kernelBin(), journal, sleep = {})
            .run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertTrue(again.log.any { it.contains("interrupted flash of this same ROM") })
        assertArrayEquals(file, r.ecu.flash)
        assertEquals(2, r.ecu.uploads)
        assertNull(journal.session)
    }

    @Test fun afterPowerLossADifferentRomIsNotAccepted() {
        val car = rom()
        val file = edited(car, 11)
        val journal = MemoryJournal()
        val r = setUp(car, journal)
        r.ecu.target = file
        r.ecu.faults += Fault.PowerLoss(r.ecu.nth(3) { it.size > 4 && it[4].toInt() == Kernel.COMMIT_BUFFER })
        r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        val other = edited(car, 12)
        val out = Flasher({ r.ecu.connect() }, kernelBin(), journal, sleep = {})
            .run(FlashRom("y.bin", other, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertTrue(out.message, out.message.contains("CAL ID"))
    }

    @Test fun failedVerifyNeverResets() {
        val car = rom()
        val file = edited(car, 10)
        val r = setUp(car)
        r.ecu.stuck += 10
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertFalse(r.resetSent())
        assertEquals(0, r.ecu.resets)
        assertTrue(out.erased)
        assertTrue(out.kernelRunning)
        assertTrue(out.guidance.startsWith("LEAVE THE IGNITION ON"))
        assertTrue(r.ecu.kernelRunning)
        assertNotNull(r.journal.session)
    }

    @Test fun compareAfterAnUnfinishedWriteDoesNotReset() {
        val car = rom()
        val file = edited(car, 10)
        val r = setUp(car)
        r.ecu.stuck += 10
        r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        for (mode in listOf(FlashMode.COMPARE, FlashMode.TEST_WRITE)) {
            val out = Flasher({ r.ecu.connect() }, kernelBin(), r.journal, sleep = {}).run(FlashRom("x.bin", file, null), mode).failed()
            assertTrue(out.message, out.message.contains("part-way through a write"))
            assertEquals(0, r.ecu.resets)
            assertTrue(r.ecu.kernelRunning)
        }
    }

    @Test fun batterySaggingMidWriteStopsBetweenBlocks() {
        val car = rom()
        val file = edited(car, 9, 10)
        val r = setUp(car)
        r.ecu.volts.addAll(listOf(12.9, 12.8, 11.7))
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertTrue(out.message, out.message.contains("11.70 V"))
        assertEquals(listOf(9), r.ecu.erases)
        assertFalse(r.resetSent())
        assertTrue(out.guidance.startsWith("LEAVE THE IGNITION ON"))
    }

    @Test fun unpluggedForGoodLeavesTheKernelRunning() {
        val car = rom()
        val file = edited(car, 9)
        val r = setUp(car)
        r.ecu.faults += Fault.Unplugged(r.ecu.nth(40) { it.size > 4 && it[4].toInt() == Kernel.WRITE_BUFFER })
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).failed()
        assertTrue(out.message, out.message.contains("reconnect"))
        assertTrue(out.erased)
        assertTrue(r.ecu.kernelRunning)
        assertEquals(0, r.ecu.resets)
    }

    @Test fun reconnectRetriesWhenTheCableComesBackSlowly() {
        val car = rom()
        val file = edited(car, 9)
        val r = setUp(car)
        val firstErase = r.ecu.nth(1) { it.size > 4 && it[4].toInt() == Kernel.ERASE_BLOCK }
        // The drop, then the first reconnects fail while the phone finds the cable again.
        r.ecu.faults += Fault.DropBefore { b -> firstErase(b).also { if (it) r.ecu.connectFailures = 3 } }
        val out = r.flasher.run(FlashRom("x.bin", file, null), FlashMode.WRITE, realWriteUnlocked = true).done()
        assertArrayEquals(file, r.ecu.flash)
        assertTrue(out.log.any { it.contains("Reconnect 3") })
    }

    @Test fun fileJournalSurvivesARestart() {
        val dir = Files.createTempDirectory("rrflash").toFile()
        val f = File(dir, "flash-journal.txt")
        val j = FileJournal(f)
        assertNull(j.session)
        j.begin(FlashJournal.Session("ABCD", "edited.bin", FlashMode.WRITE, 42L, erasing = true))
        j.setInflight(Kernel.erase(0x20000))
        val k = FileJournal(f)
        assertEquals(FlashJournal.Session("ABCD", "edited.bin", FlashMode.WRITE, 42L, erasing = true), k.session)
        assertArrayEquals(Kernel.erase(0x20000), k.inflight)
        k.end()
        assertNull(FileJournal(f).session)
        assertFalse(f.exists())
        dir.deleteRecursively()
    }
}
