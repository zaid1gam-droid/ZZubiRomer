package dev.zzubiromer.core

/** Small byte/hex helpers (equivalent of RomRaider's ByteUtil / HexUtil). */
object Hex {
    fun toHex(bytes: ByteArray, sep: String = ""): String =
        bytes.joinToString(sep) { "%02X".format(it.toInt() and 0xFF) }

    /** Parses "0x00000E", "0E", "#000E" etc. into an Int. */
    fun parseInt(text: String): Int {
        val s = text.trim().removePrefix("0x").removePrefix("0X").removePrefix("#")
        return s.toLong(16).toInt()
    }

    /** Number of bytes a hex literal represents, e.g. "0x000007E8" -> 4, "0x10" -> 1. */
    fun byteLength(text: String): Int {
        val s = text.trim().removePrefix("0x").removePrefix("0X").removePrefix("#")
        return maxOf(1, (s.length + 1) / 2)
    }

    /** "0x000007E8" -> [00 00 07 E8]; keeps the width written in the definition. */
    fun parseBytes(text: String): ByteArray {
        val len = byteLength(text)
        val v = parseInt(text).toLong() and 0xFFFFFFFFL
        return ByteArray(len) { i -> ((v shr (8 * (len - 1 - i))) and 0xFF).toByte() }
    }

    /** Encodes a 24-bit SSM address as 3 big-endian bytes. */
    fun address3(addr: Int): ByteArray = byteArrayOf(
        ((addr shr 16) and 0xFF).toByte(),
        ((addr shr 8) and 0xFF).toByte(),
        (addr and 0xFF).toByte(),
    )
}

fun Byte.u(): Int = toInt() and 0xFF
