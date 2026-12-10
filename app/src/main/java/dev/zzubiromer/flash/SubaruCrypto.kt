package dev.zzubiromer.flash

/*
 * Subaru Denso SH7058 CAN (subarucan) seed/key, kernel payload cipher and CRC32.
 *
 * Ported to Kotlin from FastECU, modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp
 * (generate_seed_key, calculate_seed_key, encrypt_payload, decrypt_payload,
 * calculate_payload, upload_kernel, crc32) at commit 2b7830156de3ada116583f83a5ecee87c9a06c5c,
 * https://github.com/miikasyvanen/FastECU. FastECU is GPL v3; so is this file.
 * Only the stock (non-COBB, non-EcuTek) key table is ported: other tables are for ECUs
 * that were flashed with those tools, which this app refuses to touch.
 */
object SubaruCrypto {

    /** generate_seed_key(): the stock Denso CAN table. */
    private val SEED_KEY_TABLE = intArrayOf(
        0x78B1, 0x4625, 0x201C, 0x9EA5,
        0xAD6B, 0x35F4, 0xFD21, 0x5E71,
        0xB046, 0x7F4A, 0x4B75, 0x93F9,
        0x1895, 0x8961, 0x3ECC, 0x862B,
    )

    /** indextransformation[] (the same in the key and payload ciphers). */
    private val NIBBLES = intArrayOf(
        0x5, 0x6, 0x7, 0x1, 0x9, 0xC, 0xD, 0x8,
        0xA, 0xD, 0x2, 0xB, 0xF, 0x4, 0x0, 0x3,
        0xB, 0x4, 0x6, 0x0, 0xF, 0x2, 0xD, 0x9,
        0x5, 0xC, 0x1, 0xA, 0x3, 0xD, 0xE, 0x8,
    )

    private val PAYLOAD_ENCRYPT = intArrayOf(0xC85B, 0x32C0, 0xE282, 0x92A0)
    private val PAYLOAD_DECRYPT = intArrayOf(0x92A0, 0xE282, 0x32C0, 0xC85B)

    /** One Feistel-style round: FastECU's loop body, in 32-bit unsigned arithmetic. */
    private fun round(value: Int, roundKey: Int): Int {
        val low = value and 0xFFFF                       // wordtogenerateindex
        val high = (value ushr 16) and 0xFFFF             // wordtobeencrypted
        var index = (low xor roundKey) and 0xFFFF
        index += index shl 16
        var key = 0
        for (n in 0 until 4) key += NIBBLES[(index ushr (n * 4)) and 0x1F] shl (n * 4)
        key = key and 0xFFFF
        key = ((key ushr 3) + (key shl 13)) and 0xFFFF   // uint16 rotate
        return ((key xor high) and 0xFFFF) + (low shl 16)
    }

    private fun swapHalves(v: Int): Int = (v ushr 16) + (v shl 16)

    /** The key for a seed from "27 01" (calculate_seed_key(): rounds 15 down to 0). */
    fun keyForSeed(seed: Int): Int {
        var s = seed
        for (ki in 15 downTo 0) s = round(s, SEED_KEY_TABLE[ki])
        return swapHalves(s)
    }

    /** The other direction (rounds 0 up to 15), as the ECU checks it; used by the simulator. */
    fun seedForKey(key: Int): Int {
        var s = key
        for (ki in 0 until 16) s = round(s, SEED_KEY_TABLE[ki])
        return swapHalves(s)
    }

    fun keyForSeed(seed: ByteArray): ByteArray = be32(keyForSeed(u32(seed, 0)))

    /** encrypt_payload(): 4 rounds per big-endian 32-bit word; a trailing partial word is dropped. */
    fun encryptPayload(data: ByteArray): ByteArray = payload(data, PAYLOAD_ENCRYPT)

    /** decrypt_payload(): what the ECU's bootloader does. */
    fun decryptPayload(data: ByteArray): ByteArray = payload(data, PAYLOAD_DECRYPT)

    private fun payload(data: ByteArray, keys: IntArray): ByteArray {
        val out = ByteArray(data.size and 3.inv())
        var i = 0
        while (i < out.size) {
            var v = u32(data, i)
            for (k in keys) v = round(v, k)
            putBe32(out, i, swapHalves(v))
            i += 4
        }
        return out
    }

    /** Word sum the Denso bootloader expects of an uploaded payload (and Subaru ROM checksums use). */
    const val PAYLOAD_SUM = 0x5AA5A55A

    /**
     * upload_kernel()'s preparation: pad with zeros to whole 128-byte chunks, make the last
     * 4 bytes a checksum so the big-endian 32-bit word sum is [PAYLOAD_SUM], then encrypt.
     * Returns the encrypted payload (a multiple of 128 bytes).
     */
    fun prepareKernel(kernel: ByteArray): ByteArray {
        require(kernel.isNotEmpty()) { "Empty kernel" }
        val words = (kernel.size + 3) and 3.inv()
        val chunks = (words + 127) / 128
        val padded = ByteArray(chunks * 128)
        kernel.copyInto(padded)
        // FastECU replaces the last 4 bytes of the padded image with the checksum. If the kernel
        // itself reached into those 4 bytes they'd be lost, so insist on room for it.
        require(kernel.size <= padded.size - 4) { "Kernel ends in its checksum word" }
        var sum = 0
        var i = 0
        while (i < padded.size - 4) { sum += u32(padded, i); i += 4 }
        putBe32(padded, padded.size - 4, PAYLOAD_SUM - sum)
        return encryptPayload(padded)
    }

    /** Sum of big-endian 32-bit words, as the bootloader checks a decrypted payload. */
    fun wordSum(data: ByteArray): Int {
        var sum = 0
        var i = 0
        while (i + 4 <= data.size) { sum += u32(data, i); i += 4 }
        return sum
    }

    // ---- CRC32 (FastECU and the kernel: reflected, polynomial 0x5AA5A55A, not the zip one) ----

    private const val CRC_POLY = 0x5AA5A55A
    private val CRC_TABLE = IntArray(256).also { t ->
        for (i in 0 until 256) {
            var crc = 0
            var c = i
            repeat(8) {
                crc = if ((crc xor c) and 1 != 0) (crc ushr 1) xor CRC_POLY else crc ushr 1
                c = c ushr 1
            }
            t[i] = crc
        }
    }

    /** The kernel's crc32() over [len] bytes from [offset]; 0 for an empty range, as the kernel does. */
    fun crc32(data: ByteArray, offset: Int = 0, len: Int = data.size - offset): Int {
        if (len == 0) return 0
        var crc = -1
        for (i in offset until offset + len) crc = CRC_TABLE[(crc xor data[i].toInt()) and 0xFF] xor (crc ushr 8)
        return crc.inv()
    }

    // ---- bytes ----
    fun u32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    fun be32(v: Int): ByteArray = ByteArray(4).also { putBe32(it, 0, v) }

    fun putBe32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte()
        b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte()
    }
}
