/*
 * External sensor plugins, ported from RomRaider's logger/external packages
 * (Copyright (C) 2006-2021 RomRaider.com, GNU General Public License v2 or later).
 * The byte formats, item names and conversion formulas follow RomRaider's code.
 */
package dev.zzubiromer.logger.external

import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.LoggerParam
import java.nio.ByteBuffer

/**
 * Reads one device's data stream. The runner feeds it every byte that arrives and writes back
 * whatever it asks to send. Values come out through [emit] as the device's own number ("x"),
 * keyed by the sensor's short key; the sensor's conversions turn that into units.
 */
abstract class ExternalDecoder {
    /** Set by the runner: a sensor's new value. */
    var emit: (key: String, x: Double) -> Unit = { _, _ -> }

    /** Set by the runner: a message for the app's Log (device errors). */
    var note: (String) -> Unit = {}

    /**
     * Set by the runner: what the device says it's doing when that isn't giving readings (warming
     * up, calibrating, an error), shown under the plugin. Null once readings are normal.
     */
    var says: (String?) -> Unit = {}

    /** Bytes to send when the port opens, each after a pause of [Command.pauseMs]. */
    open fun opening(): List<Command> = emptyList()

    /** One byte from the device. Returns bytes to send back, or null. */
    abstract fun push(b: Byte): ByteArray?

    /** Nothing has come for a while: something to send to wake the device, or null. */
    open fun idle(): ByteArray? = null

    /** Bytes to send before the port closes. */
    open fun closing(): ByteArray? = null
}

class Command(val bytes: ByteArray, val pauseMs: Long = 0)

/** A device RomRaider has a plugin for, with the sensors it gives. */
class ExternalPlugin(
    val id: String,
    /** As in RomRaider's Plugins menu. */
    val name: String,
    val baud: Int,
    val sensors: List<LoggerParam.External>,
    /** Why it can't be used on a phone, or null if it can. */
    val unavailable: String? = null,
    val decoder: () -> ExternalDecoder,
) {
    fun key(sensor: LoggerParam.External): String = sensor.id.removePrefix("X_${id}_")
}

object ExternalPlugins {

    // ---- conversions (RomRaider's core SensorConversions sets) --------------------------

    private fun c(units: String, expr: String, format: String, min: Double? = null, max: Double? = null) =
        Conversion(units, expr, format, null, false, min, max, emptyMap())

    private val FUELS = listOf(
        // units, stoichiometric AFR, gauge min, max
        Fuel("AFR Gasoline", 14.7, 9.0, 20.0),
        Fuel("AFR Ethanol", 9.0, 5.0, 12.0),
        Fuel("AFR Diesel", 14.6, 9.0, 20.0),
        Fuel("AFR Methanol", 6.4, 4.0, 9.0),
        Fuel("AFR LPG", 15.5, 9.0, 20.0),
        Fuel("AFR CNG", 17.2, 9.0, 20.0),
        Fuel("AFR Hydrogen", 34.0, 20.0, 46.0),
    )

    private class Fuel(val units: String, val stoich: Double, val min: Double, val max: Double)

    private fun lambdaConv() = c("Lambda", "x", "0.00", 0.6, 1.4)

    /** The device sends lambda. Gasoline AFR first, as in RomRaider. */
    private fun fromLambda(lambdaFirst: Boolean = false): List<Conversion> {
        val afr = FUELS.map { c(it.units, "x*${it.stoich}", "0.00", it.min, it.max) }
        return if (lambdaFirst) listOf(lambdaConv()) + afr else listOf(afr[0], lambdaConv()) + afr.drop(1)
    }

    /** The device sends gasoline AFR. */
    private fun fromAfr(lambdaFirst: Boolean = false): List<Conversion> {
        val afr = FUELS.map { c(it.units, if (it.stoich == 14.7) "x" else "x*${it.stoich}/14.7", "0.00", it.min, it.max) }
        val lambda = c("Lambda", "x/14.7", "0.00", 0.6, 1.4)
        return if (lambdaFirst) listOf(lambda) + afr else listOf(afr[0], lambda) + afr.drop(1)
    }

    private fun tempC(min: Double, max: Double) = listOf(c("C", "x", "0.0", min, max), c("F", "x*9/5+32", "0.0", min * 9 / 5 + 32, max * 9 / 5 + 32))
    private fun tempF(min: Double, max: Double) = listOf(c("F", "x", "0.0", min, max), c("C", "(x-32)*5/9", "0.0", (min - 32) * 5 / 9, (max - 32) * 5 / 9))
    private fun psi(min: Double, max: Double) = listOf(
        c("psi", "x", "0.00", min, max), c("bar", "x*0.0689475728", "0.00", min * 0.0689, max * 0.0689),
        c("kPa", "x*6.89475728", "0.0", min * 6.895, max * 6.895),
    )

    private fun sensor(plugin: String, key: String, name: String, conversions: List<Conversion>) =
        LoggerParam.External("X_${plugin}_$key", name, "$name data", plugin, conversions)

    // ---- the plugins, in RomRaider's menu order -----------------------------------------

    val all: List<ExternalPlugin> by lazy {
        listOf(
            ExternalPlugin(
                "AEM", "AEM UEGO AFR [9600 baud]", 9600,
                listOf(sensor("AEM", "AFR", "AEM UEGO Wideband [9600 baud]", fromAfr())),
            ) { LineDecoder(splitTabs = true) { v -> v.getOrNull(0)?.let { mapOf("AFR" to it) } } },
            ExternalPlugin(
                "AEMXWIFI", "AEM X-Wifi Controller", 115200,
                listOf(
                    sensor("AEMXWIFI", "UEGO", "AEM X-Wifi Wideband", fromLambda()),
                    sensor("AEMXWIFI", "EGT1", "AEM X-Wifi EGT 1", tempF(-40.0, 2000.0)),
                    sensor("AEMXWIFI", "EGT2", "AEM X-Wifi EGT 2", tempF(-40.0, 2000.0)),
                ),
            ) { LineDecoder(splitOn = ',') { v -> indexed(v, "UEGO", "EGT1", "EGT2") } },
            ExternalPlugin(
                "AEM2", "AEM UEGO Lambda [19200]", 19200,
                listOf(sensor("AEM2", "LAMBDA", "AEM UEGO Wideband [19200 baud]", fromLambda(lambdaFirst = true))),
            ) { LineDecoder(splitTabs = true) { v -> v.getOrNull(0)?.let { mapOf("LAMBDA" to it) } } },
            ExternalPlugin(
                "APSX", "APSX D1|D2 WBO2", 9600,
                listOf(sensor("APSX", "AFR", "APSX Wideband AFR", fromAfr())),
            ) { ApsxDecoder() },
            ExternalPlugin(
                "ECOTRONS", "ECOTRONS Accurate Lambda Meter", 115200,
                listOf(
                    sensor("ECOTRONS", "O21", "ECOTRONS ALM O2 Concentration 1", listOf(c("%", "x", "0.0", 0.0, 100.0))),
                    sensor("ECOTRONS", "O22", "ECOTRONS ALM O2 Concentration 2", listOf(c("%", "x", "0.0", 0.0, 100.0))),
                    sensor("ECOTRONS", "RPM", "ECOTRONS ALM RPM", listOf(c("rpm", "x", "0", 0.0, 15000.0))),
                    sensor("ECOTRONS", "TEMP1", "ECOTRONS ALM Temperature 1", tempC(-40.0, 1000.0)),
                    sensor("ECOTRONS", "TEMP2", "ECOTRONS ALM Temperature 2", tempC(-40.0, 1000.0)),
                    sensor("ECOTRONS", "VDC1", "ECOTRONS ALM VDC 1", listOf(c("VDC", "x", "0.00", 0.0, 5.0))),
                    sensor("ECOTRONS", "VDC2", "ECOTRONS ALM VDC 2", listOf(c("VDC", "x", "0.00", 0.0, 5.0))),
                    sensor("ECOTRONS", "AFR1", "ECOTRONS ALM lambda 1", fromLambda()),
                    sensor("ECOTRONS", "AFR2", "ECOTRONS ALM lambda 2", fromLambda()),
                ),
            ) { EcotronsDecoder() },
            ExternalPlugin(
                "NAW", "14Point7 NAW_7S UEGO", 9600,
                listOf(sensor("NAW", "LAMBDA", "14Point7 NAW_7S UEGO", fromLambda(lambdaFirst = true))),
            ) { NawDecoder() },
            ExternalPlugin(
                "INNOVATE", "Innovate Wideband AFR", 19200,
                listOf(sensor("INNOVATE", "AFR", "Innovate Wideband AFR", fromAfr())),
            ) { InnovateDecoder() },
            ExternalPlugin(
                "MRF", "MRF Stealth Gauge", 9600,
                listOf(
                    sensor("MRF", "EGT", "MRF Stealth Gauge EGT", tempF(-40.0, 2000.0)),
                    sensor("MRF", "FUEL_PRESS", "MRF Stealth Gauge Fuel Press", psi(0.0, 50.0)),
                    sensor("MRF", "MAP", "MRF Stealth Gauge MAP", psi(-10.0, 30.0)),
                    sensor("MRF", "MANIFOLD_TEMP", "MRF Stealth Gauge Manifold Temp", tempF(-40.0, 140.0)),
                    sensor("MRF", "OIL_PRESS", "MRF Stealth Gauge Oil Press", psi(0.0, 150.0)),
                    sensor("MRF", "OIL_TEMP", "MRF Stealth Gauge Oil Temp", tempF(-40.0, 320.0)),
                    sensor("MRF", "AFR", "MRF Stealth Gauge Wideband", fromAfr()),
                ),
            ) { LineDecoder(splitOn = ',') { v -> indexed(v, "OIL_TEMP", "EGT", "MAP", "OIL_PRESS", "AFR", "FUEL_PRESS", "MANIFOLD_TEMP") } },
            ExternalPlugin(
                "PHIDGET", "Phidget InterfaceKit", 0, emptyList(),
                unavailable = "Needs Phidget's own driver, which has no Android version.",
            ) { throw UnsupportedOperationException() },
            ExternalPlugin("PLX", "PLX SM-AFR", 19200, PlxDecoder.sensors) { PlxDecoder() },
            ExternalPlugin("TE", "Tech Edge (Format 2.0)", 19200, TechEdgeDecoder.sensors) { TechEdgeDecoder() },
            ExternalPlugin(
                "TXST", "TXS Tuner Logger", 19200,
                listOf(
                    sensor("TXST", "LITE_AFR", "TXS Tuner Lite AFR", fromAfr()),
                    sensor("TXST", "PRO_AFR", "TXS Tuner Pro AFR", fromAfr(lambdaFirst = true)),
                    sensor("TXST", "PRO_KNOCK", "TXS Tuner Pro Knock", listOf(c("knock", "x", "0", 0.0, 100.0))),
                    sensor("TXST", "PRO_RPM", "TXS Tuner Pro RPM", listOf(c("rpm", "x", "0", 0.0, 10000.0))),
                ),
            ) { TxsDecoder("t", mapOf("LITE_AFR" to 0, "PRO_RPM" to 0, "PRO_AFR" to 1, "PRO_KNOCK" to 11)) },
            ExternalPlugin(
                "TXSU", "TXS UTEC Logger", 19200,
                listOf(
                    sensor("TXSU", "AFR", "TXS UTEC AFR", fromAfr()),
                    sensor("TXSU", "BOOST", "TXS UTEC BOOST", listOf(c("psi", "x", "0.0", -15.0, 30.0))),
                    sensor("TXSU", "ECUIGN", "TXS UTEC ECUIGN", listOf(c("ign", "x", "0.00", -15.0, 60.0))),
                    sensor("TXSU", "IDC", "TXS UTEC IDC", listOf(c("%", "x", "0", 0.0, 125.0))),
                    sensor("TXSU", "KNOCK", "TXS UTEC KNOCK", listOf(c("knock", "x", "0", 0.0, 100.0))),
                    sensor("TXSU", "LOAD", "TXS UTEC LOAD", listOf(c("load", "x", "0", 0.0, 100.0))),
                    sensor("TXSU", "MAFV", "TXS UTEC MAFV", listOf(c("mafv", "x", "0.00", 0.0, 5.0))),
                    sensor("TXSU", "MAPVE_MODFUEL", "TXS UTEC MAPVE/MODFUEL", listOf(c("modfuel %", "x", "0.00", -50.0, 50.0), c("mapve", "x", "0", 0.0, 200.0))),
                    sensor("TXSU", "MODIGN", "TXS UTEC MODIGN", listOf(c("ign", "x", "0.00", -15.0, 60.0))),
                    sensor("TXSU", "MODMAFV", "TXS UTEC MODMAFV", listOf(c("mafv", "x", "0.00", 0.0, 5.0))),
                    sensor("TXSU", "RPM", "TXS UTEC RPM", listOf(c("rpm", "x", "0", 0.0, 10000.0))),
                    sensor("TXSU", "TPS", "TXS UTEC TPS", listOf(c("tps", "x", "0", 0.0, 100.0))),
                ),
            ) {
                TxsDecoder(
                    "u",
                    mapOf(
                        "RPM" to 0, "BOOST" to 1, "MAFV" to 2, "TPS" to 3, "LOAD" to 4, "KNOCK" to 5, "ECUIGN" to 7,
                        "IDC" to 8, "MODIGN" to 9, "MAPVE_MODFUEL" to 10, "MODMAFV" to 12, "AFR" to 13,
                    ),
                )
            },
            ExternalPlugin("ZT2", "Zeitronix ZT-2", 9600, Zt2Decoder.sensors) { Zt2Decoder() },
        )
    }

    /** Every sensor of every plugin, for the Parameters list. */
    val sensors: List<LoggerParam.External> by lazy { all.flatMap { it.sensors } }

    fun plugin(id: String): ExternalPlugin? = all.firstOrNull { it.id == id }

    private fun indexed(values: List<Double?>, vararg keys: String): Map<String, Double> =
        keys.withIndex().mapNotNull { (i, k) -> values.getOrNull(i)?.let { k to it } }.toMap()

    // ---- decoders -----------------------------------------------------------------------

    /** Text lines; fields split on tabs (or [splitOn]); unreadable fields are 0, as in RomRaider. */
    class LineDecoder(
        private val splitTabs: Boolean = false,
        private val splitOn: Char = '\t',
        private val pick: (List<Double?>) -> Map<String, Double>?,
    ) : ExternalDecoder() {
        private val line = StringBuilder()
        override fun push(b: Byte): ByteArray? {
            val ch = (b.toInt() and 0xFF).toChar()
            if (ch == '\n' || ch == '\r') {
                if (line.isNotBlank()) {
                    val fields = line.split(if (splitTabs) '\t' else splitOn).map { it.trim().toDoubleOrNull() ?: 0.0 }
                    pick(fields)?.forEach { (k, v) -> emit(k, v) }
                }
                line.clear()
            } else if (line.length < 512) {
                line.append(ch)
            }
            return null
        }
    }

    /** APSX: one byte per sample, AFR = byte / 10. */
    class ApsxDecoder : ExternalDecoder() {
        override fun push(b: Byte): ByteArray? {
            emit("AFR", (b.toInt() and 0xFF) / 10.0)
            return null
        }
    }

    /**
     * Innovate MTS serial stream (LC-1, LC-2, LM-2 and the older LM-1 packet). A header word
     * 1x11xx1x 1xxxxxxx gives the number of words that follow; the first two words of an LC-1
     * are its status, the fuel's AFR multiplier and lambda. AFR = (lambda + 500) * af / 10000.
     */
    class InnovateDecoder : ExternalDecoder() {
        private var state = 0 // 0 = hunting, 1 = MTS header low byte, 2 = LM-1 low byte, 3 = body
        private var b0 = 0
        private var body = ByteArray(0)
        private var have = 0
        private var lastStatus = -1

        override fun push(b: Byte): ByteArray? {
            val v = b.toInt() and 0xFF
            when (state) {
                0 -> {
                    b0 = v
                    state = when {
                        v and 0xB2 == 0xB2 -> 1
                        v and 0x80 == 0x80 && v and 0x22 == 0 -> 2
                        else -> 0
                    }
                }
                1 -> if (v and 0x80 == 0x80) {
                    val words = ((b0 and 1) shl 7) or (v and 0x7F)
                    if (words == 0) state = 0 else { body = ByteArray(words * 2); have = 0; state = 3 }
                } else state = 0
                2 -> if (v and 0x80 == 0) {
                    body = ByteArray(16); body[0] = b0.toByte(); body[1] = b; have = 2; state = 3
                } else state = 0
                3 -> {
                    body[have++] = b
                    if (have == body.size) { state = 0; process(body) }
                }
            }
            return null
        }

        private fun process(bytes: ByteArray) {
            if (bytes.size < 4) return
            val s = bytes[0].toInt() and 0xFF
            val lambda = ((bytes[2].toInt() and 63) shl 7) or (bytes[3].toInt() and 0x7F)
            val status = (s shr 2) and 7
            val text = statusText(status, lambda)
            says(text)
            val key = if (status == 6) 60 + lambda else status
            if (key != lastStatus) {
                lastStatus = key
                note((text ?: "Reading normally") + " (" + bytes.take(4).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) } + ")")
            }
            when (status) {
                // As RomRaider: an error shows as minus its code; other states give no reading.
                6 -> emit("AFR", -lambda.toDouble())
                0 -> {
                    val af = ((s and 1) shl 7) or (bytes[1].toInt() and 0x7F)
                    val afr = (lambda + 500) * af / 10000.0
                    emit("AFR", minOf(afr, MAX_AFR))
                }
            }
        }

        companion object {
            const val MAX_AFR = 20.33

            /** The MTS lambda status (3 bits) in words; null for a normal reading. */
            fun statusText(status: Int, lambda: Int): String? = when (status) {
                0 -> null
                1 -> "In free air: O2 ${"%.1f".format(java.util.Locale.US, lambda / 10.0)} %, no AFR"
                2 -> "Free-air calibration in progress"
                3 -> "Needs free-air calibration"
                4 -> "Warming up"
                5 -> "Heater calibration"
                6 -> "Error code $lambda (see the controller's manual)"
                else -> "Unknown status $status"
            }
        }
    }

    /** PLX iMFD: 0x80 starts, 0x40 resets; then sensor type, instance and value, 6 bits per byte. */
    class PlxDecoder : ExternalDecoder() {
        private var state = 0
        private var partial = 0
        private var type = -1
        private var instance = 0

        override fun push(b: Byte): ByteArray? {
            val v = b.toInt() and 0xFF
            if (v == 0x80) { state = 1; return null }
            if (v == 0x40) { state = 0; return null }
            when (state) {
                1 -> { partial = v; state = 2 }
                2 -> { type = (partial shl 6) or v; state = 3 }
                3 -> { instance = v; state = 4 }
                4 -> { partial = v; state = 5 }
                5 -> {
                    state = 1
                    val raw = (partial shl 6) or v
                    if (instance == 0) TYPES[type]?.let { emit(it, raw.toDouble()) }
                }
            }
            return null
        }

        companion object {
            /** PLX sensor address to sensor key. */
            private val TYPES = mapOf(
                0 to "WIDEBAND", 1 to "EGT", 2 to "FLUID_TEMP", 3 to "VACUUM", 4 to "BOOST", 5 to "AIT",
                6 to "RPM", 7 to "SPEED", 8 to "TPS", 9 to "LOAD", 10 to "FLUID_PRESS", 11 to "TIMING",
                12 to "MAP", 13 to "MAF", 14 to "STFT", 15 to "LTFT", 16 to "NARROWBAND", 17 to "FUEL_LEVEL",
                18 to "VOLTAGE", 19 to "KNOCK", 20 to "DUTY", 25 to "WB_HEALTH", 26 to "WB_REACT",
            )

            private fun s(key: String, name: String, vararg conv: Conversion) = sensor("PLX", key, "PLX $name", conv.toList())

            /** PLX's own scaling of its raw counts (PlxSensorConversions). */
            val sensors: List<LoggerParam.External> by lazy {
                val wb = listOf(
                    c("AFR Gasoline", "(x/2.55+100)/10", "0.00", 9.0, 20.0),
                    c("Lambda", "(x/3.75+68)/100", "0.00", 0.6, 1.4),
                    c("AFR Ethanol", "(x/4.167+61.7)/10", "0.00", 5.0, 12.0),
                    c("AFR Diesel", "(x/2.58+100)/10", "0.00", 9.0, 20.0),
                    c("AFR Methanol", "(x/5.856+43.5)/10", "0.00", 4.0, 9.0),
                    c("AFR LPG", "(x/2.417+105.6)/10", "0.00", 9.0, 20.0),
                    c("AFR CNG", "(x/2.18+117)/10", "0.00", 9.0, 20.0),
                    c("AFR Hydrogen", "(x/3.75+68)*0.34", "0.00", 20.0, 46.0),
                )
                listOf(
                    s("VOLTAGE", "Battery Voltage", c("vdc", "x/51.15", "0.00", 0.0, 16.0)),
                    s("DUTY", "Duty Cycle", c("+%", "x/10.23", "0.0", 0.0, 100.0), c("-%", "100-(x/10.23)", "0.0", -100.0, 0.0)),
                    s("LOAD", "Engine Load", c("%", "x", "0.0", 0.0, 100.0)),
                    s("RPM", "Engine Speed", c("rpm", "x*19.55", "0", 0.0, 10000.0)),
                    s("TIMING", "Engine Timing", c("deg", "x-64", "0.00", -10.0, 50.0)),
                    s("FUEL_LEVEL", "Fuel Level", c("%", "x", "0.0", 0.0, 100.0)),
                    s("LTFT", "Fuel Trim - Long Term", c("%", "x-100", "0.00", -30.0, 30.0)),
                    s("STFT", "Fuel Trim - Short Term", c("%", "x-100", "0.00", -30.0, 30.0)),
                    s(
                        "FLUID_PRESS", "Fuel/Oil Pressure", c("psi", "x/5.115", "0.00", 0.0, 150.0), c("bar", "x/74.22", "0.00", 0.0, 10.0),
                        c("kPa", "x*1.34794864", "0.00", 0.0, 1035.0), c("kg/cm^2", "x/72.73", "0.00", 0.0, 10.0),
                    ),
                    s("KNOCK", "Knock", c("vdc", "x/204.6", "0.00", 0.0, 5.0)),
                    s(
                        "MAP", "Manifold Absolute Pressure", c("psi", "x*0.145038", "0.00", 0.0, 45.0), c("bar", "x*0.01", "0.00", 0.0, 3.0),
                        c("kPa", "x", "0.0", 0.0, 300.0), c("kg/cm^2", "x*0.0101972", "0.00", 0.0, 3.0),
                    ),
                    s(
                        "BOOST", "Manifold Boost", c("psi", "x/22.73", "0.00", -10.0, 30.0), c("bar", "x*0.00303333", "0.00", -0.5, 2.5),
                        c("kPa", "x*0.30333292", "0.0", -50.0, 250.0), c("kg/cm^2", "x/329.47", "0.00", -0.5, 2.5),
                    ),
                    s("VACUUM", "Manifold Vacuum", c("in/Hg", "-(x/11.39-29.93)", "0.00", -20.0, 0.0), c("mm/Hg", "-(x*2.23+760.4)", "0.00", -500.0, 0.0)),
                    s("MAF", "Mass Air Flow", c("g/sec", "x", "0.00", 0.0, 400.0), c("lb/min", "x/7.54", "0.00", 0.0, 50.0)),
                    s("NARROWBAND", "O2 - Narrowband", c("%", "x", "0.00", 0.0, 100.0), c("vdc", "x/78.43", "0.00", 0.0, 1.0)),
                    sensor("PLX", "WIDEBAND", "PLX O2 - Wideband", wb),
                    s("EGT", "Temperature - Exhaust Gas", c("C", "x", "0.0", 0.0, 1000.0), c("F", "x*9/5+32", "0.0", 32.0, 1832.0)),
                    s("AIT", "Temperature - Intake Air", c("C", "x", "0.0", -40.0, 60.0), c("F", "x*9/5+32", "0.0", -40.0, 140.0)),
                    s("FLUID_TEMP", "Temperature - Oil/H20", c("C", "x", "0.0", -40.0, 160.0), c("F", "x*9/5+32", "0.0", -40.0, 320.0)),
                    s("TPS", "Throttle Position", c("%", "x", "0.0", 0.0, 100.0)),
                    s("SPEED", "Vehicle Speed", c("mph", "x/6.39", "0.0", 0.0, 200.0), c("km/h", "x/3.97", "0.0", 0.0, 300.0)),
                    s("WB_HEALTH", "Wideband Health", c("%", "x", "0", 0.0, 100.0)),
                    s("WB_REACT", "Wideband Reaction Time", c("msec", "x", "0", 0.0, 1000.0)),
                )
            }
        }
    }

    /**
     * Tech Edge data format 2.0: a 28-byte frame starting 5A A5, a sequence number, then
     * big-endian pairs; byte 27 is the 1's complement of the sum of the others.
     */
    class TechEdgeDecoder : ExternalDecoder() {
        private val frame = ByteArray(28)
        private var have = 0
        private var prev = 0

        override fun push(b: Byte): ByteArray? {
            val v = b.toInt() and 0xFF
            if (have == 0) {
                if (prev == 0x5A && v == 0xA5) { frame[0] = 0x5A; frame[1] = b; have = 2 }
                prev = v
                return null
            }
            frame[have++] = b
            if (have == 28) {
                have = 0
                prev = 0
                var sum = 0
                for (i in 0 until 27) sum += frame[i]
                if ((sum.inv() and 0xFF) == (frame[27].toInt() and 0xFF)) {
                    FIELDS.forEach { (key, at) -> emit(key, ((frame[at].toInt() and 0xFF) * 256 + (frame[at + 1].toInt() and 0xFF)).toDouble()) }
                }
            }
            return null
        }

        companion object {
            private val FIELDS = listOf(
                "WIDEBAND" to 5, "USER1" to 9, "USER2" to 11, "USER3" to 13,
                "TC1" to 15, "TC2" to 17, "TC3" to 19, "THERM" to 21, "RPM" to 23,
            )

            val sensors: List<LoggerParam.External> by lazy {
                val wb = listOf(c("Lambda", "x/8192+0.5", "0.00", 0.6, 1.4)) +
                    FUELS.map { c(it.units, "(x/8192+0.5)*${it.stoich}", "0.00", it.min, it.max) }
                fun s(key: String, name: String, vararg conv: Conversion) = sensor("TE", key, "Tech Edge $name", conv.toList())
                listOf(
                    s("RPM", "Engine Speed (4-cyl)", c("RPM", "60/(x*0.00001)", "0", 0.0, 10000.0)),
                    s("THERM", "Thermistor or Vss", c("raw", "x", "0.00", 0.0, 1000.0)),
                    s("TC1", "Thermocouple 1", c("raw", "x*0.004887586", "0.00", 0.0, 1000.0)),
                    s("TC2", "Thermocouple 2", c("raw", "x*0.004887586", "0.00", 0.0, 1000.0)),
                    s("TC3", "Thermocouple 3", c("raw", "x*0.004887586", "0.00", 0.0, 1000.0)),
                    s("USER1", "User 1", c("VDC", "x*0.000610948", "0.00", 0.0, 5.0)),
                    s("USER2", "User 2", c("VDC", "x*0.000610948", "0.00", 0.0, 5.0)),
                    s("USER3", "User 3", c("VDC", "x*0.000610948", "0.00", 0.0, 5.0)),
                    sensor("TE", "WIDEBAND", "Tech Edge Wideband", wb),
                )
            }
        }
    }

    /** Zeitronix ZT-2: a 14-byte frame starting 00 01 02; two-byte values are low byte first. */
    class Zt2Decoder : ExternalDecoder() {
        private val frame = ByteArray(14)
        private var have = 0
        private var p1 = -1
        private var p2 = -1

        override fun push(b: Byte): ByteArray? {
            val v = b.toInt() and 0xFF
            if (have == 0) {
                if (p2 == 0 && p1 == 1 && v == 2) { frame[0] = 0; frame[1] = 1; frame[2] = 2; have = 3 }
                p2 = p1; p1 = v
                return null
            }
            frame[have++] = b
            if (have == 14) {
                have = 0; p1 = -1; p2 = -1
                fun u(i: Int) = frame[i].toInt() and 0xFF
                emit("WIDEBAND", u(3).toDouble())
                emit("EGT", (u(4) + u(5) * 256).toDouble())
                emit("RPM", (u(6) + u(7) * 256).toDouble())
                // MAP: bit 7 of the high byte is the sign.
                val map = u(8) + (u(9) and 0x7F) * 256
                emit("MAP", if (u(9) and 0x80 != 0) -map.toDouble() else map.toDouble())
                emit("TPS", u(10).toDouble())
                emit("USER1", u(11).toDouble())
            }
            return null
        }

        companion object {
            val sensors: List<LoggerParam.External> by lazy {
                // The device sends gasoline AFR × 10.
                val wb = FUELS.map { c(it.units, "x*0.1*${it.stoich}/14.7", "0.00", it.min, it.max) }
                    .let { listOf(it[0], c("Lambda", "x*0.00680272108843537", "0.00", 0.6, 1.4)) + it.drop(1) }
                fun s(key: String, name: String, conv: List<Conversion>) = sensor("ZT2", key, "Zeitronix ZT-2 $name", conv)
                listOf(
                    s("EGT", "EGT", tempC(-40.0, 1000.0)),
                    s("RPM", "Engine Speed", listOf(c("rpm", "round(((1000000/x)*4.59)/2)", "0", 0.0, 10000.0))),
                    s(
                        "MAP", "MAP",
                        listOf(
                            c("psi", "x*0.1", "0.00", -10.0, 30.0), c("bar", "x*0.0068947573", "0.00", -0.5, 4.0),
                            c("kPa", "x*0.6894757282", "0.0", -50.0, 300.0), c("kg/cm^2", "x*0.0070306958", "0.00", -0.5, 4.0),
                        ),
                    ),
                    s("TPS", "Throttle Position", listOf(c("%", "x", "0.0", 0.0, 100.0))),
                    s("USER1", "User Input", listOf(c("VDC", "x", "0.0", 0.0, 5.0))),
                    s("WIDEBAND", "Wideband O2", wb),
                )
            }
        }
    }

    /**
     * 14Point7 NAW_7S: asked with 0x07, it answers 9 bytes. Bytes 4-7 are the pump current as
     * a big-endian float and byte 8 the sensor temperature (11 to 19 is in range).
     */
    class NawDecoder : ExternalDecoder() {
        private val reply = ByteArray(9)
        private var have = 0

        override fun opening() = listOf(Command(PROMPT))
        override fun idle(): ByteArray { have = 0; return PROMPT }

        override fun push(b: Byte): ByteArray? {
            reply[have++] = b
            if (have < 9) return null
            have = 0
            emit("LAMBDA", lambda(reply))
            return PROMPT
        }

        companion object {
            private val PROMPT = byteArrayOf(0x07)

            fun lambda(bytes: ByteArray): Double {
                val ip = ByteBuffer.wrap(bytes, 4, 4).float.toDouble()
                var lambda = if (ip > 128) { // lean
                    val o2 = ((-0.00000359 * ip * ip) + (0.003894 * ip) - 0.4398).coerceAtMost(0.210)
                    (((o2 / 3) + 1) / (1 - (4.76 * o2))).coerceAtMost(1.43)
                } else { // rich
                    (0.00003453 * ip * ip) - (0.00159 * ip) + 0.6368
                }
                val temp = bytes[8].toInt() and 0xFF
                if (temp < 11) lambda = 99.99 // sensor too hot
                else if (temp > 19) lambda = -99.99 // sensor too cold
                return lambda
            }
        }
    }

    /**
     * ECOTRONS ALM: packets 80 8F EA, a length, the data and a checksum (the low byte of the
     * sum of the rest). It must be told to connect (reply E5 01) and to start (reply E5 0D,
     * which carries the readings as big-endian pairs).
     */
    class EcotronsDecoder : ExternalDecoder() {
        private val buf = ArrayList<Byte>(64)
        private var length = -1
        private var started = false

        override fun opening() = listOf(Command(CONNECT))
        override fun idle(): ByteArray = if (started) START else CONNECT
        override fun closing(): ByteArray = STOP

        override fun push(b: Byte): ByteArray? {
            val v = b.toInt() and 0xFF
            if (length == -2) { buf.add(b); length = v; return null }
            if (length < 0) {
                buf.add(b)
                val n = buf.size
                if (n >= 3 && (buf[n - 3].toInt() and 0xFF) == 0x80 && (buf[n - 2].toInt() and 0xFF) == 0x8F && v == 0xEA) {
                    buf.clear(); buf.add(0x80.toByte()); buf.add(0x8F.toByte()); buf.add(0xEA.toByte())
                    length = -2 // the length byte comes next
                } else if (n > 2) buf.removeAt(0)
                return null
            }
            buf.add(b)
            if (buf.size < length + 5) return null
            val packet = buf.toByteArray()
            buf.clear(); length = -1
            var sum = 0
            for (i in 0 until packet.size - 1) sum += packet[i]
            if ((sum and 0xFF) != (packet.last().toInt() and 0xFF)) { note("ECOTRONS checksum failed"); return null }
            if ((packet[4].toInt() and 0xFF) != 0xE5) return null
            return when (packet[5].toInt() and 0xFF) {
                0x01 -> { started = true; START }
                0x0D -> { parse(packet); null }
                else -> null
            }
        }

        private fun parse(p: ByteArray) {
            fun u(at: Int) = if (at + 1 < p.size) ((p[at].toInt() and 0xFF) shl 8) or (p[at + 1].toInt() and 0xFF) else 0
            fun s(at: Int) = if (at + 1 < p.size) ((p[at].toInt() shl 8) or (p[at + 1].toInt() and 0xFF)) else 0
            emit("AFR1", u(6) * 0.001)
            emit("AFR2", u(8) * 0.001)
            emit("RPM", u(10) * 40.0)
            emit("VDC1", u(12) * 5.0 / 1024)
            emit("VDC2", u(14) * 5.0 / 1024)
            emit("TEMP1", u(16) * 0.023438 - 273)
            emit("TEMP2", u(18) * 0.023438 - 273)
            emit("O21", s(20) * 0.001)
            emit("O22", s(22) * 0.001)
        }

        companion object {
            private fun cmd(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
            val CONNECT = cmd(0x80, 0x8F, 0xEA, 0x03, 0x9C, 0x01, 0x00, 0x99)
            val START = cmd(0x80, 0x8F, 0xEA, 0x03, 0x9C, 0x0D, 0x00, 0xA5)
            val STOP = cmd(0x80, 0x8F, 0xEA, 0x03, 0x9C, 0x09, 0x00, 0xA5)
        }
    }

    /**
     * TXS Tuner and UTEC: sent Ctrl-X (main screen), the device letter, then the logger
     * number; each line that comes back holds the values, split on spaces, and the logger
     * number is sent again for the next.
     */
    class TxsDecoder(private val device: String, private val index: Map<String, Int>) : ExternalDecoder() {
        private val line = StringBuilder()
        private val logger = "1".toByteArray()

        override fun opening() = listOf(Command(byteArrayOf(24), pauseMs = 250), Command(device.toByteArray(), pauseMs = 250), Command(logger))
        override fun idle(): ByteArray = logger

        override fun push(b: Byte): ByteArray? {
            val ch = (b.toInt() and 0xFF).toChar()
            if (ch != '\n' && ch != '\r') {
                if (line.length < 512) line.append(ch)
                return null
            }
            if (line.isBlank()) return null
            val fields = line.trim().split(Regex("\\s+"))
            line.clear()
            index.forEach { (k, i) -> emit(k, fields.getOrNull(i)?.toDoubleOrNull() ?: 0.0) }
            return logger
        }
    }
}
