package dev.zzubiromer.flash

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The kernel binary shipped in the app's assets. */
internal fun kernelBin(): ByteArray {
    val f = listOf("src/main/assets/flash/ssmk_can_tp_sh7058.bin", "app/src/main/assets/flash/ssmk_can_tp_sh7058.bin")
        .map(::File).first { it.exists() }
    return f.readBytes()
}

/**
 * Expected values come from a line-by-line C# copy of FastECU's C++ (same uint16/uint32 types),
 * run on 9 Dec 2026: generate_seed_key/calculate_seed_key, encrypt_payload/decrypt_payload,
 * crc32 and upload_kernel's checksum at FastECU commit 2b78301.
 */
class FlashCryptoTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }

    @Test fun seedKeyMatchesFastEcu() {
        val vectors = mapOf(
            0x00000000 to 0x96712FA4.toInt(),
            0x12345678 to 0x59A04967,
            0xDEADBEEF.toInt() to 0xB6F52421.toInt(),
            0xA1B2C3D4.toInt() to 0x185A6DF1,
            0xFFFFFFFF.toInt() to 0x26E6DB59,
        )
        for ((seed, key) in vectors) assertEquals("seed %08X".format(seed), "%08X".format(key), "%08X".format(SubaruCrypto.keyForSeed(seed)))
        assertEquals("59A04967", hex(SubaruCrypto.keyForSeed(hex("12345678"))))
    }

    @Test fun keyRunsBackToSeed() {
        var s = 0x1234567
        repeat(500) {
            s = s * 1103515245 + 12345
            assertEquals(s, SubaruCrypto.seedForKey(SubaruCrypto.keyForSeed(s)))
        }
    }

    @Test fun payloadCipherMatchesFastEcu() {
        val plain = ByteArray(32) { ((it * 37 + 11) and 0xFF).toByte() }
        assertEquals("0B30557A9FC4E90E33587DA2C7EC11365B80A5CAEF14395E83A8CDF2173C6186", hex(plain))
        val enc = SubaruCrypto.encryptPayload(plain)
        assertEquals("D4747BA282E1967E0753AA124DB263D479C201DCB0379E1D96BDB08300A69FD0", hex(enc))
        assertArrayEquals(plain, SubaruCrypto.decryptPayload(enc))
        // A trailing partial word is dropped, as in calculate_payload (len &= ~3).
        assertEquals(32, SubaruCrypto.encryptPayload(plain + byteArrayOf(1, 2)).size)
    }

    @Test fun crcIsTheKernelsNotZips() {
        assertEquals("80C032AB", "%08X".format(SubaruCrypto.crc32("123456789".toByteArray())))
        val pattern = ByteArray(4096) { ((it * 7 + 3) and 0xFF).toByte() }
        assertEquals("89822BD8", "%08X".format(SubaruCrypto.crc32(pattern)))
        assertEquals(0, SubaruCrypto.crc32(ByteArray(0)))
        // Not the standard CRC-32 (that would be CBF43926).
        assertFalse(SubaruCrypto.crc32("123456789".toByteArray()) == 0xCBF43926.toInt())
    }

    @Test fun kernelPayloadMatchesFastEcu() {
        val k = kernelBin()
        assertEquals(4692, k.size)
        val enc = SubaruCrypto.prepareKernel(k)
        assertEquals(4736, enc.size)
        assertEquals("ADB43385", "%08X".format(SubaruCrypto.crc32(enc)))
        assertEquals("3952CC9D9C030E170EFB16006ED537A4E298C7995B9B7124FAD81F99819A2F2A", hex(enc.copyOfRange(0, 32)))
        assertEquals("E7E21430E7E21430E7E21430E7E21430E7E21430E7E21430E7E214300C2AA066", hex(enc.copyOfRange(enc.size - 32, enc.size)))
        val plain = SubaruCrypto.decryptPayload(enc)
        assertEquals(SubaruCrypto.PAYLOAD_SUM, SubaruCrypto.wordSum(plain))
        assertEquals("E0B88C70", hex(plain.copyOfRange(plain.size - 4, plain.size)))
        assertArrayEquals(k, plain.copyOfRange(0, k.size))
    }

    @Test fun kernelAssetIsThePinnedOne() {
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(kernelBin()).joinToString("") { "%02X".format(it) }
        assertEquals(Flasher.KERNEL_SHA256, sha)
        assertTrue(String(kernelBin(), Charsets.ISO_8859_1).contains(Kernel.ID_PREFIX))
    }
}

class Sh7058Test {
    @Test fun blockTableIsTheKernels() {
        val b = Sh7058.BLOCKS
        assertEquals(16, b.size)
        // fblocks[] in pl_flash_705x_180nm.c (SH7058)
        val starts = intArrayOf(0, 0x1000, 0x2000, 0x3000, 0x4000, 0x5000, 0x6000, 0x7000, 0x8000,
            0x20000, 0x40000, 0x60000, 0x80000, 0xA0000, 0xC0000, 0xE0000)
        assertArrayEquals(starts, b.map { it.start }.toIntArray())
        for (i in 0 until 15) assertEquals(b[i + 1].start, b[i].end)
        assertEquals(Sh7058.ROM_SIZE, b.last().end)
        assertEquals("FB01", b[0].name); assertEquals("FB16", b[15].name)
        assertTrue(b.take(8).all { it.protected }); assertTrue(b.drop(8).none { it.protected })
    }

    @Test fun eraseAddressRefusesTheBootloaderAndMadeUpBlocks() {
        for (blk in Sh7058.BLOCKS.take(8)) assertThrows { Sh7058.eraseAddress(blk) }
        assertThrows { Sh7058.eraseAddress(Sh7058.Block(9, 0x20001, 0x20000)) }
        assertThrows { Sh7058.eraseAddress(Sh7058.Block(16, 0x100000, 0x20000)) }
        assertThrows { Sh7058.eraseAddress(Sh7058.Block(9, 0x20000, 0x1000)) }
        assertEquals(0x8000, Sh7058.eraseAddress(Sh7058.BLOCKS[8]))
        assertEquals(0xE0000, Sh7058.eraseAddress(Sh7058.BLOCKS[15]))
    }

    @Test fun calIdIsAt0x2004() {
        val rom = ByteArray(Sh7058.ROM_SIZE)
        "AZ1N100M".toByteArray().copyInto(rom, 0x2004)
        assertEquals("AZ1N100M", Sh7058.calId(rom))
        assertEquals(null, Sh7058.calId(ByteArray(Sh7058.ROM_SIZE)))
    }

    private fun assertThrows(f: () -> Unit) {
        val threw = runCatching(f).isFailure
        assertTrue("expected a refusal", threw)
    }
}

class KernelProtocolTest {
    @Test fun framesAreFastEcus() {
        fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it) }
        assertEquals("BE EF 00 01 01", hex(Kernel.id()))
        assertEquals("BE EF 00 09 02 00 02 00 00 00 02 00 00", hex(Kernel.crc(0x20000, 0x20000)))
        assertEquals("BE EF 00 05 25 00 0E 00 00", hex(Kernel.erase(0xE0000)))
        assertEquals("BE EF 00 0B 24 00 02 00 00 10 00 12 34 56 78", hex(Kernel.commit(0x20000, 0x12345678, realWrite = true)))
        assertEquals("BE EF 00 0B 23 00 02 00 00 10 00 12 34 56 78", hex(Kernel.commit(0x20000, 0x12345678, realWrite = false)))
        assertEquals("BE EF 00 01 21", hex(Kernel.flashMode(false)))
        val w = Kernel.writeBuffer(0x20200, ByteArray(512) { 0x5A })
        assertEquals(521, w.size)
        assertEquals("BE EF 02 05 22 00 02 02 00 5A", hex(w.copyOfRange(0, 10)))
        assertEquals("00 00 00 00 FF C8", hex(Kernel.RESET))
    }

    @Test fun repliesAreChecked() {
        val ok = byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0, 5, 0x42, 1, 2, 3, 4)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), Kernel.data(ok, Kernel.CRC))
        val no = byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0, 3, 0x7F, 0x25, 0x30)
        assertTrue(runCatching { Kernel.data(no, Kernel.ERASE_BLOCK) }.exceptionOrNull() is Kernel.Refused)
        assertTrue(runCatching { Kernel.data(byteArrayOf(0x7F, 0x10, 0x11), Kernel.ID) }.exceptionOrNull() is Kernel.BadReply)
        assertTrue(Kernel.isResetReply(byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0, 2, 0xFF.toByte(), 0xC8.toByte())))
    }

    @Test fun flushFramesFinishTheCutMessageWithItsOwnBytes() {
        val erase = Kernel.erase(0x20000) // 9 bytes: first frame has 6, one consecutive frame the other 3
        val cf = Recovery.continuationFrames(erase)
        assertEquals(1, cf.size)
        assertArrayEquals(byteArrayOf(0x21, 0x02, 0x00, 0x00, 0, 0, 0, 0), cf[0])
        val write = Kernel.writeBuffer(0x20000, ByteArray(512))
        assertEquals(74, Recovery.continuationFrames(write).size)
        assertTrue(Recovery.FILLER_FRAMES >= 74)
        assertTrue(Recovery.continuationFrames(Kernel.id()).isEmpty())
        val filler = Recovery.fillerFrames()
        assertEquals(0x21, filler[0][0].toInt()); assertEquals(0x20, filler[15][0].toInt())
        assertArrayEquals(byteArrayOf(0x0E, 0, 0, 0, 0, 0, 4), filler[3].copyOfRange(1, 8))
    }
}
