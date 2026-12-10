package dev.zzubiromer.transport

import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.core.u
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A fake Subaru ECU speaking SSM over "K-line", so the whole app can be tried without a
 * car or cable. It answers:
 * - ECU init (every parameter supported),
 * - read-address requests, once or continuously (fast poll), from a simple engine model,
 * - write-address requests, including the ECU reset that clears trouble codes,
 * plus a few stored trouble codes, learned values and a small knock-learning table that
 * match the bundled sample definitions.
 */
class SimulatedEcuLink(private val simulateBaudDelay: Boolean = true) : EcuLink {
    override val description = "Simulated ECU"
    private val start = System.currentTimeMillis()
    private var open = false
    private var continuous: ByteArray? = null

    /** Learned values and ROM tables (address -> byte). */
    private val memoryMap = HashMap<Int, Byte>()
    private var dtcsCleared = false

    init { loadLearning(reset = false) }

    override fun open() { open = true }

    override fun close() { open = false; continuous = null }

    override fun exchange(request: ByteArray, timeoutMs: Long): ByteArray {
        if (!open) throw LinkException("Simulator not open")
        continuous = null
        val response = respond(request)
        delay(request.size + response.size, thinkMs = 10)
        return response
    }

    override val supportsContinuous: Boolean get() = true

    override fun startContinuous(request: ByteArray) {
        if (!open) throw LinkException("Simulator not open")
        respond(request) // validate
        continuous = request
        delay(request.size, thinkMs = 0)
    }

    override fun nextFrame(timeoutMs: Long): ByteArray {
        val req = continuous ?: throw LinkException("Simulator: fast poll not started")
        val response = respond(req)
        // Only the response travels on the line now, so each sample is quicker.
        delay(response.size, thinkMs = 3)
        return response
    }

    override fun stopContinuous() { continuous = null }

    private fun delay(bytesOnLine: Int, thinkMs: Long) {
        // 4800 baud, 10 bits per byte = ~2 ms per byte, plus ECU think time.
        if (simulateBaudDelay) Thread.sleep(min(400L, bytesOnLine * 2L + thinkMs))
    }

    private fun respond(request: ByteArray): ByteArray {
        if (request.size < 6 || request[0] != 0x80.toByte()) throw LinkException("Simulator: bad request")
        val ecu = request[1]
        val tester = request[2]
        return when (request[4]) {
            0xBF.toByte() -> frame(tester, ecu, 0xFF.toByte(), INIT_DATA)
            0xA8.toByte() -> {
                val count = (request.size - 7) / 3
                val values = ByteArray(count) { i -> memory(addressAt(request, 6 + i * 3)) }
                frame(tester, ecu, 0xE8.toByte(), values)
            }
            0xB8.toByte() -> {
                val addr = addressAt(request, 5)
                val value = request[8]
                if (addr == 0x000060 && value == 0x40.toByte()) resetEcu()
                frame(tester, ecu, 0xF8.toByte(), byteArrayOf(value))
            }
            else -> throw LinkException("Simulator: unsupported command")
        }
    }

    private fun addressAt(b: ByteArray, o: Int) = (b[o].u() shl 16) or (b[o + 1].u() shl 8) or b[o + 2].u()

    private fun frame(tester: Byte, ecu: Byte, code: Byte, data: ByteArray): ByteArray {
        val f = ByteArray(data.size + 6)
        f[0] = 0x80.toByte(); f[1] = tester; f[2] = ecu; f[3] = (data.size + 1).toByte(); f[4] = code
        data.copyInto(f, 5)
        f[f.size - 1] = SsmKLine.checksum(f)
        return f
    }

    // --- ECU reset, trouble codes and learned values ------------------------------------

    private fun resetEcu() {
        dtcsCleared = true
        loadLearning(reset = true)
    }

    private fun putFloat(addr: Int, v: Float) {
        ByteBuffer.allocate(4).putFloat(v).array().forEachIndexed { i, b -> memoryMap[addr + i] = b }
    }

    private fun loadLearning(reset: Boolean) {
        putFloat(IAM_ADDR, if (reset) 0.5f else 1.0f)
        putFloat(FLKC_ADDR, if (reset) 0f else -1.41f)
        val af = if (reset) floatArrayOf(0f, 0f, 0f, 0f) else floatArrayOf(2.34f, -1.17f, 0.78f, 3.91f)
        af.forEachIndexed { i, v -> putFloat(AF_LEARNING_ADDR + i * 4, v) }
        // Knock-learning table: 9 RPM rows x 8 load columns, 4-byte value + 4-byte checksum each.
        for (cell in 0 until FLKC_ROWS * FLKC_COLS) {
            val row = cell / FLKC_COLS
            val col = cell % FLKC_COLS
            val v = if (!reset && row in 4..6 && col in 3..5) -1.41f * ((row + col) % 3) else 0f
            putFloat(FLKC_TABLE_ADDR + cell * 8, v)
        }
        // ROM table axes the learning view reads (addresses match sample_ecu_defs.xml).
        floatArrayOf(8f, 23f, 37f).forEachIndexed { i, v -> putFloat(ROM_AF_RANGES + i * 4, v) }
        floatArrayOf(0.4f, 0.6f, 0.8f, 1.0f, 1.2f, 1.4f, 1.6f).forEachIndexed { i, v -> putFloat(ROM_FLKC_LOAD + i * 4, v) }
        floatArrayOf(1600f, 2200f, 2800f, 3400f, 4000f, 4600f, 5200f, 5800f).forEachIndexed { i, v -> putFloat(ROM_FLKC_RPM + i * 4, v) }
    }

    private fun dtcByte(addr: Int): Int? {
        val stored = !dtcsCleared
        return when (addr) {
            in 0x00008E..0x000090 -> when (addr) { 0x00008F -> if (stored) 0x08 else 0; else -> 0 } // current faults
            in 0x0000A4..0x0000A6 -> when (addr) {
                0x0000A5 -> if (stored) 0x0C else 0 // stored: bits 3 and 2
                0x0000A6 -> if (stored) 0x01 else 0 // stored: bit 0
                else -> 0
            }
            else -> null
        }
    }

    // --- engine model --------------------------------------------------------------

    private fun t() = (System.currentTimeMillis() - start) / 1000.0

    private fun throttle(): Double { // 0..100 %
        val s = sin(t() * 2 * PI / 12.0)
        return max(0.0, s) * 85.0 + 2.0
    }

    private fun rpm(): Double = 800.0 + throttle() * 55.0 + 150 * sin(t() * 3.1)

    private fun memory(addr: Int): Byte {
        memoryMap[addr]?.let { return it }
        dtcByte(addr)?.let { return it.toByte() }
        val thr = throttle()
        val rpm = rpm()
        val maf = rpm / 6500.0 * (thr / 100.0) * 220.0 + 3.0 // g/s
        val v: Int = when (addr) {
            0x000007 -> (thr / 100.0 * 255).toInt() // engine load
            0x000008 -> (min(90.0, 40.0 + t() * 1.5) + 40).toInt() // coolant
            0x00000D -> ((14.7 + thr / 100.0 * 14.0) * 255 / 37).toInt() // MAP psi
            0x00000E -> ((rpm * 4).toInt() shr 8)
            0x00000F -> ((rpm * 4).toInt() and 0xFF)
            0x000010 -> min(255.0, 20 + t() % 60 * 1.5).toInt() // km/h
            0x000011 -> (128 + 2 * (30 - thr * 0.2)).toInt() // ignition timing
            0x000012 -> 25 + 40 // intake air temp
            0x000013 -> ((maf * 100).toInt() shr 8)
            0x000014 -> ((maf * 100).toInt() and 0xFF)
            0x000015 -> (thr / 100.0 * 255).toInt()
            0x00001C -> (14.1 * 100 / 8).toInt() // battery
            0x000064 -> if ((t() / 5).toInt() % 2 == 0) 0x20 else 0x00 // switch bits
            else -> ((addr * 37 + (t() * 20).toInt()) and 0xFF)
        }
        return v.coerceIn(0, 255).toByte()
    }

    companion object {
        /** A2 10 11, ECU id 2F 12 78 52 06, then capability bytes with everything set. */
        val INIT_DATA: ByteArray = byteArrayOf(
            0xA2.toByte(), 0x10, 0x11,
            0x2F, 0x12, 0x78, 0x52, 0x06,
        ) + ByteArray(48) { 0xFF.toByte() }

        // RAM addresses used by the sample definition's extended parameters (E31, E41, E44-E47).
        const val IAM_ADDR = 0xFF6000
        const val FLKC_TABLE_ADDR = IAM_ADDR + 0x14 // RomRaider: E31 address + 0x14
        const val FLKC_ADDR = 0xFF7000 // clear of the 9x8x8-byte table above
        const val AF_LEARNING_ADDR = 0xFF7100
        const val FLKC_ROWS = 9
        const val FLKC_COLS = 8

        // ROM addresses of the table axes in sample_ecu_defs.xml.
        const val ROM_AF_RANGES = 0x0D1000
        const val ROM_FLKC_LOAD = 0x0D1010
        const val ROM_FLKC_RPM = 0x0D1030
    }
}
