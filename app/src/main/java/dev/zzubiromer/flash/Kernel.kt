package dev.zzubiromer.flash

import dev.zzubiromer.flash.SubaruCrypto.be32

/**
 * The FastECU SH7058 CAN kernel's commands (FastECU-kernels iso_cmds.h and cmd_parser.c at
 * 686043e, as used by FastECU flash_ecu_subaru_denso_sh7058_can.cpp at 2b78301; GPL v3).
 * Every request is "BE EF <len hi> <len lo> <cmd> <args>" with len = 1 + args; a good reply is
 * "BE EF <len> <cmd | 0x40> <data>", a refusal "BE EF <len> 7F <cmd> <code…>".
 */
object Kernel {
    /** What the kernel says it is (cmd_request_ecuid); anything else isn't ours to talk to. */
    const val ID_PREFIX = "FastECU Subaru SH7058 iso15765 Kernel"

    /** Where the bootloader puts the kernel (protocols.cfg kernel_addr for subarucan). */
    const val LOAD_ADDRESS = 0xFFFF3000.toInt()

    const val ID = 0x01
    const val CRC = 0x02
    const val READ_AREA = 0x03
    const val PROG_VOLTAGE = 0x04
    const val MAX_MESSAGE = 0x05
    const val MAX_BLOCK = 0x06
    const val FLASH_ENABLE = 0x20
    const val FLASH_DISABLE = 0x21
    const val WRITE_BUFFER = 0x22
    const val VALIDATE_BUFFER = 0x23
    const val COMMIT_BUFFER = 0x24
    const val ERASE_BLOCK = 0x25

    fun frame(cmd: Int, args: ByteArray = ByteArray(0)): ByteArray {
        val len = 1 + args.size
        return byteArrayOf(0xBE.toByte(), 0xEF.toByte(), (len ushr 8).toByte(), len.toByte(), cmd.toByte()) + args
    }

    /** Kernel ID. FastECU adds three zero bytes after it; the kernel doesn't read them, so this is a single CAN frame. */
    fun id() = frame(ID)
    fun crc(address: Int, length: Int) = frame(CRC, be32(address) + be32(length))
    /** Reads [length] bytes of the ECU's memory (cmd_read_area: a 4-byte address and a 2-byte length). Changes nothing. */
    fun read(address: Int, length: Int) = frame(READ_AREA, be32(address) + byteArrayOf((length ushr 8).toByte(), length.toByte()))
    fun maxMessage() = frame(MAX_MESSAGE)
    fun maxBlock() = frame(MAX_BLOCK)
    /** 0x20 unlocks erase/write; 0x21 ("test write") runs the same checks but erase and write then only pretend. */
    fun flashMode(realWrite: Boolean) = frame(if (realWrite) FLASH_ENABLE else FLASH_DISABLE)
    fun erase(address: Int) = frame(ERASE_BLOCK, be32(address))
    fun writeBuffer(address: Int, data: ByteArray): ByteArray {
        require(data.size == Sh7058.MESSAGE_SIZE)
        return frame(WRITE_BUFFER, be32(address) + data)
    }
    /** 0x24 writes the 4 KB buffer at [address] and checks the flash CRC; 0x23 only checks the buffer's CRC. */
    fun commit(address: Int, crc: Int, realWrite: Boolean): ByteArray =
        frame(if (realWrite) COMMIT_BUFFER else VALIDATE_BUFFER, be32(address) + byteArrayOf((Sh7058.BUFFER_SIZE ushr 8).toByte(), Sh7058.BUFFER_SIZE.toByte()) + be32(crc))

    /**
     * Reset: the kernel looks for FF C8 at bytes 4–5 of a message that doesn't start BE EF,
     * answers "BE EF 00 02 FF C8" and stops feeding the watchdog, so the ECU restarts.
     */
    val RESET: ByteArray = byteArrayOf(0, 0, 0, 0, 0xFF.toByte(), 0xC8.toByte())

    class Refused(val cmd: Int, val code: ByteArray) :
        Exception("The kernel refused command %02X (%s)".format(cmd, code.joinToString(" ") { "%02X".format(it) }))

    class BadReply(message: String) : Exception(message)

    /** The data of a good reply to [cmd]; throws [Refused] or [BadReply]. */
    fun data(reply: ByteArray, cmd: Int): ByteArray {
        if (reply.size < 5 || reply[0] != 0xBE.toByte() || reply[1] != 0xEF.toByte()) {
            throw BadReply("Not a kernel reply: ${hex(reply)}")
        }
        val r = reply[4].toInt() and 0xFF
        if (r == 0x7F) throw Refused(cmd, reply.copyOfRange(minOf(6, reply.size), reply.size))
        if (r != (cmd or 0x40)) throw BadReply("Reply to %02X was %s".format(cmd, hex(reply)))
        return reply.copyOfRange(5, reply.size)
    }

    fun isResetReply(reply: ByteArray): Boolean =
        reply.size >= 6 && reply[0] == 0xBE.toByte() && reply[1] == 0xEF.toByte() && reply[4] == 0xFF.toByte() && reply[5] == 0xC8.toByte()

    internal fun hex(b: ByteArray, max: Int = 16): String =
        b.take(max).joinToString(" ") { "%02X".format(it) } + if (b.size > max) " … (${b.size} bytes)" else ""
}

/**
 * Un-sticking a kernel after a drop. The kernel's ISO-TP receive (cmd_parser.c can_get_message)
 * waits forever for the rest of a multi-frame message once its first frame has arrived, and
 * ignores everything else; only consecutive frames (0x2N) move it on. So the missing frames are
 * sent as raw CAN, and then the kernel runs whatever message they complete.
 *
 * That's dangerous with an erase: the kernel erases FB01 for any address that isn't exactly a
 * block start. So when the cut-off message is known (the journal keeps every erase and commit
 * before it's sent), its own remaining bytes are sent, and the kernel just finishes it. Only when
 * it isn't known (a 512-byte data message, which only fills the RAM buffer) is filler sent, and
 * the filler is chosen so whatever it completes stays away from FB01–FB08:
 *  - an erase completed by it is an erase of 0x000E0000 (FB16, rewritten afterwards);
 *  - a commit completed by it writes to 0x000E0000 too, which the re-compare finds and rewrites;
 *  - a CRC request completed by it is a 4-byte CRC;
 *  - a read completed by it reads nothing (a length of 0);
 *  - a data message completed by it only fills the buffer, which the next erase empties.
 * In compare and test-write sessions the kernel's flash is locked, so nothing at all is written.
 */
object Recovery {
    /** The filler's 7 data bytes: 0E 00 00 (address 0x0E0000 low bytes), then 00 00 00 04 (a length of 4). */
    val FILLER = byteArrayOf(0x0E, 0, 0, 0, 0, 0, 4)

    /** Enough consecutive frames for the longest message (521 bytes: 6 in the first frame, 74 more). */
    const val FILLER_FRAMES = 80

    /** The ISO-TP consecutive frames of [payload] (none if it fits in a single frame). */
    fun continuationFrames(payload: ByteArray): List<ByteArray> {
        if (payload.size <= 7) return emptyList()
        val out = ArrayList<ByteArray>()
        var pos = 6
        var sn = 1
        while (pos < payload.size) {
            val f = ByteArray(8) { 0 }
            f[0] = (0x20 or (sn and 0x0F)).toByte()
            val n = minOf(7, payload.size - pos)
            payload.copyInto(f, 1, pos, pos + n)
            out += f
            pos += n
            sn++
        }
        return out
    }

    fun fillerFrames(count: Int = FILLER_FRAMES): List<ByteArray> =
        (1..count).map { sn -> byteArrayOf((0x20 or (sn and 0x0F)).toByte()) + FILLER }

    /** What to send to a kernel that doesn't answer, given the journal's in-flight message. */
    fun flushFrames(inflight: ByteArray?): List<ByteArray> =
        if (inflight != null) continuationFrames(inflight) else fillerFrames()
}
