package dev.zzubiromer.flash

import dev.zzubiromer.transport.CableException
import dev.zzubiromer.transport.LinkException

/**
 * A pretend 2014 STI ECU on the bench, for the flasher's tests: Denso's CAN bootloader (ids,
 * security access, kernel download) and FastECU's kernel, modelled on FastECU-kernels
 * cmd_parser.c and pl_flash_705x_180nm.c, faults included:
 *  - an erase address that isn't exactly a block start erases block 0 (platf_flash_eb);
 *  - a message cut off after its first frame leaves the kernel waiting for consecutive frames,
 *    ignoring everything else, until raw frames finish it;
 *  - writing flash that isn't erased only clears bits (and the kernel's memcmp then fails).
 * Faults are injected per request with [faults].
 */
class SimulatedEcu(initial: ByteArray, val calId: String = "AZ1N100M", val ecuId: String = "8B32783107") {
    val flash: ByteArray = initial.copyOf()
    private val original = initial.copyOf()
    /** What the ECU's own program needs to start; set by tests that power-cycle mid-write. */
    var target: ByteArray? = null

    // ---- what the tests look at ----
    /** Block indices really erased (flash unlocked). */
    val erases = ArrayList<Int>()
    /** Every erase command the kernel ran, locked or not, by block index. */
    val eraseCommands = ArrayList<Int>()
    val commits = ArrayList<Int>()
    val reads = ArrayList<Int>()
    /** Addresses whose reply gets a wrong byte, or loses its end: once for each time it's in the list. */
    val corruptReads = ArrayList<Int>()
    val shortReads = ArrayList<Int>()
    var resets = 0
    var uploads = 0
    var requests = 0
    var rawFrames = 0
    var connects = 0
    var flashEnabledEver = false

    // ---- set-up ----
    /** The reply to the reset never arrives, as in the car; or the reset doesn't work at all. */
    var resetReplyLost = false
    var resetFails = false
    val volts = ArrayDeque<Double>()
    var defaultVolts = 13.4
    /** Blocks whose cells won't program (a worn-out block): commits there fail. */
    val stuck = HashSet<Int>()
    var connectFailures = 0
    val faults = ArrayList<Fault>()

    sealed class Fault(val match: (ByteArray) -> Boolean) {
        /** The cable drops before the request goes out. */
        class DropBefore(match: (ByteArray) -> Boolean) : Fault(match)
        /** The ECU gets and runs the request; the reply is lost and the cable drops. */
        class DropAfter(match: (ByteArray) -> Boolean) : Fault(match)
        /** Only the first frame and [cfs] consecutive frames get through; then the cable drops. */
        class Cut(val cfs: Int, match: (ByteArray) -> Boolean) : Fault(match)
        /** The ECU runs the request, then the ignition is switched off and on. */
        class PowerLoss(match: (ByteArray) -> Boolean) : Fault(match)
        /** The cable is unplugged for good. */
        class Unplugged(match: (ByteArray) -> Boolean) : Fault(match)
    }

    /** Matches the [n]th request (1-based) for which [p] is true. */
    fun nth(n: Int, p: (ByteArray) -> Boolean): (ByteArray) -> Boolean {
        var seen = 0
        return { b -> p(b) && ++seen == n }
    }

    // ---- bootloader state ----
    private var session = 0
    private val seed = 0x3A5C71E2
    private var unlocked = false
    private var dlStart = -1
    private var dlBuf = ByteArray(0)
    private var dlDone = false
    var kernelRunning = false
        private set
    private var unplugged = false

    // ---- kernel state ----
    private var reflashEnabled = false
    private val buffer = ByteArray(Sh7058.BUFFER_SIZE)
    private var bufIndex = 0
    private var hung: ByteArray? = null
    private var hungHave = 0

    var kernelImage: ByteArray = ByteArray(0)

    fun connect(): FlashLink {
        connects++
        if (unplugged) throw CableException("No OpenPort found")
        if (connectFailures > 0) { connectFailures--; throw CableException("No OpenPort found") }
        return Link()
    }

    fun powerCycle() {
        kernelRunning = false
        reflashEnabled = false
        hung = null
        session = 0
        unlocked = false
        dlDone = false
        bufIndex = 0
    }

    /** The ECU's own program can't run (it was cut off mid-write), so only the bootloader answers. */
    private val appBroken: Boolean
        get() = !flash.contentEquals(original) && target?.let { !flash.contentEquals(it) } != false

    private inner class Link : FlashLink {
        private var open = true

        override fun request(payload: ByteArray, timeoutMs: Long): ByteArray {
            if (!open || unplugged) throw CableException("Cable gone")
            requests++
            val f = faults.firstOrNull { it.match(payload) }
            if (f != null) {
                faults.remove(f)
                when (f) {
                    is Fault.DropBefore -> { open = false; throw CableException("USB dropped") }
                    is Fault.DropAfter -> { handle(payload); open = false; throw CableException("USB dropped") }
                    is Fault.PowerLoss -> { handle(payload); powerCycle(); open = false; throw CableException("USB dropped") }
                    is Fault.Unplugged -> { unplugged = true; open = false; throw CableException("USB dropped") }
                    is Fault.Cut -> {
                        open = false
                        if (payload.size <= 7) throw CableException("USB dropped")
                        val got = minOf(payload.size, 6 + 7 * f.cfs)
                        if (got >= payload.size) handle(payload) else startHang(payload, got)
                        throw CableException("USB dropped")
                    }
                }
            }
            if (hung != null) {
                // A stuck kernel ignores single and first frames; the cable gets no reply.
                throw LinkException("No ECU response (CAN) (simulated)")
            }
            return handle(payload) ?: throw LinkException("No ECU response (CAN) (simulated)")
        }

        override fun batteryVolts(): Double {
            if (!open || unplugged) throw CableException("Cable gone")
            return volts.removeFirstOrNull() ?: defaultVolts
        }

        override fun sendRawFrames(frames: List<ByteArray>) {
            if (!open || unplugged) throw CableException("Cable gone")
            for (fr in frames) {
                rawFrames++
                val h = hung ?: continue // a kernel that isn't stuck ignores stray consecutive frames
                if ((fr[0].toInt() and 0xF0) != 0x20) continue
                val n = minOf(7, h.size - hungHave)
                fr.copyInto(h, hungHave, 1, 1 + n)
                hungHave += n
                if (hungHave == h.size) { hung = null; handle(h) } // reply goes nowhere
            }
        }

        override fun close() { open = false }
    }

    private fun startHang(payload: ByteArray, got: Int) {
        if (!kernelRunning) return // the Denso bootloader isn't modelled to hang
        val buf = ByteArray(payload.size)
        payload.copyInto(buf, 0, 0, got)
        hung = buf
        hungHave = got
    }

    private fun handle(p: ByteArray): ByteArray? = if (kernelRunning) kernel(p) else bootloader(p)

    // ---- Denso bootloader -------------------------------------------------------------

    private fun bootloader(p: ByteArray): ByteArray? {
        val sid = p[0].toInt() and 0xFF
        fun no(code: Int) = byteArrayOf(0x7F, sid.toByte(), code.toByte())
        return when (sid) {
            0xAA -> if (appBroken) null else byteArrayOf(0xEA.toByte(), 0x21, 0x00, 0x00) + hex(ecuId) + ByteArray(40)
            0x09 -> if (appBroken) null else if (p.size >= 2 && p[1] == 0x04.toByte()) {
                byteArrayOf(0x49, 0x04, 0x01) + calId.toByteArray(Charsets.US_ASCII) + ByteArray(8)
            } else no(0x12)
            0x10 -> when (p[1].toInt() and 0xFF) {
                0x03 -> { session = 3; byteArrayOf(0x50, 0x03) }
                0x43 -> no(0x12)
                0x02 -> if (unlocked) { session = 2; byteArrayOf(0x50, 0x02) } else no(0x22)
                else -> no(0x12)
            }
            0x27 -> when (p[1].toInt() and 0xFF) {
                0x01 -> if (session == 3) byteArrayOf(0x67, 0x01) + SubaruCrypto.be32(seed) else no(0x22)
                0x02 -> {
                    val key = SubaruCrypto.u32(p, 2)
                    // The ECU runs the cipher the other way and must get its seed back.
                    if (SubaruCrypto.seedForKey(key) == seed) { unlocked = true; byteArrayOf(0x67, 0x02) } else no(0x35)
                }
                else -> no(0x12)
            }
            0x34 -> if (session == 2 && p.size == 9 && p[1] == 0x04.toByte() && p[2] == 0x33.toByte()) {
                dlStart = u24(p, 3)
                dlBuf = ByteArray(u24(p, 6))
                dlDone = false
                byteArrayOf(0x74, 0x20)
            } else no(0x22)
            0xB6 -> {
                val a = u24(p, 1) - dlStart
                if (dlStart < 0 || a < 0 || a + p.size - 4 > dlBuf.size) no(0x31)
                else { p.copyInto(dlBuf, a, 4, p.size); byteArrayOf(0x76) }
            }
            0x37 -> { dlDone = true; byteArrayOf(0x77) }
            0x31 -> if (dlDone && p.contentEquals(byteArrayOf(0x31, 0x01, 0x02, 0x02, 0x02))) {
                val plain = SubaruCrypto.decryptPayload(dlBuf)
                val ok = dlStart == 0xFF3000 && SubaruCrypto.wordSum(plain) == SubaruCrypto.PAYLOAD_SUM &&
                    plain.copyOfRange(0, kernelImage.size).contentEquals(kernelImage)
                if (ok) { kernelRunning = true; uploads++; bufIndex = 0; reflashEnabled = false; byteArrayOf(0x71) } else no(0x72)
            } else no(0x22)
            else -> no(0x11)
        }
    }

    // ---- the kernel ---------------------------------------------------------------------

    private fun reply(vararg data: Byte): ByteArray = frame(data)
    private fun frame(data: ByteArray): ByteArray =
        byteArrayOf(0xBE.toByte(), 0xEF.toByte(), (data.size ushr 8).toByte(), data.size.toByte()) + data
    private fun refuse(cmd: Int, vararg code: Byte) = frame(byteArrayOf(0x7F, cmd.toByte()) + code)

    private fun kernel(p: ByteArray): ByteArray? {
        val msg = p.copyOf(maxOf(p.size, 16))
        if (!(msg[0] == 0xBE.toByte() && msg[1] == 0xEF.toByte())) {
            if (msg[4] == 0xFF.toByte() && msg[5] == 0xC8.toByte()) {
                if (resetFails) return null
                resets++
                powerCycle()
                if (resetReplyLost) return null
                return reply(0xFF.toByte(), 0xC8.toByte())
            }
            return frame(byteArrayOf(0x7F, 0x35) + msg.copyOfRange(0, 16))
        }
        val dl = ((msg[2].toInt() and 0xFF) shl 8) or (msg[3].toInt() and 0xFF)
        val cmd = msg[4].toInt() and 0xFF
        return when (cmd) {
            Kernel.ID -> frame(byteArrayOf(0x41) + "FastECU Subaru SH7058 iso15765 Kernel v1.00".toByteArray())
            Kernel.CRC -> {
                if (dl != 9) return refuse(cmd, 0x30)
                val a = SubaruCrypto.u32(msg, 5); val l = SubaruCrypto.u32(msg, 9)
                frame(byteArrayOf(0x42) + SubaruCrypto.be32(SubaruCrypto.crc32(flash, a, minOf(l, flash.size - a))))
            }
            Kernel.READ_AREA -> {
                if (dl != 7) return refuse(cmd, 0x30)
                val a = SubaruCrypto.u32(msg, 5); val l = ((msg[9].toInt() and 0xFF) shl 8) or (msg[10].toInt() and 0xFF)
                reads += a
                val data = flash.copyOfRange(a, a + l)
                if (corruptReads.remove(a)) data[5] = (data[5] + 1).toByte()
                frame(byteArrayOf(0x43) + if (shortReads.remove(a)) data.copyOf(l - 7) else data)
            }
            Kernel.MAX_MESSAGE -> frame(byteArrayOf(0x45) + SubaruCrypto.be32(Sh7058.MESSAGE_SIZE))
            Kernel.MAX_BLOCK -> frame(byteArrayOf(0x46) + SubaruCrypto.be32(Sh7058.BUFFER_SIZE))
            Kernel.FLASH_ENABLE, Kernel.FLASH_DISABLE -> {
                reflashEnabled = cmd == Kernel.FLASH_ENABLE
                if (reflashEnabled) flashEnabledEver = true
                reply((cmd or 0x40).toByte())
            }
            Kernel.ERASE_BLOCK -> {
                bufIndex = 0
                if (dl != 5) return refuse(cmd, 0x30)
                val a = SubaruCrypto.u32(msg, 5)
                // platf_flash_eb: blockno starts at 0 and the bad-block check can't trigger.
                var blockNo = 0
                for (i in 0..15) if (a == Sh7058.BLOCKS[i].start) blockNo = i
                eraseCommands += blockNo
                if (reflashEnabled) {
                    val b = Sh7058.BLOCKS[blockNo]
                    flash.fill(0xFF.toByte(), b.start, b.end)
                    erases += blockNo
                }
                reply(0x65)
            }
            Kernel.WRITE_BUFFER -> {
                if (dl != 5 + Sh7058.MESSAGE_SIZE) return refuse(cmd, 0x30)
                msg.copyInto(buffer, bufIndex, 9, 9 + Sh7058.MESSAGE_SIZE)
                bufIndex += Sh7058.MESSAGE_SIZE
                if (bufIndex >= Sh7058.BUFFER_SIZE) bufIndex = 0
                reply(0x62)
            }
            Kernel.VALIDATE_BUFFER -> {
                if (dl != 11) return refuse(cmd, 0x31)
                val len = ((msg[9].toInt() and 0xFF) shl 8) or (msg[10].toInt() and 0xFF)
                val want = SubaruCrypto.u32(msg, 11)
                val got = SubaruCrypto.crc32(buffer, 0, len)
                if (got == want) reply(0x63) else frame(byteArrayOf(0x7F, cmd.toByte()) + SubaruCrypto.be32(got))
            }
            Kernel.COMMIT_BUFFER -> {
                if (dl != 11) return refuse(cmd, 0x31)
                val a = SubaruCrypto.u32(msg, 5)
                val len = ((msg[9].toInt() and 0xFF) shl 8) or (msg[10].toInt() and 0xFF)
                val want = SubaruCrypto.u32(msg, 11)
                if (a < 0 || a > 0xFFFFF) return refuse(cmd, 0x50)      // PFWB_OOB
                if (a and 0x7F != 0) return refuse(cmd, 0x51)           // PFWB_MISALIGNED
                if (reflashEnabled) {
                    commits += a
                    val block = Sh7058.BLOCKS.first { a >= it.start && a < it.end }.index
                    if (block !in stuck) for (i in 0 until Sh7058.BUFFER_SIZE) {
                        flash[a + i] = (flash[a + i].toInt() and buffer[i].toInt()).toByte()
                    }
                    if (!flash.copyOfRange(a, a + Sh7058.BUFFER_SIZE).contentEquals(buffer)) return refuse(cmd, 0x52) // PFWB_VERIFAIL
                }
                val got = SubaruCrypto.crc32(flash, a, len)
                if (got == want) reply(0x64) else frame(byteArrayOf(0x7F, cmd.toByte()) + SubaruCrypto.be32(got))
            }
            else -> refuse(cmd, 0x34)
        }
    }

    private fun u24(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 16) or ((b[o + 1].toInt() and 0xFF) shl 8) or (b[o + 2].toInt() and 0xFF)
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
