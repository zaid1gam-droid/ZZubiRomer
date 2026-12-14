package dev.zzubiromer.flash

import dev.zzubiromer.transport.LinkException
import java.security.MessageDigest

/** What a run does. Only [WRITE] erases anything, and it is refused unless unlocked for bench testing. */
enum class FlashMode(val label: String) {
    /** Copies the ECU's whole ROM out, checked block by block against the kernel's CRCs. No ROM file needed. */
    READ("Read"),
    /** Phase 1: log in, upload the kernel, CRC-compare the 16 blocks with the ROM, reset. */
    COMPARE("Compare"),
    /** Phase 2: everything a write does, with the kernel's flash locked (0x21): nothing is erased or written. */
    TEST_WRITE("Test write"),
    /** Phase 3: the real write. Bench testing only. */
    WRITE("Write"),
}

/** A ROM file to compare with or write to the ECU. */
class FlashRom(val name: String, val bytes: ByteArray, /** From the ROM's definition; null if it doesn't say. */ val ecuId: String?) {
    val sha256: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
    val calId: String? = Sh7058.calId(bytes)
}

/** One erase block's CRC in the ECU (null if not read yet) and in the ROM file. */
data class BlockCrc(val block: Sh7058.Block, val ecu: Int?, val rom: Int) {
    val same: Boolean get() = ecu == rom
}

/** What the ECU definitions say about a ROM: whether its ECU is the kind the kernel is for, and the car or the other kind. */
data class EcuType(val supported: Boolean, val text: String)

/** The ids of an ECU whose ROM the definitions don't list. The user can confirm its type and read it anyway. */
data class UnlistedEcu(val calId: String?, val ecuId: String?)

sealed class FlashOutcome {
    abstract val log: List<String>

    data class Done(val mode: FlashMode, val summary: String, val blocks: List<BlockCrc>, override val log: List<String>,
        /** The ROM read from the ECU ([FlashMode.READ] only). */
        val image: ByteArray? = null) : FlashOutcome()

    data class Failed(
        val message: String,
        /** What to do now, above all whether to leave the ignition on. */
        val guidance: String,
        /** Something was erased: the ECU may not start until a write completes. */
        val erased: Boolean,
        /** The kernel was seen running, so Resume can carry on without logging in again. */
        val kernelRunning: Boolean,
        val blocks: List<BlockCrc>,
        override val log: List<String>,
        /** Set when a read stopped only because the ROM isn't in the definitions. */
        val unlisted: UnlistedEcu? = null,
    ) : FlashOutcome()
}

interface FlashListener {
    fun step(text: String) {}
    /** 0..1, or null for "busy". */
    fun progress(fraction: Float?) {}
    fun log(line: String) {}
    fun blocks(blocks: List<BlockCrc>) {}
}

/**
 * Compares, test-writes or writes a ROM over CAN to a Subaru Denso SH7058S ECU (2007+ 32-bit, e.g.
 * a 2014 EDM STI, AZ1N100M) with FastECU's kernel: FastECU's "subarucan" method
 * (flash_ecu_subaru_denso_sh7058_can.cpp at 2b78301, GPL v3), with these rules on top:
 *
 *  - only the exact 16-block table; FB01–FB08 are never erased, and every erase address is checked;
 *  - the ECU's CAL ID and ECU ID must match the ROM, and so must FB01–FB08 before anything is written;
 *  - a write doesn't start below [MIN_START_VOLTS], nor anything else below [MIN_READ_VOLTS], and no block is started below [MIN_BLOCK_VOLTS];
 *  - after a drop it reconnects, finds the running kernel (un-sticking it if needed, see [Recovery]),
 *    compares again and rewrites only the blocks that differ;
 *  - the reset is only sent once the final compare has passed.
 */
class Flasher(
    /** Opens a fresh connection to the cable; called again after a drop. */
    private val connect: () -> FlashLink,
    private val kernel: ByteArray,
    private val journal: FlashJournal,
    private val listener: FlashListener = object : FlashListener {},
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val cancelled: () -> Boolean = { false },
) {
    private val logLines = ArrayList<String>()
    private var blocks: List<BlockCrc> = emptyList()
    private var kernelSeen = false
    private var erased = false
    private var resetSent = false

    /** Every message sent to the ECU, for tests. */
    internal val sent = ArrayList<ByteArray>()

    private fun log(s: String) { logLines += s; listener.log(s) }
    private fun step(s: String) { log(s); listener.step(s) }

    private class Stop(message: String, val guidance: String? = null, val unlisted: UnlistedEcu? = null) : Exception(message)

    fun run(rom: FlashRom, mode: FlashMode, realWriteUnlocked: Boolean = false): FlashOutcome {
        try {
            checkRom(rom)
            if (mode == FlashMode.WRITE && !realWriteUnlocked) {
                throw Stop("Writing is switched off. Turn on Bench testing first; it is for a spare ECU on the bench, not the car.",
                    "Nothing was sent to the ECU.")
            }
            checkKernelImage()
        } catch (e: Stop) {
            return failed(e.message!!, e.guidance ?: "Nothing was sent to the ECU.")
        }
        log("${mode.label}: ${rom.name}, CAL ID ${rom.calId}, SHA-256 ${rom.sha256.take(16)}…")
        // An earlier write that started erasing and didn't finish: every failure now needs the strong advice.
        if (journal.session?.erasing == true) {
            erased = true
            log("An earlier write of ${journal.session?.romName} didn't finish")
        }

        var baseline: List<BlockCrc>? = null
        return attempts(mode) { link, first -> runOnce(link, rom, mode, allowLogin = first, baselineIn = baseline) { baseline = it } }
    }

    /**
     * Reads the ECU's whole ROM. [ecuType] gives what the ECU definitions say about a CAL ID, or null
     * if they don't list it: the kernel is only made for an SH7058 flashed over CAN. A listed ECU of
     * another type is always refused. An unlisted one is refused with [FlashOutcome.Failed.unlisted]
     * set, and read only if [confirmed] is that same ECU: the user said it's the right type.
     * Nothing is erased or written, and the kernel's flash stays locked.
     */
    fun read(confirmed: UnlistedEcu? = null, ecuType: (String) -> EcuType?): FlashOutcome {
        try {
            checkKernelImage()
        } catch (e: Stop) {
            return failed(e.message!!, "Nothing was sent to the ECU.")
        }
        if (journal.session?.erasing == true) {
            erased = true
            return failed("An earlier write of ${journal.session?.romName} didn't finish. Finish it before reading the ECU.", guidance(FlashMode.READ))
        }
        log("Read: copying the ECU's ROM")
        val copy = RomCopy()
        return attempts(FlashMode.READ) { link, first -> readOnce(link, copy, confirmed, ecuType, allowLogin = first) }
    }

    /** Runs [body] with a connection, again after each drop, and turns what stops it into a failure. */
    private fun attempts(mode: FlashMode, body: (FlashLink, first: Boolean) -> FlashOutcome): FlashOutcome {
        var link: FlashLink? = try {
            connect()
        } catch (e: Exception) {
            return failed("Couldn't open the cable: ${e.message}", if (erased) guidance(mode) else "Nothing was sent to the ECU.")
        }
        var tries = 0
        try {
            while (true) {
                try {
                    if (link == null) link = connect()
                    // Logging in again after a drop could catch the bootloader half-way: only the first try logs in.
                    return body(link, tries == 0)
                } catch (e: LinkException) {
                    log("Connection problem: ${e.message}")
                    runCatching { link?.close() }
                    link = null
                    tries++
                    if (tries > MAX_RESUMES) throw Stop("The connection dropped $tries times: ${e.message}")
                    step("Connection lost. LEAVE THE IGNITION ON. Reconnecting (try $tries of $MAX_RESUMES)…")
                    listener.progress(null)
                    link = reconnect() ?: throw Stop("Couldn't reconnect to the cable: ${e.message}")
                }
            }
        } catch (e: Stop) {
            return failed(e.message!!, e.guidance ?: guidance(mode), e.unlisted)
        } catch (e: Kernel.Refused) {
            return failed(e.message!!, guidance(mode))
        } catch (e: Kernel.BadReply) {
            return failed(e.message!!, guidance(mode))
        } catch (e: IllegalStateException) {
            // A broken rule (check()): stop at once.
            return failed("Stopped by a safety check: ${e.message}", guidance(mode))
        } finally {
            runCatching { link?.close() }
        }
    }

    private fun reconnect(): FlashLink? {
        repeat(RECONNECT_TRIES) { i ->
            sleep(RECONNECT_WAIT_MS)
            if (cancelled()) return null
            try {
                return connect()
            } catch (e: Exception) {
                log("Reconnect ${i + 1}: ${e.message}")
            }
        }
        return null
    }

    // ---- checks before touching the car ------------------------------------------------

    private fun checkRom(rom: FlashRom) {
        if (rom.bytes.size != Sh7058.ROM_SIZE) throw Stop("The ROM is ${rom.bytes.size} bytes; an SH7058 ROM is exactly 1 MB (1,048,576 bytes).")
        if (rom.calId == null) throw Stop("The ROM has no CAL ID at 0x2004, so it isn't a Subaru SH7058 ROM this app can flash.")
    }

    private fun checkKernelImage() {
        val sha = MessageDigest.getInstance("SHA-256").digest(kernel).joinToString("") { "%02X".format(it) }
        if (sha != KERNEL_SHA256) throw Stop("The flashing kernel in the app isn't the expected one (SHA-256 $sha).")
    }

    private fun checkVoltage(link: FlashLink, min: Double, what: String) {
        val v = link.batteryVolts()
        log("Battery %.2f V".format(v))
        if (v < min) throw Stop(
            "The battery is at %.2f V; %s needs at least %.2f V. Connect a battery charger or support unit (not a jump pack) and try again.".format(v, what, min),
        )
    }

    // ---- one attempt (a resume after a drop is another attempt) -------------------------

    private fun runOnce(link: FlashLink, rom: FlashRom, mode: FlashMode, allowLogin: Boolean, baselineIn: List<BlockCrc>?, keepBaseline: (List<BlockCrc>) -> Unit): FlashOutcome {
        checkVoltage(link, if (mode == FlashMode.WRITE) MIN_START_VOLTS else MIN_READ_VOLTS, "starting")

        val resumed = findKernel(link)
        if (!resumed) {
            if (!allowLogin) throw Stop(
                if (kernelSeen) "The kernel isn't answering any more, so it isn't safe to go on."
                else "The connection dropped while logging in to the ECU.",
            )
            loginAndUpload(link, rom)
        }
        // From here a drop can leave the kernel waiting for half a message: note that a session is
        // running, so the next try knows to un-stick it.
        // A read or compare of something else that was left open isn't this run; an unfinished write is kept.
        if (journal.session.let { it == null || (!it.erasing && it.romSha256 != rom.sha256) }) {
            journal.begin(FlashJournal.Session(rom.sha256, rom.name, mode, System.currentTimeMillis()))
        }

        // A kernel that was already running may have been unlocked by an earlier session.
        if (resumed && mode != FlashMode.WRITE) runCatching { flashMode(link, realWrite = false) }
            .onFailure { log("Couldn't lock the kernel's flash: ${it.message}") }

        step("Comparing the ECU with the ROM…")
        val before = compare(link, rom)
        val baseline = baselineIn ?: before.also(keepBaseline)
        val boot = before.filter { it.block.protected && !it.same }
        if (boot.isNotEmpty()) {
            val names = boot.joinToString { it.block.name }
            if (mode == FlashMode.COMPARE) log("$names differ from the ROM: this ROM isn't for this ECU's bootloader, so it can't be written from the phone.")
            else throw Stop("$names (the bootloader area) differ from the ROM. This ROM isn't for this ECU, or the ECU has a different bootloader: nothing was written.")
        }
        val differ = before.filter { !it.same }

        if (mode == FlashMode.COMPARE) {
            if (cancelled()) throw Stop("Stopped.")
            val result = if (differ.isEmpty()) "The ECU matches the ROM: all 16 blocks are the same."
            else "${differ.size} of 16 blocks differ: ${differ.joinToString { it.block.name }}."
            val summary = result + finishWithReset(link, before, verifiedWrite = false)
            step(summary)
            return FlashOutcome.Done(mode, summary, blocks, logLines.toList())
        }

        // ---- test write / write ----
        val realWrite = mode == FlashMode.WRITE
        val plan = differ.map { it.block }
        plan.forEach { check(!it.protected) { "${it.name} is in the plan" } }
        if (plan.isEmpty()) {
            val summary = "Nothing to ${if (realWrite) "write" else "test"}: the ECU already matches the ROM." +
                (if (realWrite) "" else " Only blocks that differ are test-written.") +
                finishWithReset(link, before, verifiedWrite = realWrite)
            step(summary)
            return FlashOutcome.Done(mode, summary, blocks, logLines.toList())
        }
        log("To ${if (realWrite) "write" else "test-write"}: ${plan.joinToString { it.name }}")

        val maxMsg = SubaruCrypto.u32(Kernel.data(send(link, Kernel.maxMessage(), MEDIUM_MS), Kernel.MAX_MESSAGE), 0)
        val maxBlk = SubaruCrypto.u32(Kernel.data(send(link, Kernel.maxBlock(), MEDIUM_MS), Kernel.MAX_BLOCK), 0)
        if (maxMsg != Sh7058.MESSAGE_SIZE || maxBlk != Sh7058.BUFFER_SIZE) {
            throw Stop("The kernel's buffer sizes (0x%X, 0x%X) aren't the expected 0x200 and 0x1000.".format(maxMsg, maxBlk))
        }
        flashMode(link, realWrite)
        log(if (realWrite) "Flash unlocked (0x20): REAL WRITE" else "Flash locked (0x21): test write, nothing is erased or written")

        val total = plan.sumOf { it.length }.toFloat()
        var done = 0
        for (block in plan) {
            if (cancelled()) throw Stop("Stopped before ${block.name}.")
            checkVoltage(link, MIN_BLOCK_VOLTS, "the next block")
            writeBlock(link, rom, block, realWrite) { bytes ->
                listener.progress((done + bytes) / total)
            }
            done += block.length
        }

        step("Checking the result…")
        val after = compare(link, rom)
        if (realWrite) {
            val bad = after.filter { !it.same }
            if (bad.isNotEmpty()) throw Stop("After writing, ${bad.joinToString { it.block.name }} still differ from the ROM.")
        } else {
            val changed = after.filter { a -> baseline.first { it.block == a.block }.ecu != a.ecu }
            if (changed.isNotEmpty()) throw Stop(
                "Test write changed ${changed.joinToString { it.block.name }}: that must never happen. Don't switch off; save the log and get help.",
                "LEAVE THE IGNITION ON. Something was written in a test write. The kernel is still running.",
            )
        }
        val result = if (realWrite) "Written and verified: ${plan.joinToString { it.name }}."
        else "Test write passed: ${plan.size} block(s) sent and checked by the kernel, flash unchanged."
        val summary = result + finishWithReset(link, after, verifiedWrite = realWrite)
        step(summary)
        listener.progress(1f)
        return FlashOutcome.Done(mode, summary, blocks, logLines.toList())
    }

    // ---- reading the ROM ------------------------------------------------------------------

    /** What has been read so far, kept over a drop so it carries on where it stopped. */
    private class RomCopy {
        val image = ByteArray(Sh7058.ROM_SIZE)
        val have = BooleanArray(Sh7058.ROM_SIZE / PAGE_SIZE)
        /** Blocks whose CRC matched the kernel's. */
        val checked = arrayOfNulls<BlockCrc>(Sh7058.BLOCKS.size)
        /** A kernel someone else started was already running: there could be an unfinished flash. */
        var foreignKernel = false
    }

    private fun readOnce(link: FlashLink, copy: RomCopy, confirmed: UnlistedEcu?, ecuType: (String) -> EcuType?, allowLogin: Boolean): FlashOutcome {
        checkVoltage(link, MIN_READ_VOLTS, "starting")
        if (findKernel(link)) {
            if (journal.session == null) copy.foreignKernel = true
            runCatching { flashMode(link, realWrite = false) }.onFailure { log("Couldn't lock the kernel's flash: ${it.message}") }
        } else {
            if (!allowLogin) throw Stop(
                if (kernelSeen) "The kernel isn't answering any more, so the read can't go on."
                else "The connection dropped while logging in to the ECU.",
            )
            loginAndUpload(link, null) { calId, ecuId -> checkReadable(calId, ecuId, confirmed, ecuType) }
        }
        if (journal.session?.mode != FlashMode.READ) journal.begin(FlashJournal.Session("", "the ECU's ROM", FlashMode.READ, System.currentTimeMillis()))

        for (b in Sh7058.BLOCKS) {
            if (copy.checked[b.index] == null) copy.checked[b.index] = readBlock(link, b, copy)
            showRead(copy)
        }

        val calId = Sh7058.calId(copy.image)
        log("Read ${copy.image.size} bytes, CAL ID ${calId ?: "(none at 0x2004)"}, every block's CRC matches the ECU's")
        val blank = blocks.filter { it.ecu == blankCrc(it.block.length) }
        val summary = "The ECU's ROM was read and checked: all 16 blocks match."
        if (copy.foreignKernel && blank.isNotEmpty()) {
            // Another tool may be part-way through a write; a reset would end its kernel.
            log("A kernel was already running and ${blank.joinToString { it.block.name }} is blank, so the ECU wasn't restarted")
            journal.end()
            return FlashOutcome.Done(FlashMode.READ, "$summary It wasn't restarted: another tool's kernel was running and " +
                "${blank.joinToString { it.block.name }} is blank. If that tool was flashing, finish it first; if not, switch the ignition off for 10 seconds.",
                blocks, logLines.toList(), copy.image)
        }
        // The ROM is complete: a cable pulled out during the restart mustn't lose it.
        val restarted = try {
            reset(link)
        } catch (e: LinkException) {
            log("The connection dropped during the restart: ${e.message}")
            false
        }
        journal.end()
        val end = summary + restartText(restarted)
        step(end)
        listener.progress(1f)
        return FlashOutcome.Done(FlashMode.READ, end, blocks, logLines.toList(), copy.image)
    }

    private fun showRead(copy: RomCopy) {
        blocks = Sh7058.BLOCKS.map { copy.checked[it.index] ?: BlockCrc(it, null, 0) }
        listener.blocks(blocks)
    }

    /** Reads one block a page at a time and checks it against the kernel's CRC; a wrong one is read again. */
    private fun readBlock(link: FlashLink, b: Sh7058.Block, copy: RomCopy): BlockCrc {
        repeat(READ_TRIES) { t ->
            step("Reading ${b.name} (${b.index + 1} of 16)…")
            for (a in b.start until b.end step PAGE_SIZE) {
                val page = a / PAGE_SIZE
                if (copy.have[page]) continue
                if (cancelled()) stopRead(link, copy)
                readPage(link, a).copyInto(copy.image, a)
                copy.have[page] = true
                listener.progress(copy.have.count { it } / copy.have.size.toFloat())
            }
            val data = Kernel.data(send(link, Kernel.crc(b.start, b.length), EXTRA_LONG_MS), Kernel.CRC)
            if (data.size < 4) throw Kernel.BadReply("Short CRC reply for ${b.name}")
            val got = BlockCrc(b, SubaruCrypto.u32(data, 0), SubaruCrypto.crc32(copy.image, b.start, b.length))
            log("%s  ECU CRC %08X  read %08X  %s".format(b.name, got.ecu, got.rom, if (got.same) "OK" else "WRONG"))
            if (got.same) return got
            copy.have.fill(false, b.start / PAGE_SIZE, b.end / PAGE_SIZE)
            if (t < READ_TRIES - 1) log("${b.name} didn't come across right: reading it again")
        }
        throw Stop("${b.name} couldn't be read correctly after $READ_TRIES tries, so nothing was saved. Check the cable and its adapter.")
    }

    private fun readPage(link: FlashLink, address: Int): ByteArray {
        var why = ""
        repeat(READ_TRIES) {
            try {
                val data = Kernel.data(send(link, Kernel.read(address, PAGE_SIZE), WRITE_MS), Kernel.READ_AREA)
                if (data.size == PAGE_SIZE) return data
                why = "${data.size} bytes instead of $PAGE_SIZE"
            } catch (e: Kernel.BadReply) {
                why = e.message!!
            }
            log("Reading 0x%05X: %s".format(address, why) + link.replyShape())
        }
        throw Kernel.BadReply("The ECU's reply at 0x%05X was wrong $READ_TRIES times: %s".format(address, why))
    }

    /** Stop was pressed. Nothing was changed, so the ECU can go back to its own program, unless the kernel isn't ours. */
    private fun stopRead(link: FlashLink, copy: RomCopy): Nothing {
        if (copy.foreignKernel) throw Stop("Stopped.")
        val restarted = reset(link)
        journal.end()
        throw Stop("Stopped.", if (restarted) "Nothing was written, and the ECU was restarted. Switch the ignition OFF for 10 seconds before starting the car."
            else "Nothing was written. The ECU didn't confirm the restart: switch the ignition OFF for 10 seconds before starting the car.")
    }

    // ---- kernel detection and recovery -----------------------------------------------

    /** True if the kernel answers (after un-sticking it if a session was running). */
    private fun findKernel(link: FlashLink): Boolean {
        step("Looking for a running kernel…")
        kernelId(link)?.let { return true }
        if (journal.session == null) return false
        // A flash was running: the kernel may be stuck in the middle of a message.
        for (round in 1..FLUSH_ROUNDS) {
            val frames = Recovery.flushFrames(journal.inflight)
            log("No answer; sending ${frames.size} CAN frame(s) to finish a cut-off message" +
                (journal.inflight?.let { " (the journal's ${Kernel.hex(it, 9)})" } ?: " (filler)") + ", round $round")
            link.sendRawFrames(frames)
            sleep(300)
            kernelId(link)?.let { journal.setInflight(null); return true }
            // The journal's message has been finished now; any later round uses filler.
            journal.setInflight(null)
        }
        return false
    }

    private fun kernelId(link: FlashLink): String? {
        val reply = try {
            send(link, Kernel.id(), LONG_MS)
        } catch (e: LinkException) {
            if (e is dev.zzubiromer.transport.CableException) throw e
            return null
        }
        val data = try { Kernel.data(reply, Kernel.ID) } catch (e: Exception) { return null }
        val id = String(data, Charsets.ISO_8859_1).trimEnd('\u0000', ' ')
        if (!id.startsWith(Kernel.ID_PREFIX)) throw Stop("Something else is running in the ECU (\"$id\"), not FastECU's kernel.")
        if (!kernelSeen) log("Kernel: $id")
        kernelSeen = true
        return id
    }

    // ---- bootloader: identity, security access, kernel upload --------------------------

    /** Before a read logs in: is this an ECU the kernel is for? */
    private fun checkReadable(calId: String?, ecuId: String?, confirmed: UnlistedEcu?, ecuType: (String) -> EcuType?) {
        if (calId == null && ecuId == null) throw Stop("The ECU didn't give its CAL ID or ECU ID. Is the ignition on?",
            "Nothing was sent to the ECU's flash. Check the ignition is ON (engine off) and the cable is in, then try again.")
        val type = calId?.let(ecuType)
        if (type?.supported == true) { log("Known ECU: ${type.text}"); return }
        if (type != null) throw Stop("The ECU's CAL ID is $calId, which the ECU definitions list as ${type.text}. This app can only read SH7058 ECUs flashed over CAN.",
            "Nothing was sent to the ECU's flash.")
        val ecu = UnlistedEcu(calId, ecuId)
        if (ecu != confirmed) throw Stop(
            if (calId == null) "The ECU (ECU ID $ecuId) didn't give its CAL ID, so the app can't tell which type it is."
            else "The ECU's CAL ID is $calId, which isn't in the ECU definitions, so the app can't tell which type it is.",
            "Nothing was sent to the ECU's flash. If you know it's an SH7058 flashed over CAN, press Read anyway.", ecu)
        log("Not in the ECU definitions: reading it because the user confirmed it's an SH7058 flashed over CAN")
    }

    /** [rom] is what the ECU must match; null for a read, where [check] decides from the CAL ID and ECU ID instead. */
    private fun loginAndUpload(link: FlashLink, rom: FlashRom?, check: (String?, String?) -> Unit = { _, _ -> }) {
        step("Reading the ECU's ids…")
        val resuming = rom != null && journal.session?.romSha256 == rom.sha256
        val ecuId = obd(link, byteArrayOf(0xAA.toByte()))?.takeIf { it.size >= 9 && it[0] == 0xEA.toByte() }
            ?.let { r -> r.copyOfRange(4, 9).joinToString("") { "%02X".format(it) } }
        val calId = obd(link, byteArrayOf(0x09, 0x04))?.takeIf { it.size > 3 && it[0] == 0x49.toByte() && it[1] == 0x04.toByte() }
            ?.let { String(it, 3, it.size - 3, Charsets.ISO_8859_1).trim('\u0000', ' ', 'ÿ') }
        log("ECU ID ${ecuId ?: "(no answer)"}, CAL ID ${calId ?: "(no answer)"}")
        check(calId, ecuId)
        if (rom != null && calId != null && !calId.equals(rom.calId, ignoreCase = true)) {
            throw Stop("The ECU's CAL ID is $calId but the ROM's is ${rom.calId}. Open the ROM made for this ECU.", "Nothing was sent to the ECU's flash.")
        }
        if (rom != null && ecuId != null && rom.ecuId != null && rom.ecuId.isNotBlank() && !ecuId.equals(rom.ecuId, ignoreCase = true)) {
            throw Stop("The ECU's ID is $ecuId but the ROM's definition says ${rom.ecuId}. Open the ROM made for this ECU.", "Nothing was sent to the ECU's flash.")
        }
        if (rom != null && (calId == null || ecuId == null)) {
            // An ECU whose program was cut off mid-write only has its bootloader running, which
            // doesn't answer these. That's only acceptable when finishing the same ROM.
            if (!resuming) throw Stop(
                "The ECU didn't give its ${if (calId == null) "CAL ID" else "ECU ID"}, so the ROM can't be checked against it. Is the ignition on?",
                "Nothing was sent to the ECU's flash. Check the ignition is ON (engine off) and the cable is in, then try again.",
            )
            log("Going on without it: finishing an interrupted flash of this same ROM; FB01–FB08 are compared before writing")
        }

        step("Logging in to the bootloader…")
        val ext03 = obd(link, byteArrayOf(0x10, 0x03))?.let { it.size >= 2 && it[0] == 0x50.toByte() && it[1] == 0x03.toByte() } == true
        sleep(STEP_GAP_MS)
        val ext43 = obd(link, byteArrayOf(0x10, 0x43))?.let { it.size >= 2 && it[0] == 0x50.toByte() && it[1] == 0x43.toByte() } == true
        sleep(STEP_GAP_MS)
        val seedReply = obd(link, byteArrayOf(0x27, 0x01)) ?: throw Stop("The ECU didn't answer the security request (27 01).")
        if (seedReply.size < 6 || seedReply[0] != 0x67.toByte() || seedReply[1] != 0x01.toByte()) throw Stop("Security request refused: ${Kernel.hex(seedReply)}")
        val key = SubaruCrypto.keyForSeed(seedReply.copyOfRange(2, 6))
        sleep(STEP_GAP_MS)
        val keyReply = obd(link, byteArrayOf(0x27, 0x02) + key) ?: throw Stop("The ECU didn't answer the security key (27 02).")
        if (keyReply.size < 2 || keyReply[0] != 0x67.toByte() || keyReply[1] != 0x02.toByte()) {
            throw Stop("The ECU refused the security key (${Kernel.hex(keyReply)}). A COBB or EcuTek-flashed ECU uses another key; this app only does stock ones.")
        }
        log("Security access granted")
        sleep(STEP_GAP_MS)
        val session = if (ext03 || !ext43) 0x02 else 0x42
        val prog = obd(link, byteArrayOf(0x10, session.toByte())) ?: throw Stop("No answer to the programming session request.")
        if (prog.size < 2 || prog[0] != 0x50.toByte() || (prog[1] != 0x02.toByte() && prog[1] != 0x42.toByte())) throw Stop("Programming session refused: ${Kernel.hex(prog)}")

        step("Uploading the kernel…")
        val payload = SubaruCrypto.prepareKernel(kernel)
        val start = Kernel.LOAD_ADDRESS and 0xFFFFFF
        val req = byteArrayOf(0x34, 0x04, 0x33) + addr3(start) + addr3(payload.size)
        val dl = obd(link, req) ?: throw Stop("No answer to the download request.")
        if (dl.size < 2 || dl[0] != 0x74.toByte() || dl[1] != 0x20.toByte()) throw Stop("Download request refused: ${Kernel.hex(dl)}")
        val chunks = payload.size / 128
        for (i in 0 until chunks) {
            val r = obd(link, byteArrayOf(0xB6.toByte()) + addr3(start + i * 128) + payload.copyOfRange(i * 128, i * 128 + 128))
            if (r != null && r.isNotEmpty() && r[0] == 0x7F.toByte()) throw Stop("The bootloader refused kernel chunk ${i + 1}: ${Kernel.hex(r)}")
            listener.progress((i + 1f) / chunks)
        }
        sleep(STEP_GAP_MS)
        val exit = obd(link, byteArrayOf(0x37)) ?: throw Stop("No answer to the transfer exit.")
        if (exit.isEmpty() || exit[0] != 0x77.toByte()) throw Stop("Transfer exit refused: ${Kernel.hex(exit)}")
        sleep(100)
        val go = obd(link, byteArrayOf(0x31, 0x01, 0x02, 0x02, 0x02)) ?: throw Stop("No answer to starting the kernel.")
        if (go.isEmpty() || go[0] != 0x71.toByte()) throw Stop("Starting the kernel was refused: ${Kernel.hex(go)}")
        sleep(200)
        repeat(3) {
            if (kernelId(link) != null) return
            sleep(200)
        }
        throw Stop("The kernel was uploaded but doesn't answer.")
    }

    /** A bootloader/OBD request; null if nothing came back. */
    private fun obd(link: FlashLink, req: ByteArray): ByteArray? = try {
        send(link, req, BOOT_MS)
    } catch (e: LinkException) {
        if (e is dev.zzubiromer.transport.CableException) throw e
        null
    }

    // ---- kernel commands -----------------------------------------------------------

    private fun send(link: FlashLink, payload: ByteArray, timeoutMs: Long): ByteArray {
        sent += payload
        return link.request(payload, timeoutMs)
    }

    private fun flashMode(link: FlashLink, realWrite: Boolean) {
        val cmd = if (realWrite) Kernel.FLASH_ENABLE else Kernel.FLASH_DISABLE
        Kernel.data(send(link, Kernel.flashMode(realWrite), MEDIUM_MS), cmd)
    }

    private fun compare(link: FlashLink, rom: FlashRom): List<BlockCrc> {
        val out = ArrayList<BlockCrc>()
        blocks = Sh7058.BLOCKS.map { BlockCrc(it, null, SubaruCrypto.crc32(rom.bytes, it.start, it.length)) }
        listener.blocks(blocks)
        for ((i, b) in Sh7058.BLOCKS.withIndex()) {
            val data = Kernel.data(send(link, Kernel.crc(b.start, b.length), EXTRA_LONG_MS), Kernel.CRC)
            if (data.size < 4) throw Kernel.BadReply("Short CRC reply for ${b.name}")
            out += BlockCrc(b, SubaruCrypto.u32(data, 0), blocks[i].rom)
            blocks = out + blocks.drop(out.size)
            listener.blocks(blocks)
            listener.progress((i + 1) / 16f)
        }
        log(out.joinToString("\n", prefix = "Block  ECU CRC   ROM CRC\n") { "%s  %08X  %08X  %s".format(it.block.name, it.ecu, it.rom, if (it.same) "same" else "DIFFERENT") })
        return out
    }

    private fun writeBlock(link: FlashLink, rom: FlashRom, block: Sh7058.Block, realWrite: Boolean, progress: (Int) -> Unit) {
        val address = Sh7058.eraseAddress(block) // throws for FB01–FB08 or anything not in the table
        step("${if (realWrite) "Erasing" else "Test: erasing"} ${block.name}…")
        val erase = Kernel.erase(address)
        if (realWrite) {
            erased = true
            journal.session?.let { if (!it.erasing) journal.begin(it.copy(mode = FlashMode.WRITE, erasing = true)) }
        }
        journal.setInflight(erase)
        Kernel.data(send(link, erase, ERASE_MS), Kernel.ERASE_BLOCK)
        journal.setInflight(null)

        step("${if (realWrite) "Writing" else "Test: sending"} ${block.name}…")
        var chunk = block.start
        while (chunk < block.end) {
            for (off in 0 until Sh7058.BUFFER_SIZE step Sh7058.MESSAGE_SIZE) {
                val a = chunk + off
                Kernel.data(send(link, Kernel.writeBuffer(a, rom.bytes.copyOfRange(a, a + Sh7058.MESSAGE_SIZE)), WRITE_MS), Kernel.WRITE_BUFFER)
            }
            val crc = SubaruCrypto.crc32(rom.bytes, chunk, Sh7058.BUFFER_SIZE)
            val commit = Kernel.commit(chunk, crc, realWrite)
            journal.setInflight(commit)
            Kernel.data(send(link, commit, ERASE_MS), if (realWrite) Kernel.COMMIT_BUFFER else Kernel.VALIDATE_BUFFER)
            journal.setInflight(null)
            chunk += Sh7058.BUFFER_SIZE
            progress(chunk - block.start)
        }
        log("${block.name} ${if (realWrite) "written" else "test-written"}")
    }

    /**
     * The end of a run that went well: reset the ECU and close the journal, unless that could
     * leave it unable to start. A reset ends the kernel, so it's refused while an earlier write
     * is unfinished (the journal says erasing started and this run didn't verify a write) or any
     * block is blank in the ECU but not in the ROM.
     */
    private fun finishWithReset(link: FlashLink, ecu: List<BlockCrc>, verifiedWrite: Boolean): String {
        val blank = ecu.filter { it.ecu == blankCrc(it.block.length) && it.rom != it.ecu }
        val unfinished = journal.session?.erasing == true && !verifiedWrite
        if (blank.isNotEmpty() || unfinished) {
            erased = true
            throw Stop(
                "The ECU is part-way through a write" + (if (blank.isNotEmpty()) " (${blank.joinToString { it.block.name }} blank)" else "") +
                    ", so it wasn't restarted: the kernel is still running. Finish the write with Resume.",
            )
        }
        if (verifiedWrite) check(ecu.all { it.same }) { "reset before a verified write" }
        val restarted = reset(link)
        journal.end()
        return restartText(restarted)
    }

    private fun blankCrc(length: Int): Int = blankCrcs.getOrPut(length) { SubaruCrypto.crc32(ByteArray(length) { 0xFF.toByte() }) }
    private val blankCrcs = HashMap<Int, Int>()

    /**
     * Restarts the ECU; true once its own program answers again. The kernel resets straight after
     * queueing its reply, so the reply is often lost (in the car, 2026-12-13) and says nothing either way.
     */
    private fun reset(link: FlashLink): Boolean {
        step("Restarting the ECU…")
        resetSent = true
        try {
            if (Kernel.isResetReply(send(link, Kernel.RESET, MEDIUM_MS))) log("The kernel acknowledged the reset")
        } catch (e: LinkException) {
            if (e is dev.zzubiromer.transport.CableException) throw e
        }
        kernelSeen = false
        repeat(RESTART_TRIES) {
            sleep(500)
            try {
                // The CAL ID request: only the ECU's own program answers it, not the kernel or the bootloader.
                val r = send(link, byteArrayOf(0x09, 0x04), MEDIUM_MS)
                if (r.size > 3 && r[0] == 0x49.toByte() && r[1] == 0x04.toByte()) {
                    log("The ECU is running its own program again")
                    return true
                }
            } catch (e: dev.zzubiromer.transport.CableException) {
                log("The cable dropped while waiting for the ECU to restart")
                return false
            } catch (e: LinkException) {
                // still starting
            }
        }
        log("The ECU didn't answer after the restart")
        return false
    }

    /** What to do after a run, for the end of its result. */
    private fun restartText(restarted: Boolean) =
        if (restarted) " The ECU was restarted. Switch the ignition OFF for 10 seconds before starting the car, or a warning light " +
            "(such as the centre diff's) can stay on: the car's other control units lost contact with the ECU."
        else " The ECU didn't confirm the restart: switch the ignition OFF for 10 seconds before starting the car."
    // ---- outcome ------------------------------------------------------------------

    private fun guidance(mode: FlashMode): String = when {
        erased -> "LEAVE THE IGNITION ON. DON'T START THE CAR. Part of the ECU's flash has been erased, so it may not start until a " +
            "write finishes. The kernel keeps running while the ignition is on: reconnect the cable (or use another phone or a " +
            "laptop with FastECU) and press Resume. Keep a battery charger connected."
        kernelSeen -> "Leave the ignition ON for now. Nothing was ${if (mode == FlashMode.COMPARE || mode == FlashMode.READ) "written" else "erased or written"}; " +
            "the kernel is still running in the ECU's RAM. Press Retry, or to give up switch the ignition OFF for 10 seconds: " +
            "the ECU then starts normally."
        else -> "Nothing was written to the ECU. Leave the ignition ON and press Retry, or switch the ignition OFF for 10 seconds " +
            "and back on before trying again."
    }

    private fun failed(message: String, guidance: String, unlisted: UnlistedEcu? = null): FlashOutcome.Failed {
        log("FAILED: $message")
        log(guidance)
        return FlashOutcome.Failed(message, guidance, erased, kernelSeen, blocks, logLines.toList(), unlisted)
    }

    private fun addr3(a: Int) = byteArrayOf((a ushr 16).toByte(), (a ushr 8).toByte(), a.toByte())

    companion object {
        /** The ECU type a definition's <romid> gives; null if there's none or it doesn't say. */
        fun ecuType(romId: Map<String, String>?): EcuType? {
            val model = romId?.get("memmodel")?.trim().orEmpty()
            val method = romId?.get("flashmethod")?.trim().orEmpty()
            if (romId == null || model.isEmpty() || method.isEmpty()) return null
            return if (model.equals("SH7058", true) && method.equals("subarucan", true)) {
                EcuType(true, dev.zzubiromer.core.rom.RomDefinitionParser.carName(romId))
            } else {
                EcuType(false, "$model, flash method $method")
            }
        }

        const val KERNEL_ASSET = "flash/ssmk_can_tp_sh7058.bin"
        const val KERNEL_SHA256 = "65EFD454C3B1919CEA19615F5992983E97BB9CB28C76D42F397135308D2166FE"

        /** Below this, a write doesn't start (a resting battery under 12.5 V is half flat). */
        const val MIN_START_VOLTS = 12.5
        /** The same for a read, compare or test write, which change nothing (the user's choice, 2026-12-13). */
        const val MIN_READ_VOLTS = 12.2
        /** Checked again before each block; a little lower, as fans and lights pull it down. */
        const val MIN_BLOCK_VOLTS = 12.0

        /** How much is read at a time: what FastECU uses with this kernel (read_mem). */
        const val PAGE_SIZE = 0x400
        /** Tries for a page with a bad reply, and for a block whose CRC is wrong. */
        const val READ_TRIES = 3

        /** Half-second tries for the ECU's own program to answer after a restart. */
        const val RESTART_TRIES = 6

        const val MAX_RESUMES = 3
        const val RECONNECT_TRIES = 5
        const val RECONNECT_WAIT_MS = 2000L
        const val FLUSH_ROUNDS = 2

        // FastECU's timeouts (flash_ecu_subaru_denso_sh7058_can.h), a little longer for erase/commit.
        const val BOOT_MS = 2000L
        const val MEDIUM_MS = 500L
        const val LONG_MS = 800L
        const val WRITE_MS = 1500L
        const val EXTRA_LONG_MS = 3000L
        const val ERASE_MS = 5000L
        const val STEP_GAP_MS = 50L
    }
}
