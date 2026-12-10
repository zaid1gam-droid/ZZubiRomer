package dev.zzubiromer.core.rom

import java.io.ByteArrayOutputStream
import kotlin.math.roundToLong

/**
 * A ROM image being looked at or edited. Subaru ECUs (SH7055/7058) are big-endian, so every
 * value is read big-endian whatever the definition's "endian" says: RomRaider's 32-bit
 * definitions mark floats "little" but mean the ECU's own order.
 */
class RomImage private constructor(
    bytes: ByteArray,
    /** The file was Intel HEX, so it's saved that way too. */
    val wasHex: Boolean,
) {
    val bytes: ByteArray = bytes
    /** As loaded, to tell which cells were changed and to undo them. */
    private val original: ByteArray = bytes.copyOf()

    val size: Int get() = bytes.size

    fun raw(address: Int, type: StorageType): Double {
        if (address < 0 || address + type.bytes > bytes.size) return Double.NaN
        var u = 0L
        for (i in 0 until type.bytes) u = (u shl 8) or (bytes[address + i].toLong() and 0xFF)
        return when {
            type.float -> java.lang.Float.intBitsToFloat(u.toInt()).toDouble()
            type.signed -> when (type.bytes) { 1 -> u.toByte().toDouble(); 2 -> u.toShort().toDouble(); else -> u.toInt().toDouble() }
            else -> u.toDouble()
        }
    }

    /** Writes [raw] (already in the stored units), rounded and kept within the type's range. */
    fun writeRaw(address: Int, type: StorageType, raw: Double) {
        if (address < 0 || address + type.bytes > bytes.size || raw.isNaN()) return
        val bits: Long = if (type.float) {
            java.lang.Float.floatToIntBits(raw.toFloat()).toLong()
        } else {
            raw.coerceIn(type.min, type.max).roundToLong()
        }
        for (i in 0 until type.bytes) {
            bytes[address + i] = (bits shr (8 * (type.bytes - 1 - i))).toByte()
        }
    }

    fun changed(address: Int, length: Int): Boolean =
        (address until (address + length).coerceAtMost(bytes.size)).any { bytes[it] != original[it] }

    val anyChanged: Boolean get() = !bytes.contentEquals(original)

    fun revert(address: Int, length: Int) {
        System.arraycopy(original, address, bytes, address, length.coerceAtMost(bytes.size - address))
    }

    // ---- Subaru checksums ----------------------------------------------------------------

    /**
     * Subaru's 32-bit checksum table, 0x480 bytes before the end of the ROM: entries of start,
     * end (inclusive) and checksum; the 32-bit words from start to end plus the checksum add up
     * to 0x5AA5A55A. Unused entries are 0, 0, 0x5AA5A55A. Null if this ROM doesn't have one.
     */
    fun checksumTable(): Int? {
        val at = bytes.size - 0x480
        if (at < 0) return null
        val s = u32(at); val e = u32(at + 4)
        return if (s in 0 until e && e < bytes.size && (e - s + 1) % 4 == 0) at else null
    }

    /** How many checksums are wrong (0 if all are right). Null if there's no checksum table. */
    fun checksumErrors(): Int? {
        val t = checksumTable() ?: return null
        return entries(t).count { (s, e, c) -> (sum(s, e) + c) != MAGIC }
    }

    /** Puts the right checksum in every entry. Returns how many it changed. */
    fun fixChecksums(): Int {
        val t = checksumTable() ?: return 0
        var fixed = 0
        entries(t).forEachIndexed { i, (s, e, c) ->
            val want = MAGIC - sum(s, e)
            if (want != c) { putU32(t + i * 12 + 8, want); fixed++ }
        }
        return fixed
    }

    private data class Entry(val start: Int, val end: Int, val checksum: Int)

    private fun entries(table: Int): List<Entry> {
        val out = ArrayList<Entry>()
        for (i in 0 until 17) {
            val o = table + i * 12
            if (o + 12 > bytes.size) break
            val s = u32(o); val e = u32(o + 4)
            if (s == 0 && e == 0) break
            if (s < 0 || e <= s || e >= bytes.size || (e - s + 1) % 4 != 0) break
            out += Entry(s, e, u32(o + 8))
        }
        return out
    }

    private fun sum(start: Int, end: Int): Int {
        var total = 0
        var i = start
        while (i + 3 <= end) { total += u32(i); i += 4 }
        return total
    }

    private fun u32(o: Int): Int =
        ((bytes[o].toInt() and 0xFF) shl 24) or ((bytes[o + 1].toInt() and 0xFF) shl 16) or
            ((bytes[o + 2].toInt() and 0xFF) shl 8) or (bytes[o + 3].toInt() and 0xFF)

    private fun putU32(o: Int, v: Int) {
        bytes[o] = (v ushr 24).toByte(); bytes[o + 1] = (v ushr 16).toByte()
        bytes[o + 2] = (v ushr 8).toByte(); bytes[o + 3] = v.toByte()
    }

    /** The file to save: the same format it came in. */
    fun export(): ByteArray = if (wasHex) toIntelHex(bytes) else bytes.copyOf()

    companion object {
        private const val MAGIC = 0x5AA5A55A

        /** Reads a .bin, or a .hex in Intel HEX format (a plain binary named .hex is read as is). */
        fun load(file: ByteArray): RomImage {
            val hex = file.isNotEmpty() && file[0] == ':'.code.toByte() && looksLikeText(file)
            return if (hex) RomImage(parseIntelHex(String(file, Charsets.US_ASCII)), true) else RomImage(file.copyOf(), false)
        }

        private fun looksLikeText(b: ByteArray): Boolean =
            (0 until minOf(b.size, 256)).all { val c = b[it].toInt() and 0xFF; c == 10 || c == 13 || c in 0x20..0x7E }

        fun parseIntelHex(text: String): ByteArray {
            val out = HashMap<Int, Byte>()
            var upper = 0
            var max = 0
            for ((n, raw) in text.lineSequence().withIndex()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                require(line.startsWith(":")) { "Line ${n + 1} isn't Intel HEX" }
                val rec = ByteArray((line.length - 1) / 2) { line.substring(1 + it * 2, 3 + it * 2).toInt(16).toByte() }
                require(rec.size >= 5) { "Line ${n + 1} is too short" }
                val count = rec[0].toInt() and 0xFF
                require(rec.size == count + 5) { "Line ${n + 1} has the wrong length" }
                require(rec.sumOf { it.toInt() and 0xFF } and 0xFF == 0) { "Line ${n + 1} has a bad checksum" }
                val addr = ((rec[1].toInt() and 0xFF) shl 8) or (rec[2].toInt() and 0xFF)
                when (rec[3].toInt() and 0xFF) {
                    0 -> for (i in 0 until count) {
                        val a = upper + addr + i
                        out[a] = rec[4 + i]
                        if (a + 1 > max) max = a + 1
                    }
                    1 -> break
                    2 -> upper = (((rec[4].toInt() and 0xFF) shl 8) or (rec[5].toInt() and 0xFF)) shl 4
                    4 -> upper = (((rec[4].toInt() and 0xFF) shl 8) or (rec[5].toInt() and 0xFF)) shl 16
                }
            }
            val image = ByteArray(max) { 0xFF.toByte() }
            out.forEach { (a, b) -> image[a] = b }
            return image
        }

        fun toIntelHex(image: ByteArray): ByteArray {
            val sb = StringBuilder()
            fun record(type: Int, addr: Int, data: ByteArray) {
                val rec = ByteArray(data.size + 4)
                rec[0] = data.size.toByte(); rec[1] = (addr shr 8).toByte(); rec[2] = addr.toByte(); rec[3] = type.toByte()
                data.copyInto(rec, 4)
                val sum = (-(rec.sumOf { it.toInt() and 0xFF })) and 0xFF
                sb.append(':')
                rec.forEach { sb.append(String.format("%02X", it.toInt() and 0xFF)) }
                sb.append(String.format("%02X", sum)).append("\r\n")
            }
            var upper = -1
            var a = 0
            while (a < image.size) {
                if (a shr 16 != upper) {
                    upper = a shr 16
                    record(4, 0, byteArrayOf((upper shr 8).toByte(), upper.toByte()))
                }
                val n = minOf(16, image.size - a, 0x10000 - (a and 0xFFFF))
                record(0, a and 0xFFFF, image.copyOfRange(a, a + n))
                a += n
            }
            record(1, 0, ByteArray(0))
            return ByteArrayOutputStream().also { it.write(sb.toString().toByteArray(Charsets.US_ASCII)) }.toByteArray()
        }
    }
}

/** A table's numbers in an image, ready to show. */
class TableValues(val table: RomTable, val image: RomImage) {
    fun value(cx: Int, cy: Int): Double = table.scaling.toReal(image.raw(table.cellAddress(cx, cy), table.type))

    fun text(cx: Int, cy: Int): String = table.scaling.format(value(cx, cy))

    fun changed(cx: Int, cy: Int): Boolean = image.changed(table.cellAddress(cx, cy), table.type.bytes)

    fun axisValue(axis: RomAxis, i: Int): Double =
        if (axis.address == null) axis.labels?.getOrNull(i)?.toDoubleOrNull() ?: i.toDouble()
        else axis.scaling.toReal(image.raw(axis.address + i * axis.type.bytes, axis.type))

    fun axisText(axis: RomAxis, i: Int): String =
        if (axis.address == null) axis.labels?.getOrNull(i) ?: "$i" else axis.scaling.format(axisValue(axis, i))

    fun axisValues(axis: RomAxis): DoubleArray = DoubleArray(axis.size) { axisValue(axis, it) }

    /** Sets a cell to [real] through the definition's to_byte. False if it can't be written. */
    fun set(cx: Int, cy: Int, real: Double): Boolean {
        if (!table.scaling.writable) return false
        image.writeRaw(table.cellAddress(cx, cy), table.type, table.scaling.toRaw(real))
        return true
    }

    /**
     * Adds [delta] to a cell. When the step is smaller than the stored resolution (0.2° on a
     * map stored in 0.35° steps), it moves one stored step instead, so + and − always do something.
     */
    fun bump(cx: Int, cy: Int, delta: Double) {
        if (!table.scaling.writable) return
        val address = table.cellAddress(cx, cy)
        val current = image.raw(address, table.type)
        var raw = table.scaling.toRaw(value(cx, cy) + delta)
        if (!table.type.float && Math.round(raw).toDouble() == current) raw = current + Math.signum(raw - current)
        image.writeRaw(address, table.type, raw)
    }

    /** The switch state that matches the ROM, or null if none does. */
    fun switchState(): String? = table.states.firstOrNull { (_, b) ->
        b.indices.all { table.address + it < image.size && image.bytes[table.address + it] == b[it] }
    }?.first

    fun setSwitch(state: String) {
        val b = table.states.firstOrNull { it.first == state }?.second ?: return
        b.copyInto(image.bytes, table.address)
    }

    /** Smallest and largest cell, for colouring. */
    fun range(): Pair<Double, Double> {
        var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
        val cols = if (table.kind == TableKind.THREE_D) table.sizeX else 1
        for (cy in 0 until table.sizeY) for (cx in 0 until cols) {
            val v = value(cx, cy)
            if (!v.isNaN()) { lo = minOf(lo, v); hi = maxOf(hi, v) }
        }
        return lo to hi
    }
}

/**
 * Where a live value sits on an axis, as a fractional cell index: 2.5 is halfway between the
 * third and fourth breakpoints. Outside the axis it's held at the ends, as the ECU does.
 */
fun axisPosition(axis: DoubleArray, v: Double): Double? {
    if (axis.isEmpty() || v.isNaN()) return null
    if (axis.size == 1) return 0.0
    val rising = axis.last() >= axis.first()
    fun before(a: Double, b: Double) = if (rising) a <= b else a >= b
    if (before(v, axis.first())) return 0.0
    if (before(axis.last(), v)) return (axis.size - 1).toDouble()
    for (i in 0 until axis.size - 1) {
        val a = axis[i]; val b = axis[i + 1]
        if (before(a, v) && before(v, b)) return if (b == a) i.toDouble() else i + (v - a) / (b - a)
    }
    return null
}
