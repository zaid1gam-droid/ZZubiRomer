package dev.zzubiromer.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/*
 * Model of a RomRaider logger definition (logger.dtd): protocols -> transports -> modules,
 * parameters (direct + derived), switches and extended ECU parameters.
 */

data class LoggerDefinition(
    val version: String?,
    val protocols: List<ProtocolDef>,
) {
    fun protocol(id: String): ProtocolDef? = protocols.firstOrNull { it.id.equals(id, ignoreCase = true) }
}

data class ProtocolDef(
    val id: String,
    val baud: Int?,
    val transports: List<TransportDef>,
    val params: List<LoggerParam>,
    /** Diagnostic trouble codes (the definition's dtcodes section). */
    val dtcs: List<DtcDef> = emptyList(),
) {
    fun transport(id: String): TransportDef? = transports.firstOrNull { it.id.equals(id, ignoreCase = true) }
}

data class TransportDef(val id: String, val name: String, val desc: String, val modules: List<ModuleDef>)

class ModuleDef(
    val id: String,
    val desc: String,
    /** ECU address: 0x10 on K-line, 0x000007E8 (response CAN id) on CAN. */
    val address: ByteArray,
    /** Tester address: 0xF0 on K-line, 0x000007E0 (request CAN id) on CAN. */
    val tester: ByteArray,
    /** Module supports SSM continuous (fast poll) reads - RomRaider's "fastpoll" attribute. */
    val fastPoll: Boolean = false,
) {
    override fun toString() = "$id ($desc) ${Hex.toHex(address)}/${Hex.toHex(tester)}"
}

/**
 * A trouble code (RomRaider dtcode). Bit [bit] of the byte at [tmpAddr] is set while the
 * fault is present now; the same bit at [memAddr] is set when it's stored in memory.
 */
data class DtcDef(
    val id: String,
    val name: String,
    val desc: String,
    val tmpAddr: Int,
    val memAddr: Int,
    val bit: Int,
)

/** A memory location to read: one or more consecutive (or listed) addresses, optionally one bit. */
data class EcuAddress(val addresses: List<Int>, val bit: Int = -1)

class Conversion(
    val units: String,
    val exprText: String,
    val format: String,
    val storageType: String?,
    val littleEndian: Boolean,
    val gaugeMin: Double?,
    val gaugeMax: Double?,
    val replace: Map<String, String>,
) {
    /** Null if the expression could not be parsed; the parameter then shows an error. */
    val expr: Expr? = runCatching { Expr.parse(exprText) }.getOrNull()

    private val decimals: Int = format.substringAfter('.', "").length

    /** Decodes raw bytes the way RomRaider's EcuParameterConvertorImpl does, then applies [expr]. */
    fun convert(bytes: ByteArray, bit: Int): Double {
        if (bit in 0..31) {
            var u = 0L
            for (b in bytes) u = (u shl 8) or b.u().toLong()
            return if ((u and (1L shl bit)) != 0L) 1.0 else 0.0
        }
        return evaluate(rawValue(bytes))
    }

    fun evaluate(x: Double): Double {
        val e = expr ?: throw ExprException("Bad expression \"$exprText\"")
        val r = e.eval { name -> if (name == "x") x else throw ExprException("Unknown variable $name") }
        return if (r.isNaN() || r.isInfinite()) 0.0 else r
    }

    fun rawValue(bytes: ByteArray): Double {
        val bb = ByteBuffer.wrap(bytes).order(if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val type = (storageType ?: "uint8").lowercase(Locale.US)
        if (type == "float" && bytes.size == 4) return bb.float.toDouble()
        val unsigned = type.startsWith("uint")
        return when (bytes.size) {
            1 -> if (unsigned) bytes[0].u().toDouble() else bytes[0].toDouble()
            2 -> bb.short.let { if (unsigned) (it.toInt() and 0xFFFF).toDouble() else it.toDouble() }
            4 -> bb.int.let { if (unsigned) (it.toLong() and 0xFFFFFFFFL).toDouble() else it.toDouble() }
            else -> {
                var u = 0L
                val ordered = if (littleEndian) bytes.reversedArray() else bytes
                for (b in ordered) u = (u shl 8) or b.u().toLong()
                u.toDouble()
            }
        }
    }

    fun format(value: Double): String {
        val text = String.format(Locale.US, "%.${decimals}f", value)
            .let { if (it.startsWith("-") && it.none { ch -> ch in '1'..'9' }) it.drop(1) else it } // no "-0.00"
        return replace[text] ?: text
    }
}

sealed class LoggerParam {
    abstract val id: String
    abstract val name: String
    abstract val desc: String
    /** 1 = ECU, 2 = TCU, 3 = both (RomRaider "target" attribute). Null = unspecified. */
    abstract val target: Int?
    abstract val conversions: List<Conversion>

    val isForEcu: Boolean get() = target == null || (target!! and 1) != 0

    /** Standard SSM parameter with fixed address; supported if init byte [ecuByteIndex] has [ecuBit] set. */
    data class Standard(
        override val id: String,
        override val name: String,
        override val desc: String,
        override val target: Int?,
        val address: EcuAddress,
        val ecuByteIndex: Int?,
        val ecuBit: Int?,
        override val conversions: List<Conversion>,
    ) : LoggerParam()

    /** Calculated from other parameters (conversion expressions reference their ids). */
    data class Derived(
        override val id: String,
        override val name: String,
        override val desc: String,
        override val target: Int?,
        val depends: List<String>,
        override val conversions: List<Conversion>,
    ) : LoggerParam()

    /** Single on/off bit. */
    data class Switch(
        override val id: String,
        override val name: String,
        override val desc: String,
        override val target: Int?,
        val address: Int,
        val bit: Int,
        val ecuByteIndex: Int?,
    ) : LoggerParam() {
        override val conversions: List<Conversion> get() = emptyList()
    }

    /** Extended parameter: RAM address depends on the ECU id (from the init response). */
    data class Extended(
        override val id: String,
        override val name: String,
        override val desc: String,
        override val target: Int?,
        val addressByEcuId: Map<String, EcuAddress>,
        override val conversions: List<Conversion>,
    ) : LoggerParam()

    /**
     * A sensor read from an external device (a wideband controller or gauge on a USB-to-serial
     * adapter) by one of the plugins in [dev.zzubiromer.logger.external.ExternalPlugins], as in
     * RomRaider's External Sensors tab. Its conversions work on the device's own value, "x".
     */
    data class External(
        override val id: String,
        override val name: String,
        override val desc: String,
        /** The plugin that reads it. */
        val plugin: String,
        override val conversions: List<Conversion>,
    ) : LoggerParam() {
        override val target: Int? get() = null
    }

    val category: String
        get() = when (this) {
            is Standard, is Derived -> "Parameters"
            is Switch -> "Switches"
            is Extended -> "Extended"
            is External -> "External sensors"
        }
}
