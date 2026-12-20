package dev.zzubiromer.can

import java.util.Locale
import kotlin.math.roundToLong

/** One CAN frame: [id] (11 or 29 bit), up to 8 data bytes, when it was seen (phone clock, ms). */
class CanFrame(val id: Int, val data: ByteArray, val timeMs: Long, val extended: Boolean = id > 0x7FF)

/**
 * A value inside a CAN message, numbered as in a DBC file. [intel] (DBC "@1"): [start] is the lowest bit,
 * counted from bit 0 of byte 0 upward. Motorola (DBC "@0"): [start] is the highest bit, numbered the same way,
 * and the value carries on into the next byte's bit 7. [values] names raw values, e.g. 1 = "Locked".
 *
 * [source] says where it came from ("Found" for one found on this car, or a known list), and [checked]
 * whether it's been seen to work on this car.
 */
data class CanCode(
    val name: String,
    val id: Int,
    val start: Int,
    val length: Int,
    val intel: Boolean = true,
    val signed: Boolean = false,
    val factor: Double = 1.0,
    val offset: Double = 0.0,
    val unit: String = "",
    val values: Map<Long, String> = emptyMap(),
    val message: String = "",
    val notes: String = "",
    val source: String = FOUND,
    val checked: Boolean = false,
) {
    /** The bit positions, lowest-value bit first, as byte * 8 + bit (bit 0 = 0x01). */
    fun bits(): List<Int> {
        if (intel) return List(length) { start + it }
        val out = ArrayList<Int>(length)
        var pos = start
        repeat(length) {
            out += pos
            pos = if (pos % 8 == 0) pos + 15 else pos - 1
        }
        return out.reversed()
    }

    /** The raw value in [data], or null if the frame is too short. */
    fun raw(data: ByteArray): Long? {
        var v = 0L
        bits().forEachIndexed { i, pos ->
            if (pos / 8 >= data.size) return null
            if ((data[pos / 8].toInt() shr (pos % 8)) and 1 == 1) v = v or (1L shl i)
        }
        if (signed && length in 1..63 && (v shr (length - 1)) and 1L == 1L) v -= 1L shl length
        return v
    }

    fun value(data: ByteArray): Double? = raw(data)?.let { it * factor + offset }

    /** What [data] says, e.g. "850 rpm" or "Locked". */
    fun text(data: ByteArray): String? {
        val r = raw(data) ?: return null
        values[r]?.let { return it }
        val v = r * factor + offset
        val num = if (factor == 1.0 && offset == 0.0) r.toString()
        else if (kotlin.math.abs(factor) >= 1) String.format(Locale.US, "%.0f", v)
        else String.format(Locale.US, "%.2f", v)
        return if (unit.isEmpty()) num else "$num $unit"
    }

    /** Whether it's one bit. */
    val single get() = length == 1

    /** [data] with this code set to [raw]. It keeps its length unless the code lies beyond it. */
    fun encode(data: ByteArray, raw: Long): ByteArray {
        val out = data.copyOf(maxOf(bits().max() / 8 + 1, data.size))
        bits().forEachIndexed { i, pos ->
            val b = pos / 8
            val mask = 1 shl (pos % 8)
            out[b] = if ((raw shr i) and 1L == 1L) (out[b].toInt() or mask).toByte() else (out[b].toInt() and mask.inv()).toByte()
        }
        return out
    }

    fun encodeValue(data: ByteArray, value: Double): ByteArray = encode(data, ((value - offset) / factor).roundToLong())

    /** "byte 4 bit 0" or "bytes 2-3", counting bytes and bits from 0. */
    fun where(): String {
        val b = bits()
        val bytes = b.map { it / 8 }.distinct().sorted()
        return if (length == 1) "byte ${b[0] / 8} bit ${b[0] % 8}"
        else if (bytes.size == 1) "byte ${bytes[0]} bits ${b.minOf { it % 8 }}-${b.maxOf { it % 8 }}"
        else "bytes ${bytes.first()}-${bytes.last()}"
    }

    companion object {
        const val FOUND = "Found on this car"
        const val ADDED = "Added by hand"
    }
}

/** Hex helpers for IDs and frames. */
object CanHex {
    fun id(id: Int): String = if (id > 0x7FF) String.format(Locale.US, "%08X", id) else String.format(Locale.US, "%03X", id)
    fun bytes(data: ByteArray): String = data.joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    fun parseId(s: String): Int? = s.trim().removePrefix("0x").removePrefix("0X").takeIf { it.isNotEmpty() && it.length <= 8 }?.toLongOrNull(16)
        ?.takeIf { it <= 0x1FFFFFFF }?.toInt()

    /** "01 2A ff" or "012Aff": up to 8 bytes, or null if it isn't hex. */
    fun parseBytes(s: String): ByteArray? {
        val t = s.replace(" ", "").replace(",", "").removePrefix("0x")
        if (t.length % 2 != 0 || t.length > 16) return null
        return ByteArray(t.length / 2) { i -> (t.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null).toByte() }
    }
}

/** A whole frame kept from the Send tab, to send again. */
data class SavedFrame(val name: String, val id: Int, val bytes: String)

/** The saved frames as a CSV file: name, ID, bytes. */
object SavedFramesCsv {
    fun write(list: List<SavedFrame>): String = "Name,ID,Bytes\n" +
        list.joinToString("") { "${CanCodesCsv.quote(it.name.replace('\n', ' '))},0x${CanHex.id(it.id)},${it.bytes}\n" }

    fun read(text: String): List<SavedFrame> = text.lines().drop(1).mapNotNull { line ->
        val f = CanCodesCsv.split(line)
        if (f.size < 3) return@mapNotNull null
        val id = CanHex.parseId(f[1]) ?: return@mapNotNull null
        val data = CanHex.parseBytes(f[2]) ?: return@mapNotNull null
        SavedFrame(f[0], id, CanHex.bytes(data))
    }
}

/**
 * The codes saved on the phone, as a CSV file a spreadsheet opens: one row per code. Values are written
 * "1=Locked;0=Unlocked".
 */
object CanCodesCsv {
    private val HEADER = listOf("Name", "ID", "Start bit", "Length", "Byte order", "Signed", "Factor", "Offset", "Unit", "Values", "Message", "Notes", "Source", "Works on this car")

    fun write(codes: List<CanCode>): String = buildString {
        appendLine(HEADER.joinToString(",") { quote(it) })
        for (c in codes) {
            appendLine(listOf(
                c.name, "0x" + CanHex.id(c.id), c.start.toString(), c.length.toString(), if (c.intel) "Intel" else "Motorola",
                if (c.signed) "yes" else "no", num(c.factor), num(c.offset), c.unit,
                c.values.entries.joinToString(";") { "${it.key}=${it.value}" }, c.message, c.notes, c.source, if (c.checked) "yes" else "no",
            ).joinToString(",") { quote(it) })
        }
    }

    /** The codes in [text]; rows that don't make sense are left out. */
    fun read(text: String): List<CanCode> {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val head = split(lines[0]).map { it.trim().lowercase(Locale.US) }
        fun col(name: String) = head.indexOf(name.lowercase(Locale.US))
        val iName = col("Name"); val iId = col("ID"); val iStart = col("Start bit"); val iLen = col("Length")
        if (iName < 0 || iId < 0 || iStart < 0 || iLen < 0) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val f = split(line)
            fun at(i: Int) = if (i in f.indices) f[i].trim() else ""
            val id = CanHex.parseId(at(iId)) ?: return@mapNotNull null
            val start = at(iStart).toIntOrNull()?.takeIf { it in 0..63 } ?: return@mapNotNull null
            val len = at(iLen).toIntOrNull()?.takeIf { it in 1..64 } ?: return@mapNotNull null
            CanCode(
                name = at(iName).ifEmpty { "Unnamed" }, id = id, start = start, length = len,
                intel = !at(col("Byte order")).startsWith("m", ignoreCase = true),
                signed = at(col("Signed")).startsWith("y", ignoreCase = true),
                factor = at(col("Factor")).toDoubleOrNull()?.takeIf { it != 0.0 } ?: 1.0,
                offset = at(col("Offset")).toDoubleOrNull() ?: 0.0,
                unit = at(col("Unit")),
                values = at(col("Values")).split(';').mapNotNull { p ->
                    val k = p.substringBefore('=').trim().toLongOrNull() ?: return@mapNotNull null
                    k to p.substringAfter('=').trim()
                }.toMap(),
                message = at(col("Message")), notes = at(col("Notes")),
                source = at(col("Source")).ifEmpty { CanCode.ADDED },
                checked = at(col("Works on this car")).startsWith("y", ignoreCase = true),
            )
        }
    }

    private fun num(d: Double) = if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    internal fun quote(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun split(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var q = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                q && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                ch == '"' -> q = !q
                ch == ',' && !q -> { out += cur.toString(); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        out += cur.toString()
        return out
    }
}
