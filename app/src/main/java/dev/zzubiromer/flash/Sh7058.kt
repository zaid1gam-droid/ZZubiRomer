package dev.zzubiromer.flash

/**
 * The Renesas SH7058S flash (1 MB) as the FastECU kernel erases it: 16 erase blocks.
 * Same table as the kernel's fblocks[] (FastECU-kernels pl_flash_705x_180nm.c) and FastECU's
 * kernelmemorymodels.h; block numbers are EcuFlash's FB01..FB16.
 */
object Sh7058 {
    const val ROM_SIZE = 0x100000

    /** One erase block. [index] is 0-based; EcuFlash calls it FB(index + 1). */
    data class Block(val index: Int, val start: Int, val length: Int) {
        val end: Int get() = start + length
        val name: String get() = "FB%02d".format(index + 1)
        /** FB01–FB08 hold the reset vectors and Denso's bootloader: never erased from the phone. */
        val protected: Boolean get() = index < FIRST_WRITABLE
        override fun toString() = "$name 0x%05X–0x%05X".format(start, end - 1)
    }

    /** FB09 is the first block a phone flash may erase. */
    const val FIRST_WRITABLE = 8

    val BLOCKS: List<Block> = buildList {
        for (i in 0 until 8) add(Block(i, i * 0x1000, 0x1000))   // FB01–FB08, 4 KB each
        add(Block(8, 0x8000, 0x18000))                           // FB09, 96 KB
        for (i in 0 until 7) add(Block(9 + i, 0x20000 + i * 0x20000, 0x20000)) // FB10–FB16, 128 KB
    }

    /** Where the CAL ID (e.g. "AZ1N100M") is in the ROM (FastECU protocols.cfg cal_id_addr), inside FB03. */
    const val CAL_ID_ADDRESS = 0x2004
    const val CAL_ID_LENGTH = 8

    /** The kernel's flash buffer: data is sent 512 bytes at a time and committed 4 KB at a time. */
    const val MESSAGE_SIZE = 0x200
    const val BUFFER_SIZE = 0x1000

    /**
     * The only way an erase address is made. The kernel erases block 0 (FB01, the bootloader)
     * for any address that isn't exactly a block start (FastECU-kernels platf_flash_eb), so
     * this refuses anything but the exact start of a writable block.
     */
    fun eraseAddress(block: Block): Int {
        val known = BLOCKS.getOrNull(block.index)
        check(known == block) { "Not a block of the SH7058 table: $block" }
        check(!block.protected) { "${block.name} holds the bootloader: it is never erased from the phone" }
        check(BLOCKS.count { it.start == block.start } == 1 && block.start != 0) { "Bad erase address 0x%X".format(block.start) }
        return block.start
    }

    /** The CAL ID in a ROM image, or null if it isn't printable text there. */
    fun calId(rom: ByteArray): String? {
        if (rom.size < CAL_ID_ADDRESS + CAL_ID_LENGTH) return null
        val raw = rom.copyOfRange(CAL_ID_ADDRESS, CAL_ID_ADDRESS + CAL_ID_LENGTH)
        if (raw.any { it < 0x20 || it > 0x7E }) return null
        return String(raw, Charsets.US_ASCII)
    }
}
