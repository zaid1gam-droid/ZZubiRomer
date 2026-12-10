package dev.zzubiromer.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/** The parts of a RomRaider ECU definition (ecu_defs.xml) the learning view needs. */
data class EcuRomDefinition(
    val calId: String,
    val ecuId: String,
    /** e.g. "2004 USDM Impreza WRX STi 6MT" */
    val description: String,
    /** Table attributes merged along the inheritance chain (the ROM's own values win). */
    private val tables: Map<String, Map<String, String>>,
) {
    /** The first of [names] that has a storage address, with its table + scaling attributes. */
    fun table(names: List<String>): Map<String, String>? =
        names.firstNotNullOfOrNull { n -> tables[n]?.takeIf { it.containsKey("storageaddress") } }
}

/**
 * Streams a RomRaider ECU definition file and returns the ROM whose `ecuid` matches,
 * with the requested tables resolved through its `base` inheritance chain - port of
 * RomRaider's EcuDefinitionHandler + EcuDefinitionInheritanceList + EcuTableDefinitionHandler.
 * Only the wanted tables are kept, so large definition files stay cheap to read.
 */
object EcuDefinitionParser {

    private class Rom(val base: String?) {
        val romId = HashMap<String, String>()
        /** table name -> attributes (table, then its scaling) */
        val tables = HashMap<String, LinkedHashMap<String, String>>()
    }

    fun parse(input: InputStream, ecuId: String, tableNames: Set<String>): EcuRomDefinition? {
        val roms = mutableListOf<Rom>()
        val handler = object : DefaultHandler() {
            val stack = ArrayList<String>()
            val text = StringBuilder()
            var rom: Rom? = null
            var table: LinkedHashMap<String, String>? = null

            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                val parent = stack.lastOrNull()
                stack += qName
                text.setLength(0)
                when {
                    qName == "rom" -> rom = Rom(a.getValue("base")).also { roms += it }
                    qName == "table" && parent == "rom" -> {
                        val name = a.getValue("name")
                        table = if (name != null && name in tableNames) {
                            LinkedHashMap<String, String>().also { t ->
                                addAll(t, a)
                                rom?.tables?.putIfAbsent(name, t)
                            }
                        } else {
                            null
                        }
                    }
                    qName == "scaling" && parent == "table" && stack.getOrNull(stack.size - 3) == "rom" ->
                        table?.let { addAll(it, a) }
                }
            }

            private fun addAll(t: MutableMap<String, String>, a: Attributes) {
                for (i in 0 until a.length) t.putIfAbsent(a.getQName(i), a.getValue(i))
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                text.appendRange(ch, start, start + length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                stack.removeAt(stack.size - 1)
                if (stack.lastOrNull() == "romid") rom?.romId?.put(qName, text.toString().trim())
                if (qName == "table" && stack.lastOrNull() == "rom") table = null
                if (qName == "rom") rom = null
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

        val target = roms.firstOrNull { it.romId["ecuid"].equals(ecuId, ignoreCase = true) } ?: return null
        val byXmlId = roms.filter { it.romId["xmlid"] != null }.associateBy { it.romId["xmlid"]!! }

        // Inheritance chain: this ROM, its base, that one's base ... up to and including *BASE.
        val chain = mutableListOf(target)
        var base = target.base
        while (base != null && chain.size < 20) {
            val parent = byXmlId[base] ?: break
            if (parent in chain) break
            chain += parent
            if (base.contains("BASE")) break
            base = parent.base
        }

        val merged = HashMap<String, MutableMap<String, String>>()
        for (rom in chain) {
            for ((name, attrs) in rom.tables) {
                val m = merged.getOrPut(name) { LinkedHashMap() }
                attrs.forEach { (k, v) -> m.putIfAbsent(k, v) }
            }
        }

        val id = target.romId
        return EcuRomDefinition(
            calId = id["internalidstring"] ?: id["xmlid"] ?: "",
            ecuId = id["ecuid"] ?: ecuId,
            description = carString(id),
            tables = merged,
        )
    }

    /** RomRaider's car string: year market make model submodel transmission, without "Subaru ". */
    private fun carString(id: Map<String, String>): String {
        var year = id["year"].orEmpty()
        if (year.isNotEmpty()) {
            val n = year.toIntOrNull()
            if ((n != null && n < 90) || (n == null && (year.contains('/') || year.contains('-')) && year.length < 6)) {
                year = "20$year"
            }
        }
        return listOf(year, id["market"], id["make"], id["model"], id["submodel"], id["transmission"])
            .filter { !it.isNullOrBlank() }
            .joinToString(" ")
            .replace("Subaru ", "")
    }
}
