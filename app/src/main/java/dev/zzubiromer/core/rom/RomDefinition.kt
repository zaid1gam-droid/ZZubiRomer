package dev.zzubiromer.core.rom

import dev.zzubiromer.core.Expr
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import kotlin.math.pow

/*
 * ROM tables from a RomRaider ECU definition (ecu_defs.xml), as RomRaider's editor reads them:
 * a ROM's <romid> is matched against the image, then its tables are merged down its "base" chain
 * (32BITBASE and so on), the ROM's own values winning.
 */

enum class StorageType(val bytes: Int, val signed: Boolean, val float: Boolean) {
    UINT8(1, false, false), INT8(1, true, false),
    UINT16(2, false, false), INT16(2, true, false),
    UINT32(4, false, false), INT32(4, true, false),
    FLOAT(4, true, true);

    val min: Double get() = when {
        float -> -Float.MAX_VALUE.toDouble()
        signed -> -(1L shl (bytes * 8 - 1)).toDouble()
        else -> 0.0
    }
    val max: Double get() = when {
        float -> Float.MAX_VALUE.toDouble()
        signed -> ((1L shl (bytes * 8 - 1)) - 1).toDouble()
        else -> ((1L shl (bytes * 8)) - 1).toDouble()
    }

    companion object {
        fun of(s: String?): StorageType = when (s?.lowercase(Locale.US)) {
            "int8" -> INT8
            "uint16" -> UINT16
            "int16" -> INT16
            "uint32" -> UINT32
            "int32" -> INT32
            "float" -> FLOAT
            else -> UINT8
        }
    }
}

/** How stored numbers become real ones: RomRaider's <scaling>. */
class RomScaling(
    val units: String,
    private val expression: String,
    private val toByte: String,
    private val format: String,
    val fine: Double?,
    val coarse: Double?,
    /** The definition's unit and the one to show instead (see [inUnits]); null to show it as it is. */
    private val shown: Pair<MapUnit, MapUnit>? = null,
) {
    private val toReal = runCatching { Expr.parse(expression) }.getOrNull()
    private val toRawExpr = runCatching { Expr.parse(toByte) }.getOrNull()
    private val pattern = format.ifBlank { "0.00" }
    /** EcuFlash writes formats printf-style ("%.2f", "%02x"); RomRaider as Java patterns ("0.00"). */
    private val printf = pattern.contains('%')
    private val integerPrintf = printf && Regex("%[-0-9.]*[dixX]").containsMatchIn(pattern)
    private val formatter = if (printf) null else runCatching { DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)) }.getOrNull()

    /** Whether values can be written back (the definition gives a to_byte expression). */
    val writable: Boolean get() = toRawExpr != null

    fun toReal(raw: Double): Double {
        val v = toReal?.eval { if (it == "x") raw else 0.0 } ?: raw
        return shown?.let { (from, to) -> from.to(to, v) } ?: v
    }

    fun toRaw(real: Double): Double {
        val v = shown?.let { (from, to) -> to.to(from, real) } ?: real
        return toRawExpr?.eval { if (it == "x") v else 0.0 } ?: v
    }

    /** This scaling with its numbers in the unit chosen for them, or itself if there's nothing to change. */
    fun inUnits(choice: UnitChoice): RomScaling {
        val to = choice.target(units) ?: return this
        val from = MapUnit.of(units) ?: return this
        val decimals = when {
            printf -> Regex("\\.(\\d+)").find(pattern)?.groupValues?.get(1)?.toInt() ?: 0
            else -> pattern.substringAfter('.', "").count { it == '0' || it == '#' }
        }
        val k = from.factor / to.factor
        val shownAs = when (to) {
            MapUnit.CELSIUS, MapUnit.FAHRENHEIT -> "0.#"
            MapUnit.BAR -> "0.00" + "0".repeat((decimals - 1).coerceIn(0, 2))
            MapUnit.KPA -> "0.0"
            MapUnit.PSI -> "0.00"
            MapUnit.KMH, MapUnit.MPH -> if (decimals == 0) "0" else "0.0"
        }
        val step = fine ?: 1.0
        // No step smaller than the last digit shown: pressing + should change what's on screen.
        val least = 10.0.pow(-shownAs.substringAfter('.', "").length)
        return RomScaling(
            MapUnit.rename(units, to), expression, toByte, shownAs,
            maxOf(least, niceStep(step * k)), maxOf(least, niceStep((coarse ?: (step * 10)) * k)), from to to,
        )
    }

    fun format(v: Double): String {
        if (v.isNaN()) return "—"
        if (printf) {
            val s = runCatching {
                if (integerPrintf) String.format(Locale.US, pattern.replace('i', 'd'), Math.round(v)) else String.format(Locale.US, pattern, v)
            }.getOrElse { String.format(Locale.US, "%.2f", v) }.trim()
            return if (s.matches(Regex("-0(\\.0*)?"))) s.drop(1) else s
        }
        val f = formatter ?: return String.format(Locale.US, "%.2f", v)
        return f.format(v).let { if (it == "-0" || it.matches(Regex("-0\\.0*"))) it.drop(1) else it }
    }

    companion object {
        val RAW = RomScaling("", "x", "x", "0.##", 1.0, 10.0)
    }
}

/** An axis of a 2D or 3D table: stored in the ROM, or fixed labels ("Static" axes). */
class RomAxis(
    val name: String,
    val address: Int?,
    val type: StorageType,
    val scaling: RomScaling,
    val size: Int,
    /** Labels of a static axis, which isn't stored in the ROM. */
    val labels: List<String>?,
    /** The logger parameter that the ECU looks this axis up with (RomRaider's logparam). */
    val logParam: String?,
)

enum class TableKind { ONE_D, TWO_D, THREE_D, SWITCH }

class RomTable(
    val name: String,
    val category: String,
    val description: String,
    val kind: TableKind,
    val address: Int,
    val type: StorageType,
    val scaling: RomScaling,
    /** Columns (3D only). */
    val sizeX: Int,
    /** Rows (2D and 3D). */
    val sizeY: Int,
    val x: RomAxis?,
    val y: RomAxis?,
    /** Stored column by column instead of row by row. */
    val swapXY: Boolean,
    /** The logger parameter that shows the value the ECU took from this table. */
    val logParam: String?,
    /** Switch states: name and the bytes that mean it. */
    val states: List<Pair<String, ByteArray>>,
    val userLevel: Int,
) {
    val cells: Int get() = when (kind) {
        TableKind.ONE_D -> 1
        TableKind.TWO_D -> sizeY
        TableKind.THREE_D -> sizeX * sizeY
        TableKind.SWITCH -> 0
    }

    /** Where cell (column [cx], row [cy]) is stored. */
    fun cellAddress(cx: Int, cy: Int): Int {
        val i = when (kind) {
            TableKind.THREE_D -> if (swapXY) cx * sizeY + cy else cy * sizeX + cx
            else -> cy
        }
        return address + i * type.bytes
    }

    /** Bytes the table's data takes up (switches: their state length). */
    val length: Int get() = if (kind == TableKind.SWITCH) states.firstOrNull()?.second?.size ?: 0 else cells * type.bytes
}

/** The ROM a definition file describes, with its tables. */
class RomDefinition(
    val xmlId: String,
    /** e.g. "2014 EDM Impreza STI MT" */
    val car: String,
    val ecuId: String,
    val tables: List<RomTable>,
    /** Every xmlid in the inheritance chain, ROM first. */
    val chain: List<String>,
)

object RomDefinitionParser {

    /** A <table> as written, before it's merged with its base. */
    private class Raw {
        val attrs = LinkedHashMap<String, String>()
        var scaling: Map<String, String>? = null
        val children = LinkedHashMap<String, Raw>()
        val data = ArrayList<String>()
        val states = ArrayList<Pair<String, String>>()
        var description: String? = null
    }

    private class RomEntry(val index: Int, val base: String?) {
        val id = HashMap<String, String>()
        val tables = LinkedHashMap<String, Raw>()
    }

    /** The <romid> of every ROM in the file, in order. */
    private fun readIds(input: InputStream): List<RomEntry> {
        val roms = ArrayList<RomEntry>()
        parse(input, object : DefaultHandler() {
            val stack = ArrayList<String>()
            val text = StringBuilder()
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                stack += qName
                text.setLength(0)
                if (qName == "rom") roms += RomEntry(roms.size, a.getValue("base"))
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { text.appendRange(ch, start, start + length) }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                stack.removeAt(stack.size - 1)
                if (stack.lastOrNull() == "romid") roms.lastOrNull()?.id?.put(qName, text.toString().trim())
                text.setLength(0)
            }
        })
        return roms
    }

    /** The <romid> fields of the ROM whose id string is [calId], e.g. its memmodel and flashmethod; null if there's none. */
    fun romId(open: () -> InputStream, calId: String): Map<String, String>? =
        open().use { readIds(it) }.firstOrNull { it.id["internalidstring"].equals(calId, ignoreCase = true) }?.id

    /** The car of a <romid>, e.g. "2014 EDM Impreza STI MT". */
    fun carName(id: Map<String, String>): String = carString(id)

    /** Reads the tables of the ROMs at [wanted] (indices into the file's ROMs). */
    private fun readTables(input: InputStream, wanted: Set<Int>): Map<Int, RomEntry> {
        val out = HashMap<Int, RomEntry>()
        parse(input, object : DefaultHandler() {
            val stack = ArrayList<String>()
            val text = StringBuilder()
            var romIndex = -1
            var rom: RomEntry? = null
            val tables = ArrayList<Raw>()

            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                val parent = stack.lastOrNull()
                stack += qName
                text.setLength(0)
                if (qName == "rom") {
                    romIndex++
                    rom = if (romIndex in wanted) RomEntry(romIndex, a.getValue("base")).also { out[romIndex] = it } else null
                    return
                }
                val r = rom ?: return
                when (qName) {
                    "table" -> {
                        val t = Raw()
                        for (i in 0 until a.length) t.attrs[a.getQName(i)] = a.getValue(i)
                        if (parent == "rom") {
                            val name = t.attrs["name"]
                            if (name != null) r.tables.putIfAbsent(name, t)
                        } else if (parent == "table") {
                            val owner = tables.lastOrNull()
                            val key = t.attrs["type"] ?: t.attrs["name"] ?: "child${owner?.children?.size}"
                            owner?.children?.putIfAbsent(key, t)
                        }
                        tables += t
                    }
                    "scaling" -> tables.lastOrNull()?.let { t ->
                        if (t.scaling == null) t.scaling = (0 until a.length).associate { a.getQName(it) to a.getValue(it) }
                    }
                    "state" -> tables.lastOrNull()?.let { t ->
                        val n = a.getValue("name"); val d = a.getValue("data")
                        if (n != null && d != null) t.states += n to d
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) { text.appendRange(ch, start, start + length) }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                stack.removeAt(stack.size - 1)
                if (rom != null) {
                    when (qName) {
                        "table" -> tables.removeLastOrNull()
                        "data" -> tables.lastOrNull()?.data?.add(text.toString().trim())
                        "description" -> tables.lastOrNull()?.description = text.toString().trim()
                        "rom" -> rom = null
                    }
                }
                text.setLength(0)
            }
        })
        return out
    }

    private fun parse(input: InputStream, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
        reader.parse(InputSource(input))
    }

    /**
     * Finds the ROM in the definition file whose id matches [image] and reads its tables.
     * [open] is called twice (the file is read once for ids, once for tables). Null if the file
     * has no definition for this ROM.
     */
    fun forImage(open: () -> InputStream, image: ByteArray): RomDefinition? {
        val roms = open().use { readIds(it) }
        val target = roms.firstOrNull { matches(it.id, image) } ?: return null
        val byXmlId = HashMap<String, RomEntry>()
        roms.forEach { r -> r.id["xmlid"]?.let { byXmlId.putIfAbsent(it, r) } }
        val chain = mutableListOf(target)
        var base = target.base
        while (base != null && chain.size < 20) {
            val parent = byXmlId[base] ?: break
            if (parent in chain) break
            chain += parent
            base = parent.base
        }
        val read = open().use { readTables(it, chain.map { it.index }.toSet()) }
        // Base first, so each ROM down the chain overrides what it inherits.
        val merged = LinkedHashMap<String, Raw>()
        for (r in chain.asReversed()) {
            val entry = read[r.index] ?: continue
            for ((name, t) in entry.tables) merged[name] = merged[name]?.let { merge(it, t) } ?: t
        }
        val tables = merged.values.mapNotNull { build(it) }
        val id = target.id
        return RomDefinition(
            xmlId = id["xmlid"].orEmpty(),
            car = carString(id),
            ecuId = id["ecuid"].orEmpty(),
            tables = tables,
            chain = chain.mapNotNull { it.id["xmlid"] },
        )
    }

    /** The ROM's <romid> says which id string is where in the image. */
    fun matches(id: Map<String, String>, image: ByteArray): Boolean {
        val at = id["internalidaddress"]?.let(::parseAddress) ?: return false
        val want = id["internalidstring"]?.takeIf { it.isNotBlank() } ?: return false
        if (at < 0 || at + want.length > image.size) return false
        return want.indices.all { image[at + it].toInt().toChar() == want[it] }
    }

    private fun merge(a: Raw, b: Raw): Raw {
        val m = Raw()
        m.attrs.putAll(a.attrs); m.attrs.putAll(b.attrs)
        m.scaling = b.scaling ?: a.scaling
        for (k in a.children.keys + b.children.keys) {
            val ca = a.children[k]; val cb = b.children[k]
            m.children[k] = if (ca != null && cb != null) merge(ca, cb) else (cb ?: ca)!!
        }
        m.data.addAll(b.data.ifEmpty { a.data })
        m.states.addAll(b.states.ifEmpty { a.states })
        m.description = b.description ?: a.description
        return m
    }

    fun parseAddress(s: String): Int? = s.trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)

    private fun scaling(attrs: Map<String, String>?): RomScaling {
        if (attrs == null) return RomScaling.RAW
        return RomScaling(
            units = attrs["units"].orEmpty(),
            expression = attrs["expression"] ?: "x",
            toByte = attrs["to_byte"] ?: "x",
            format = attrs["format"] ?: "0.00",
            fine = attrs["fineincrement"]?.toDoubleOrNull(),
            coarse = attrs["coarseincrement"]?.toDoubleOrNull(),
        )
    }

    private fun build(t: Raw): RomTable? {
        val a = t.attrs
        val name = a["name"] ?: return null
        val address = a["storageaddress"]?.let(::parseAddress) ?: return null
        val kind = when (a["type"]?.lowercase(Locale.US)) {
            "3d" -> TableKind.THREE_D
            "2d" -> TableKind.TWO_D
            "switch" -> TableKind.SWITCH
            "1d" -> TableKind.ONE_D
            else -> return null // Bitwise switches and other types aren't shown.
        }
        val type = StorageType.of(a["storagetype"])
        fun axis(key: String, size: Int): RomAxis? {
            val c = t.children[key] ?: t.children["Static $key"] ?: return null
            val static = c.attrs["type"]?.startsWith("Static") == true || c.attrs["storageaddress"] == null
            return RomAxis(
                name = c.attrs["name"] ?: key,
                address = if (static) null else c.attrs["storageaddress"]?.let(::parseAddress),
                type = StorageType.of(c.attrs["storagetype"]),
                scaling = scaling(c.scaling),
                size = if (static && c.data.isNotEmpty()) c.data.size else size,
                labels = if (static) c.data.toList() else null,
                logParam = c.attrs["logparam"],
            )
        }
        var sizeX = a["sizex"]?.toIntOrNull() ?: 1
        var sizeY = a["sizey"]?.toIntOrNull() ?: 1
        val x: RomAxis?
        val y: RomAxis?
        when (kind) {
            TableKind.THREE_D -> {
                x = axis("X Axis", sizeX); y = axis("Y Axis", sizeY)
                if (x?.labels != null) sizeX = x.size
                if (y?.labels != null) sizeY = y.size
            }
            TableKind.TWO_D -> {
                // Some 2D tables give their axis as "X Axis"; the data runs along it either way.
                y = axis("Y Axis", sizeY) ?: axis("X Axis", sizeY)
                x = null
                if (y?.labels != null) sizeY = y.size
            }
            else -> { x = null; y = null; sizeX = 1; sizeY = 1 }
        }
        val states = t.states.mapNotNull { (n, d) -> hexBytes(d)?.let { n to it } }
        if (kind == TableKind.SWITCH && states.isEmpty()) return null
        return RomTable(
            name = name.trim(),
            category = a["category"]?.trim().orEmpty().ifEmpty { "Other" },
            description = t.description.orEmpty(),
            kind = kind,
            address = address,
            type = type,
            scaling = scaling(t.scaling),
            sizeX = sizeX,
            sizeY = sizeY,
            x = x,
            y = y,
            swapXY = a["swapxy"].equals("true", true),
            logParam = a["logparam"],
            states = states,
            userLevel = a["userlevel"]?.toIntOrNull() ?: 1,
        )
    }

    private fun hexBytes(s: String): ByteArray? {
        val parts = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return ByteArray(parts.size) { parts[it].toIntOrNull(16)?.toByte() ?: return null }
    }

    private fun carString(id: Map<String, String>): String {
        var year = id["year"].orEmpty()
        year.toIntOrNull()?.let { if (it < 90) year = "20$year" }
        return listOf(year, id["market"], id["make"], id["model"], id["submodel"], id["transmission"])
            .filter { !it.isNullOrBlank() }.joinToString(" ").replace("Subaru ", "")
    }
}
