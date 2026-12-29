package dev.zzubiromer

import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.transport.CableException
import dev.zzubiromer.transport.LinkException
import dev.zzubiromer.transport.SerialAdapter
import dev.zzubiromer.transport.SerialIo
import dev.zzubiromer.transport.SerialKLineLink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A K-line cable: everything sent comes back as an echo, then the ECU's reply, in small pieces. */
private class FakeKLine(private val echo: Boolean = true, private val ecu: (ByteArray) -> ByteArray?) : SerialIo {
    private val incoming = LinkedBlockingQueue<ByteArray>()
    val sent = mutableListOf<ByteArray>()
    @Volatile var unplugged = false
    @Volatile var streaming: Thread? = null
    var closed = 0

    private fun arrive(b: ByteArray) = b.toList().chunked(5).forEach { incoming += it.toByteArray() }

    override fun write(bytes: ByteArray) {
        if (unplugged) throw IOException("gone")
        sent += bytes
        streaming?.interrupt(); streaming?.join(); streaming = null
        if (echo) arrive(bytes)
        ecu(bytes)?.let(::arrive)
    }

    fun stream(frame: (Int) -> ByteArray) {
        streaming = Thread {
            var i = 0
            try { while (true) { arrive(frame(i++)); Thread.sleep(10) } } catch (_: InterruptedException) {}
        }.apply { isDaemon = true; start() }
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        if (unplugged) throw IOException("gone")
        val b = incoming.poll(minOf(timeoutMs, 50).toLong(), TimeUnit.MILLISECONDS) ?: return 0
        b.copyInto(buf)
        return b.size
    }

    override fun close() { closed++; streaming?.interrupt() }
}

class SerialKLineTest {
    private val module = ModuleDef("ecu", "", byteArrayOf(0x10), byteArrayOf(0xF0.toByte()))
    private val ssm = SsmKLine(module)
    private val read = ssm.readAddressRequest(listOf(0x0E, 0x0F))

    private fun reply(code: Int, vararg data: Int): ByteArray {
        val r = byteArrayOf(0x80.toByte(), 0xF0.toByte(), 0x10, (data.size + 1).toByte(), code.toByte()) +
            ByteArray(data.size) { data[it].toByte() } + 0
        r[r.size - 1] = SsmKLine.checksum(r)
        return r
    }

    private fun link(io: SerialIo) = SerialKLineLink(io, module, "FT232R")

    @Test fun readsPastTheEcho() {
        val io = FakeKLine { reply(0xE8, 0x2E, 0xE0) }
        val l = link(io)
        l.open()
        repeat(3) { assertEquals("2EE0", Hex.toHex(ssm.responseData(l.exchange(read, 500), 0xE8.toByte()))) }
        assertArrayEquals(read, io.sent.first())
        l.close(); l.close()
        assertEquals(1, io.closed)
    }

    @Test fun saysWhetherTheCableOrTheEcuIsSilent() {
        fun error(io: SerialIo): String {
            val l = link(io)
            l.open()
            try { l.exchange(read, 100); fail("should throw") } catch (e: CableException) { fail("not the cable") } catch (e: LinkException) { return e.message!! } finally { l.close() }
            return ""
        }
        assertTrue(error(FakeKLine { null }).contains("The cable works"))
        assertTrue(error(FakeKLine(echo = false) { null }).contains("not even an echo"))
    }

    @Test fun anUnpluggedCableIsReportedAsSuch() {
        val io = FakeKLine { null }
        val l = link(io)
        l.open()
        io.unplugged = true
        try { l.exchange(read, 2000); fail("should throw") } catch (e: CableException) { assertTrue(e.message!!.contains("plugged in")) }
        l.close()
    }

    @Test fun fastPollGivesTheNewestFrameAndStops() {
        lateinit var io: FakeKLine
        io = FakeKLine { req ->
            if (req.size > 5 && req[4] == 0xA8.toByte() && req[5] == 1.toByte()) { io.stream { reply(0xE8, 0, it and 0xFF) }; null }
            else if (req.size == 20) null else reply(0xE8, 0x11, 0x22)
        }
        val l = link(io)
        l.open()
        l.startContinuous(ssm.readAddressRequest(listOf(0x0E, 0x0F), continuous = true))
        l.nextFrame(1000)
        Thread.sleep(200)
        // About 20 frames came meanwhile: the old ones are skipped.
        val newest = ssm.responseData(l.nextFrame(1000), 0xE8.toByte())[1]
        assertTrue("$newest", newest >= 10)
        l.stopContinuous()
        assertEquals("1122", Hex.toHex(ssm.responseData(l.exchange(read, 500), 0xE8.toByte())))
        l.close()
    }

    /** The app was closed in fast poll: the ECU still streams when the cable is opened again. */
    @Test fun anEcuLeftStreamingIsStoppedOnOpening() {
        val io = FakeKLine { req -> if (req.size == 20) null else reply(0xFF, 1, 2, 3) }
        io.stream { reply(0xE8, 0x55) }
        val l = link(io)
        l.open()
        assertEquals("010203", Hex.toHex(ssm.responseData(l.exchange(ssm.initRequest(), 500), 0xFF.toByte())))
        l.close()
    }

    @Test fun picksTheKLineCable() {
        fun adapter(key: String, chip: String, id: String) = SerialAdapter(key, chip, chip, id) { _, _ -> error("not opened") }
        val wideband = adapter("/1", "Prolific", "067b:2303")
        val kkl = adapter("/2", "Ftdi", "0403:6001")
        val both = listOf(wideband, kkl)
        val pick = SerialKLineLink.Companion::pick
        assertEquals(kkl, pick(both, null, emptyList(), null))
        assertEquals(wideband, pick(listOf(wideband), null, emptyList(), null))
        assertEquals(wideband, pick(both, "067b:2303", emptyList(), null)) // the user's choice wins
        assertNull(pick(listOf(wideband), "0403:6001", emptyList(), null)) // chosen, but not plugged in
        assertNull(pick(listOf(wideband), null, emptyList(), "0403:6001")) // reopening: never another adapter
        assertNull(pick(listOf(wideband), null, listOf("/1"), null))
        // Two of the same chip: the one a plugin has been given isn't the cable.
        val twin = adapter("/3", "Ftdi", "0403:6001")
        assertEquals(twin, pick(listOf(kkl, twin), null, listOf("/2"), null))
        assertEquals(twin, pick(listOf(kkl, twin), null, listOf("/2"), "0403:6001"))
    }
}
