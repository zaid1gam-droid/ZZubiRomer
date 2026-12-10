package dev.zzubiromer.core.rom

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

/*
 * EcuFlash's ROM metadata (the XML files in its rommetadata folder). A ROM's file (AZ1N100M.xml) gives addresses and
 * <include>s the file that describes the tables (32BITBASE.xml). Scalings are named and shared;
 * a table names its scaling, and child axes are matched to the base's by name. Switches are
 * "bloblist" scalings listing each state's bytes.
 */
object EcuFlashParser {

    sealed class Result {
        class Found(val def: RomDefinition) : Result()
        /** The ROM's file is there, but not every file it includes. */
        class MissingIncludes(val xmlId: String, val missing: List<String>) : Result()
        data object NotFound : Result()
    }

    private class Node {
        val attrs = LinkedHashMap<String, String>()
        val children = ArrayList<Node>()
        val data = ArrayList<String>()
        var description: String? = null
        fun copy(): Node = Node().also { n ->
            n.attrs.putAll(attrs); children.forEach { n.children += it.copy() }; n.data.addAll(data); n.description = description
        }
    }

    private class Scaling(val attrs: Map<String, String>, val blobs: List<Pair<String, String>>)

    private class FlashRom {
        val id = HashMap<String, String>()
        val includes = ArrayList<String>()
        val scalings = HashMap<String, Scaling>()
        val tables = LinkedHashMap<String, Node>()
    }

    private fun read(input: InputStream): List<FlashRom> {
        val roms = ArrayList<FlashRom>()
        val handler = object : DefaultHandler() {
            val stack = ArrayList<String>()
            val text = StringBuilder()
            var rom: FlashRom? = null
            val tables = ArrayList<Node>()
            var scalingName: String? = null
            var scalingAttrs: Map<String, String>? = null
            val blobs = ArrayList<Pair<String, String>>()

            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                val parent = stack.lastOrNull()
                stack += qName
                text.setLength(0)
                val r = rom
                when {
                    qName == "rom" -> rom = FlashRom().also { roms += it }
                    r == null -> Unit
                    qName == "table" -> {
                        val t = Node()
                        for (i in 0 until a.length) t.attrs[a.getQName(i)] = a.getValue(i)
                        if (parent == "rom") t.attrs["name"]?.let { r.tables.putIfAbsent(it, t) }
                        else if (parent == "table") tables.lastOrNull()?.children?.add(t)
                        tables += t
                    }
                    qName == "scaling" && parent == "rom" -> {
                        scalingAttrs = (0 until a.length).associate { a.getQName(it) to a.getValue(it) }
                        scalingName = a.getValue("name")
                        blobs.clear()
                    }
                    qName == "data" && parent == "scaling" -> {
                        val n = a.getValue("name"); val v = a.getValue("value")
                        if (n != null && v != null) blobs += n to v
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) { text.appendRange(ch, start, start + length) }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                stack.removeAt(stack.size - 1)
                val r = rom
                val parent = stack.lastOrNull()
                if (r != null) when {
                    parent == "romid" -> r.id[qName] = text.toString().trim()
                    qName == "include" && parent == "rom" -> text.toString().trim().takeIf { it.isNotEmpty() }?.let { r.includes += it }
                    qName == "table" -> tables.removeLastOrNull()
                    qName == "data" && parent == "table" -> tables.lastOrNull()?.data?.add(text.toString().trim())
                    qName == "description" && parent == "table" -> tables.lastOrNull()?.description = text.toString().trim()
                    qName == "scaling" && parent == "rom" -> {
                        val n = scalingName; val at = scalingAttrs
                        if (n != null && at != null) r.scalings[n] = Scaling(at, blobs.toList())
                        scalingName = null; scalingAttrs = null
                    }
                    qName == "rom" -> rom = null
                }
                text.setLength(0)
            }
        }
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
        reader.parse(InputSource(input))
        return roms
    }

    /** Whether [input] is an EcuFlash metadata file rather than a RomRaider one (it uses <include> / "address"). */
    fun looksLikeEcuFlash(head: String): Boolean =
        head.contains("<include>") || Regex("<table[^>]*\\saddress=\"").containsMatchIn(head) || head.contains("toexpr=")

    /**
     * Finds the ROM matching [image] among the EcuFlash [files] and builds its tables from it and
     * everything it includes (each include looked up by xmlid among the same files).
     */
    fun forImage(files: List<() -> InputStream>, image: ByteArray): Result {
        val all = files.flatMap { open -> open().use { read(it) } }
        val target = all.firstOrNull { RomDefinitionParser.matches(it.id, image) } ?: return Result.NotFound
        val byId = HashMap<String, FlashRom>()
        all.forEach { r -> r.id["xmlid"]?.let { byId.putIfAbsent(it, r) } }

        // Includes, deepest first, then the ROM itself last so it overrides them.
        val order = ArrayList<FlashRom>()
        val missing = LinkedHashSet<String>()
        fun visit(r: FlashRom, depth: Int) {
            if (r in order || depth > 20) return
            for (inc in r.includes) {
                val child = byId[inc]
                if (child == null) missing += inc else visit(child, depth + 1)
            }
            order += r
        }
        visit(target, 0)
        if (missing.isNotEmpty()) return Result.MissingIncludes(target.id["xmlid"].orEmpty(), missing.toList())

        val scalings = HashMap<String, Scaling>()
        val merged = LinkedHashMap<String, Node>()
        for (r in order) {
            scalings.putAll(r.scalings)
            for ((name, t) in r.tables) merged[name] = merged[name]?.let { merge(it, t) } ?: t.copy()
        }
        val tables = merged.values.mapNotNull { build(it, scalings) }
        val id = target.id
        var year = id["year"].orEmpty()
        year.toIntOrNull()?.let { if (it < 90) year = "20$year" }
        return Result.Found(
            RomDefinition(
                xmlId = id["xmlid"].orEmpty(),
                car = listOf(year, id["market"], id["make"], id["model"], id["submodel"], id["transmission"])
                    .filter { !it.isNullOrBlank() }.joinToString(" ").replace("Subaru ", ""),
                ecuId = id["ecuid"].orEmpty(),
                tables = tables,
                chain = order.asReversed().mapNotNull { it.id["xmlid"] },
            ),
        )
    }

    /** [b] (nearer the ROM) over [a]. Axes are matched by name, else by type, else by position. */
    private fun merge(a: Node, b: Node): Node {
        val m = a.copy()
        m.attrs.putAll(b.attrs)
        if (b.data.isNotEmpty()) { m.data.clear(); m.data.addAll(b.data) }
        b.description?.let { m.description = it }
        val used = HashSet<Int>()
        b.children.forEachIndexed { i, c ->
            val name = c.attrs["name"]; val type = c.attrs["type"]
            var k = m.children.indices.firstOrNull { it !in used && name != null && m.children[it].attrs["name"] == name }
            if (k == null) k = m.children.indices.firstOrNull { it !in used && type != null && m.children[it].attrs["type"] == type }
            if (k == null && i < m.children.size && i !in used) k = i
            if (k == null) { m.children += c.copy(); used += m.children.size - 1 }
            else { m.children[k] = merge(m.children[k], c); used += k }
        }
        return m
    }

    private fun scaling(s: Scaling?): RomScaling {
        val a = s?.attrs ?: return RomScaling.RAW
        val inc = a["inc"]?.toDoubleOrNull()
        return RomScaling(
            units = a["units"].orEmpty(),
            expression = a["toexpr"] ?: "x",
            toByte = a["frexpr"] ?: "x",
            format = a["format"] ?: "%.2f",
            fine = inc,
            coarse = inc?.times(10),
        )
    }

    private fun build(t: Node, scalings: Map<String, Scaling>): RomTable? {
        val a = t.attrs
        val name = a["name"] ?: return null
        val address = a["address"]?.let(RomDefinitionParser::parseAddress) ?: return null
        val sc = scalings[a["scaling"]]
        val type = StorageType.of(sc?.attrs?.get("storagetype"))
        fun axis(vararg types: String): RomAxis? {
            val c = t.children.firstOrNull { it.attrs["type"] in types } ?: return null
            val static = c.attrs["type"]?.startsWith("Static") == true
            val axisScaling = scalings[c.attrs["scaling"]]
            val size = c.attrs["elements"]?.toIntOrNull() ?: c.data.size.takeIf { it > 0 } ?: 1
            val axisName = c.attrs["name"] ?: ""
            return RomAxis(
                name = axisName.ifEmpty { "Axis" },
                address = if (static) null else c.attrs["address"]?.let(RomDefinitionParser::parseAddress),
                type = StorageType.of(axisScaling?.attrs?.get("storagetype")),
                scaling = scaling(axisScaling),
                size = size,
                labels = if (static) c.data.toList() else null,
                logParam = AXIS_PARAMS[axisName.trim()],
            )
        }
        if (sc?.attrs?.get("storagetype") == "bloblist") {
            val states = sc.blobs.mapNotNull { (n, v) -> hex(v)?.let { n to it } }
            if (states.isEmpty()) return null
            return table(t, name, address, TableKind.SWITCH, type, RomScaling.RAW, 1, 1, null, null, states)
        }
        return when (a["type"]?.uppercase(Locale.US)) {
            "3D" -> {
                val x = axis("X Axis", "Static X Axis"); val y = axis("Y Axis", "Static Y Axis")
                table(t, name, address, TableKind.THREE_D, type, scaling(sc), x?.size ?: 1, y?.size ?: 1, x, y, emptyList())
            }
            "2D" -> {
                val y = axis("Y Axis", "Static Y Axis", "X Axis", "Static X Axis")
                table(t, name, address, TableKind.TWO_D, type, scaling(sc), 1, y?.size ?: 1, null, y, emptyList())
            }
            "1D" -> {
                val n = a["elements"]?.toIntOrNull() ?: 1
                if (n > 1) table(t, name, address, TableKind.TWO_D, type, scaling(sc), 1, n, null, null, emptyList())
                else table(t, name, address, TableKind.ONE_D, type, scaling(sc), 1, 1, null, null, emptyList())
            }
            else -> null
        }
    }

    private fun table(
        t: Node, name: String, address: Int, kind: TableKind, type: StorageType, scaling: RomScaling,
        sizeX: Int, sizeY: Int, x: RomAxis?, y: RomAxis?, states: List<Pair<String, ByteArray>>,
    ) = RomTable(
        name = name.trim(),
        category = t.attrs["category"]?.trim().orEmpty().ifEmpty { "Other" },
        description = t.description.orEmpty(),
        kind = kind,
        address = address,
        type = type,
        scaling = scaling,
        sizeX = sizeX,
        sizeY = sizeY,
        x = x,
        y = y,
        swapXY = t.attrs["swapxy"].equals("true", true),
        logParam = null,
        states = states,
        userLevel = t.attrs["level"]?.toIntOrNull() ?: 1,
    )

    /** "0102" or "01 02" as bytes. */
    private fun hex(s: String): ByteArray? {
        val h = s.filterNot { it.isWhitespace() }.removePrefix("0x")
        if (h.isEmpty() || h.length % 2 != 0) return null
        return ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toIntOrNull(16)?.toByte() ?: return null }
    }

    /**
     * EcuFlash axes don't say which logger parameter they follow, so the live trace goes by the
     * axis name, using the parameter RomRaider's definitions give axes of that name most often.
     */
    val AXIS_PARAMS = mapOf(
        "Engine Speed" to "P8",
        "Engine Load" to "E32",
        "Coolant Temperature" to "P2",
        "Coolant Temp" to "P2",
        "Requested Torque" to "E56",
        "Throttle Plate Opening Angle" to "E38",
        "Manifold Pressure" to "E52",
        "Manifold Relative Pressure" to "P25",
        "Accelerator Pedal Angle" to "P30",
        "Intake Temperature" to "P11",
        "Atmospheric Pressure" to "P24",
        "Mass Airflow" to "P12",
        "MAF sensor" to "P18",
        "Boost Error" to "E35",
        "Throttle Angle Change" to "E54",
        "Front Oxygen Sensor" to "P54",
        "Battery Output" to "P17",
        "Throttle Position Sensor" to "P19",
        "Throttle" to "P13",
        "Vehicle Speed" to "P9",
    )
}
