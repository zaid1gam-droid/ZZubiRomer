package dev.zzubiromer.transport

/** Something received from the OpenPort 2.0 on its bulk IN endpoint. */
sealed class OpenPortPacket {
    /** ASCII reply line without CR/LF, e.g. "aro", "arf6 1", "are 7", "ari ...". */
    data class Text(val line: String) : OpenPortPacket()

    /**
     * Binary data packet: 'a' 'r' <channel> <len> <type> <len-1 bytes>.
     * [channel] is 0x33 (ISO9141), 0x34 (ISO14230), 0x35 (CAN), 0x36 (ISO15765).
     * [body] is everything after the type byte (for CAN types this starts with a 4-byte timestamp).
     */
    class Data(val channel: Int, val type: Int, val body: ByteArray) : OpenPortPacket()
}

/**
 * Splits the OpenPort 2.0 IN byte stream into packets. Packets may span USB reads,
 * and one read may contain several packets. Based on the framing used by the open
 * source Linux J2534 library for the OpenPort 2.0 (NikolaKozina / dschultzca).
 */
class OpenPortStreamParser {
    private var buf = ByteArray(8192)
    private var len = 0

    fun feed(data: ByteArray, count: Int = data.size): List<OpenPortPacket> {
        ensure(len + count)
        System.arraycopy(data, 0, buf, len, count)
        len += count
        return drain()
    }

    private fun ensure(size: Int) {
        if (size > buf.size) buf = buf.copyOf(maxOf(size, buf.size * 2))
    }

    private fun drain(): List<OpenPortPacket> {
        val out = mutableListOf<OpenPortPacket>()
        var pos = 0
        while (true) {
            // resync on "ar"
            while (pos < len && !(buf[pos] == A && (pos + 1 >= len || buf[pos + 1] == R))) pos++
            if (len - pos < 3) break
            val c = buf[pos + 2].toInt() and 0xFF
            if (c in 0x33..0x36) {
                if (len - pos < 4) break
                val plen = buf[pos + 3].toInt() and 0xFF
                if (plen < 1) { pos += 4; continue }
                val total = 4 + plen
                if (len - pos < total) break
                val type = buf[pos + 4].toInt() and 0xFF
                val body = buf.copyOfRange(pos + 5, pos + total)
                out += OpenPortPacket.Data(c, type, body)
                pos += total
            } else {
                // text line terminated by \r\n
                var end = -1
                var j = pos + 2
                while (j + 1 < len) {
                    if (buf[j] == CR && buf[j + 1] == LF) { end = j; break }
                    j++
                }
                if (end < 0) {
                    if (len - pos > MAX_TEXT) pos += 2 // garbage, skip
                    break
                }
                out += OpenPortPacket.Text(String(buf, pos, end - pos, Charsets.ISO_8859_1))
                pos = end + 2
            }
        }
        // compact
        if (pos > 0) {
            System.arraycopy(buf, pos, buf, 0, len - pos)
            len -= pos
        }
        return out
    }

    companion object {
        private const val A = 'a'.code.toByte()
        private const val R = 'r'.code.toByte()
        private const val CR = '\r'.code.toByte()
        private const val LF = '\n'.code.toByte()
        private const val MAX_TEXT = 512

        const val ISO9141: Int = 0x33
        const val ISO15765: Int = 0x36

        // packet types (j2534.c rx_msg_type)
        const val NORM_MSG = 0x00
        const val TX_DONE = 0x10
        const val TX_LB_MSG = 0x20
        const val RX_MSG_END_IND = 0x40
        const val EXT_ADDR_MSG_END_IND = 0x44
        const val LB_MSG_END_IND = 0x60
        const val NORM_MSG_START_IND = 0x80
        const val TX_LB_START_IND = 0xA0
    }
}
