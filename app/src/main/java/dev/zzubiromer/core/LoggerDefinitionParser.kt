package dev.zzubiromer.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/**
 * Parses a RomRaider logger definition (e.g. logger_STD_EN_v370.xml) - port of
 * RomRaider's LoggerDefinitionHandler, without the Swing/settings dependencies.
 */
object LoggerDefinitionParser {

    fun parse(input: InputStream): LoggerDefinition {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        val parser = factory.newSAXParser()
        val handler = Handler()
        val reader = parser.xmlReader
        reader.contentHandler = handler
        reader.errorHandler = handler
        // logger.xml references logger.dtd; never try to fetch it.
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
        reader.parse(InputSource(input))
        return LoggerDefinition(handler.version, handler.protocols)
    }

    private class ConversionBuilder(val attrs: Map<String, String?>) {
        val replace = LinkedHashMap<String, String>()
        fun build() = Conversion(
            units = attrs["units"] ?: "",
            exprText = attrs["expr"] ?: "x",
            format = attrs["format"] ?: "0",
            storageType = attrs["storagetype"],
            littleEndian = attrs["endian"].equals("little", ignoreCase = true),
            gaugeMin = attrs["gauge_min"]?.toDoubleOrNull(),
            gaugeMax = attrs["gauge_max"]?.toDoubleOrNull(),
            replace = replace,
        )
    }

    private class Handler : DefaultHandler() {
        var version: String? = null
        val protocols = mutableListOf<ProtocolDef>()

        private val text = StringBuilder()

        // protocol state
        private var protocolId: String? = null
        private var protocolBaud: Int? = null
        private var transports = mutableListOf<TransportDef>()
        private var params = mutableListOf<LoggerParam>()
        private var dtcs = mutableListOf<DtcDef>()

        // transport state
        private var transportAttrs: Map<String, String?> = emptyMap()
        private var modules = mutableListOf<ModuleDef>()

        // parameter / ecuparam state
        private var elementKind: String? = null // "parameter" | "ecuparam"
        private var pAttrs: Map<String, String?> = emptyMap()
        private var addrStrings = mutableListOf<String>()
        private var addrLength = 1
        private var addrBit = -1
        private var depends: MutableList<String>? = null
        private var conversions = mutableListOf<Conversion>()
        private var conversion: ConversionBuilder? = null
        private var ecuIds: String? = null
        private var addressByEcu = LinkedHashMap<String, EcuAddress>()

        private fun Attributes.toMap(): Map<String, String?> =
            (0 until length).associate { getQName(it) to getValue(it) }

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
            text.setLength(0)
            val a = attributes.toMap()
            when (qName) {
                "logger" -> version = a["version"]
                "protocol" -> {
                    protocolId = a["id"]
                    protocolBaud = a["baud"]?.toIntOrNull()
                    transports = mutableListOf()
                    params = mutableListOf()
                    dtcs = mutableListOf()
                }
                "transport" -> {
                    transportAttrs = a
                    modules = mutableListOf()
                }
                "module" -> {
                    val addr = a["address"] ?: return
                    modules += ModuleDef(
                        id = a["id"] ?: "",
                        desc = a["desc"] ?: "",
                        address = Hex.parseBytes(addr),
                        tester = Hex.parseBytes(a["tester"] ?: "0xF0"),
                        fastPoll = a["fastpoll"].equals("true", ignoreCase = true),
                    )
                }
                "dtcode" -> {
                    val id = a["id"] ?: return
                    val tmp = a["tmpaddr"] ?: return
                    val mem = a["memaddr"] ?: return
                    dtcs += DtcDef(
                        id = id,
                        name = a["name"] ?: id,
                        desc = a["desc"] ?: "",
                        tmpAddr = Hex.parseInt(tmp),
                        memAddr = Hex.parseInt(mem),
                        bit = a["bit"]?.toIntOrNull() ?: 0,
                    )
                }
                "parameter", "ecuparam" -> {
                    elementKind = qName
                    pAttrs = a
                    addrStrings = mutableListOf()
                    addrLength = 1
                    addrBit = -1
                    depends = null
                    conversions = mutableListOf()
                    addressByEcu = LinkedHashMap()
                }
                "ecu" -> {
                    ecuIds = a["id"]
                    addrStrings = mutableListOf()
                    addrLength = 1
                    addrBit = -1
                }
                "address" -> {
                    addrLength = a["length"]?.toIntOrNull() ?: 1
                    addrBit = a["bit"]?.toIntOrNull() ?: -1
                }
                "depends" -> depends = mutableListOf()
                "ref" -> (a["parameter"] ?: a["ecuparam"])?.let { depends?.add(it) }
                "conversion" -> conversion = ConversionBuilder(a)
                "replace" -> {
                    val v = a["value"]
                    val w = a["with"]
                    if (v != null && w != null) conversion?.replace?.put(v, w)
                }
                "switch" -> {
                    val byte = a["byte"] ?: return
                    params += LoggerParam.Switch(
                        id = a["id"] ?: return,
                        name = a["name"] ?: a["id"]!!,
                        desc = a["desc"] ?: "",
                        target = a["target"]?.toIntOrNull(),
                        address = Hex.parseInt(byte),
                        bit = a["bit"]?.toIntOrNull() ?: 0,
                        ecuByteIndex = a["ecubyteindex"]?.toIntOrNull(),
                    )
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName) {
                "address" -> text.toString().trim().takeIf { it.isNotEmpty() }?.let { addrStrings += it }
                "conversion" -> {
                    conversion?.let { conversions += it.build() }
                    conversion = null
                }
                "ecu" -> {
                    if (addrStrings.isNotEmpty()) {
                        val addr = buildAddress(addrStrings, addrLength, addrBit)
                        ecuIds?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }
                            ?.forEach { addressByEcu[it] = addr }
                    }
                    ecuIds = null
                }
                "parameter" -> {
                    val id = pAttrs["id"] ?: return
                    val name = pAttrs["name"] ?: id
                    val desc = pAttrs["desc"] ?: ""
                    val target = pAttrs["target"]?.toIntOrNull()
                    val deps = depends
                    params += if (deps != null) {
                        LoggerParam.Derived(id, name, desc, target, deps.toList(), conversions.toList())
                    } else {
                        if (addrStrings.isEmpty()) return
                        LoggerParam.Standard(
                            id, name, desc, target,
                            address = buildAddress(addrStrings, addrLength, addrBit),
                            ecuByteIndex = pAttrs["ecubyteindex"]?.toIntOrNull(),
                            ecuBit = pAttrs["ecubit"]?.toIntOrNull(),
                            conversions = conversions.toList(),
                        )
                    }
                    elementKind = null
                }
                "ecuparam" -> {
                    val id = pAttrs["id"] ?: return
                    params += LoggerParam.Extended(
                        id = id,
                        name = pAttrs["name"] ?: id,
                        desc = pAttrs["desc"] ?: "",
                        target = pAttrs["target"]?.toIntOrNull(),
                        addressByEcuId = addressByEcu.toMap(),
                        conversions = conversions.toList(),
                    )
                    elementKind = null
                }
                "transport" -> transports += TransportDef(
                    id = transportAttrs["id"] ?: "",
                    name = transportAttrs["name"] ?: "",
                    desc = transportAttrs["desc"] ?: "",
                    modules = modules.toList(),
                )
                "protocol" -> {
                    protocols += ProtocolDef(protocolId ?: "", protocolBaud, transports.toList(), params.toList(), dtcs.toList())
                    protocolId = null
                }
            }
        }

        /** Same rule as RomRaider's EcuAddressImpl.buildAddresses. */
        private fun buildAddress(strings: List<String>, length: Int, bit: Int): EcuAddress {
            val list = if (strings.size > length) {
                strings.map { Hex.parseInt(it) }
            } else {
                val start = Hex.parseInt(strings[0])
                (0 until length).map { start + it }
            }
            return EcuAddress(list, bit)
        }
    }
}
