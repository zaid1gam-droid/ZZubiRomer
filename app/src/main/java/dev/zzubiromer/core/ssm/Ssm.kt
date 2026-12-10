package dev.zzubiromer.core.ssm

import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.u

open class SsmException(message: String) : Exception(message)

/** The ECU answered with a negative response (CAN 0x7F): it refuses this request. */
class SsmRejectedException(message: String) : SsmException(message)

/** ECU init (identification) reply - port of RomRaider's SSMEcuInit. */
class EcuInit(val data: ByteArray) {
    /** 5-byte ECU id, e.g. "2F12785206"; used to pick extended-parameter addresses. */
    val ecuId: String = if (data.size >= 8) Hex.toHex(data.copyOfRange(3, 8)) else ""

    /** RomRaider isSupportedParameter: bit [bit] of init byte [byteIndex]. */
    fun supports(byteIndex: Int, bit: Int): Boolean =
        byteIndex < data.size && (data[byteIndex].u() and (1 shl bit)) != 0
}

/** Subaru Select Monitor request/response framing. */
sealed interface SsmProtocol {
    val module: ModuleDef
    val initResponseCode: Byte
    val maxAddressesPerRead: Int

    /** True when the ECU can stream read responses (SSM fast poll); K-line only, as in RomRaider. */
    val supportsContinuousRead: Boolean

    fun initRequest(): ByteArray

    /**
     * Read-address request. With [continuous] the ECU keeps sending the response until it
     * receives something else (RomRaider READ_ADDRESS_CONTINUOUS).
     */
    fun readAddressRequest(addresses: List<Int>, continuous: Boolean = false): ByteArray

    /** Write one byte to an ECU address (SSM B8). */
    fun writeAddressRequest(address: Int, value: Byte): ByteArray

    /**
     * ECU reset: writes 0x40 to address 0x000060. Clears trouble codes and resets the
     * ECU's learned values (RomRaider constructEcuResetRequest).
     */
    fun ecuResetRequest(): ByteArray = writeAddressRequest(RESET_ADDRESS, RESET_CODE)

    /** Validates a response frame and returns the data after the response code. */
    fun responseData(frame: ByteArray, expectedCode: Byte): ByteArray

    companion object {
        const val READ_ADDRESS_COMMAND: Byte = 0xA8.toByte()
        const val READ_ADDRESS_RESPONSE: Byte = 0xE8.toByte()
        const val WRITE_ADDRESS_COMMAND: Byte = 0xB8.toByte()
        const val WRITE_ADDRESS_RESPONSE: Byte = 0xF8.toByte()
        const val NRC: Byte = 0x7F
        const val RESET_ADDRESS = 0x000060
        const val RESET_CODE: Byte = 0x40
    }
}

/**
 * SSM over K-line (ISO9141, 4800 baud) - port of RomRaider io.protocol.ssm.iso9141.
 * Request:  80 <ecu> <tester> <len> <cmd> [pad] <data...> <checksum>
 * Response: 80 <tester> <ecu> <len> <code> <data...> <checksum>
 */
class SsmKLine(override val module: ModuleDef) : SsmProtocol {
    override val initResponseCode: Byte = 0xFF.toByte()

    // A 2014 STI ECU (AZ1N100M) didn't answer 84-address requests. RomRaider's own
    // trouble-code batches send 38-42 unique addresses per K-line request, so stay at 40.
    override val maxAddressesPerRead: Int = 40

    override val supportsContinuousRead: Boolean = true

    private val ecu = module.address.last()
    private val tester = module.tester.last()

    override fun initRequest(): ByteArray = build(0xBF.toByte(), pad = null, ByteArray(0))

    override fun readAddressRequest(addresses: List<Int>, continuous: Boolean): ByteArray {
        require(addresses.isNotEmpty() && addresses.size <= maxAddressesPerRead)
        val content = ByteArray(addresses.size * 3)
        addresses.forEachIndexed { i, a -> Hex.address3(a).copyInto(content, i * 3) }
        // Pad byte: 0x00 = respond once, 0x01 = respond continuously (RomRaider fast poll).
        return build(SsmProtocol.READ_ADDRESS_COMMAND, pad = if (continuous) 0x01 else 0x00, content)
    }

    // 80 10 F0 05 B8 <address> <value> <checksum>
    override fun writeAddressRequest(address: Int, value: Byte): ByteArray =
        build(SsmProtocol.WRITE_ADDRESS_COMMAND, pad = null, Hex.address3(address) + byteArrayOf(value))

    private fun build(cmd: Byte, pad: Byte?, content: ByteArray): ByteArray {
        val len = content.size + if (pad != null) 2 else 1
        val out = ArrayList<Byte>(len + 5)
        out += 0x80.toByte(); out += ecu; out += tester; out += len.toByte(); out += cmd
        if (pad != null) out += pad
        content.forEach { out += it }
        out += 0.toByte() // checksum placeholder
        val bytes = out.toByteArray()
        bytes[bytes.size - 1] = checksum(bytes)
        return bytes
    }

    override fun responseData(frame: ByteArray, expectedCode: Byte): ByteArray {
        if (frame.size <= 6) throw SsmException("Response too short: ${Hex.toHex(frame, " ")}")
        if (frame[0] != 0x80.toByte()) throw SsmException("Bad header")
        if (frame[1] != tester) throw SsmException("Bad tester id ${Hex.toHex(byteArrayOf(frame[1]))}")
        if (frame[2] != ecu) throw SsmException("Bad ECU id ${Hex.toHex(byteArrayOf(frame[2]))}")
        if (frame[3].u() != frame.size - 5) throw SsmException("Bad length byte")
        if (checksum(frame) != frame.last()) throw SsmException("Bad checksum")
        if (frame[4] != expectedCode) throw SsmException(
            "Unexpected response code ${Hex.toHex(byteArrayOf(frame[4]))}, expected ${Hex.toHex(byteArrayOf(expectedCode))}"
        )
        return frame.copyOfRange(5, frame.size - 1)
    }

    companion object {
        /** Low byte of the sum of all bytes except the last (RomRaider SSMChecksumCalculator). */
        fun checksum(bytes: ByteArray): Byte {
            var total = 0
            for (i in 0 until bytes.size - 1) total += bytes[i].u()
            return (total and 0xFF).toByte()
        }

        /** Full frame length if [buf] at [off] starts a frame header, else -1. */
        fun frameLength(buf: ByteArray, off: Int, avail: Int): Int =
            if (avail >= 4 && buf[off] == 0x80.toByte()) buf[off + 3].u() + 5 else -1
    }
}

/**
 * SSM over CAN (ISO15765, 500 kbps) - port of RomRaider io.protocol.ssm.iso15765.
 * Request:  00 00 07 E0 <cmd> [pad] <data...>
 * Response: 00 00 07 E8 <code> <data...>
 */
class SsmCan(override val module: ModuleDef) : SsmProtocol {
    override val initResponseCode: Byte = 0xEA.toByte()

    // ISO-TP allows much more; kept conservative so the ECU response stays small.
    override val maxAddressesPerRead: Int = 60

    // RomRaider turns fast poll off for CAN (J2534ConnectionISO15765.send).
    override val supportsContinuousRead: Boolean = false

    override fun initRequest(): ByteArray = module.tester + byteArrayOf(0xAA.toByte())

    // 000007E0 B8 <address> <value>
    override fun writeAddressRequest(address: Int, value: Byte): ByteArray =
        module.tester + byteArrayOf(SsmProtocol.WRITE_ADDRESS_COMMAND) + Hex.address3(address) + byteArrayOf(value)

    override fun readAddressRequest(addresses: List<Int>, continuous: Boolean): ByteArray {
        require(addresses.isNotEmpty() && addresses.size <= maxAddressesPerRead)
        val out = ByteArray(module.tester.size + 2 + addresses.size * 3)
        module.tester.copyInto(out)
        out[module.tester.size] = SsmProtocol.READ_ADDRESS_COMMAND
        out[module.tester.size + 1] = 0x00
        addresses.forEachIndexed { i, a -> Hex.address3(a).copyInto(out, module.tester.size + 2 + i * 3) }
        return out
    }

    override fun responseData(frame: ByteArray, expectedCode: Byte): ByteArray {
        if (frame.size <= 5) throw SsmException("Response too short: ${Hex.toHex(frame, " ")}")
        if (!frame.copyOfRange(0, 4).contentEquals(module.address)) {
            throw SsmException("Bad ECU CAN id ${Hex.toHex(frame.copyOfRange(0, 4))}")
        }
        if (frame[4] == SsmProtocol.NRC) {
            val reason = when (frame.getOrNull(6)?.u()) {
                0x13 -> "invalid format or length"
                0x22 -> "address not allowed"
                else -> "unsupported parameter"
            }
            val code = frame.getOrNull(6)?.let { Hex.toHex(byteArrayOf(it)) } ?: "??"
            throw SsmRejectedException("ECU rejected request: $reason (code $code)")
        }
        if (frame[4] != expectedCode) throw SsmException(
            "Unexpected response code ${Hex.toHex(byteArrayOf(frame[4]))}, expected ${Hex.toHex(byteArrayOf(expectedCode))}"
        )
        return frame.copyOfRange(5, frame.size)
    }
}
