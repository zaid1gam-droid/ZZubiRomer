package dev.zzubiromer

import dev.zzubiromer.core.Hex
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.transport.BulkIo
import dev.zzubiromer.transport.OpenPort2
import dev.zzubiromer.transport.OpenPort2CanLink
import dev.zzubiromer.transport.OpenPort2KLineLink
import dev.zzubiromer.transport.OpenPortPacket
import dev.zzubiromer.transport.OpenPortStreamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class OpenPortStreamParserTest {
    @Test fun splitsTextAndDataAcrossReads() {
        val p = OpenPortStreamParser()
        val data = byteArrayOf('a'.code.toByte(), 'r'.code.toByte(), 0x33, 4, 0x00, 1, 2, 3)
        val all = "aro\r\n".toByteArray() + data + "arf3 7\r\n".toByteArray()
        val out = mutableListOf<OpenPortPacket>()
        // feed one byte at a time to exercise partial packets
        for (b in all) out += p.feed(byteArrayOf(b))
        assertEquals(3, out.size)
        assertEquals("aro", (out[0] as OpenPortPacket.Text).line)
        val d = out[1] as OpenPortPacket.Data
        assertEquals(0x33, d.channel)
        assertEquals(0x00, d.type)
        assertEquals("010203", Hex.toHex(d.body))
        assertEquals("arf3 7", (out[2] as OpenPortPacket.Text).line)
    }
}

/**
 * Pretends to be an OpenPort 2.0 with an ECU behind it: answers AT commands and
 * turns att writes into K-line / CAN replies in the cable's packet format.
 */
private class FakeOpenPort(private val ecu: (channel: Int, msg: ByteArray) -> ByteArray) : BulkIo {
    var canChunk = 70
    var idInEnd = false
    val commands: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val incoming = LinkedBlockingQueue<ByteArray>()

    override fun write(data: ByteArray, timeoutMs: Int): Int {
        val headerEnd = indexOfCrLf(data, if (data.size > 4 && data[0] == '\r'.code.toByte()) 4 else 0)
        val header = String(data, 0, headerEnd, Charsets.ISO_8859_1).trim()
        commands += header
        val payload = data.copyOfRange(headerEnd + 2, data.size)
        when {
            header.startsWith("ati") -> text("ari main code version : 1.17.4877")
            header.startsWith("atf") -> text("arf${header[3]} 1")
            header.startsWith("att") -> {
                val ch = header.substring(3, 4).toInt()
                val reply = ecu(ch, payload)
                if (ch == 3) {
                    // loopback echo then the ECU reply split over two packets, then end indication
                    incoming += pkt(0x33, 0x20, payload)
                    val half = reply.size / 2
                    incoming += pkt(0x33, 0x00, reply.copyOfRange(0, half))
                    incoming += pkt(0x33, 0x00, reply.copyOfRange(half, reply.size))
                    incoming += pkt(0x33, 0x40, ByteArray(4))
                } else {
                    val ts = ByteArray(4)
                    incoming += pkt(0x36, 0x10, ts + payload.copyOfRange(0, 4)) // tx done
                    incoming += pkt(0x36, 0x80, ts + reply.copyOfRange(0, 4)) // rx start
                    // A long reply comes in several packets, each with the CAN id again, as the real cable sends it.
                    for (part in reply.drop(4).chunked(canChunk)) incoming += pkt(0x36, 0x00, ts + reply.copyOfRange(0, 4) + part.toByteArray())
                    incoming += pkt(0x36, 0x40, if (idInEnd) ts + reply.copyOfRange(0, 4) else ts)
                }
            }
            else -> text("aro")
        }
        return data.size
    }

    private fun indexOfCrLf(d: ByteArray, from: Int): Int {
        for (i in from until d.size - 1) if (d[i] == '\r'.code.toByte() && d[i + 1] == '\n'.code.toByte()) return i
        return d.size - 2
    }

    private fun text(s: String) { incoming += "$s\r\n".toByteArray(Charsets.ISO_8859_1) }

    private fun pkt(ch: Int, type: Int, body: ByteArray) =
        byteArrayOf('a'.code.toByte(), 'r'.code.toByte(), ch.toByte(), (body.size + 1).toByte(), type.toByte()) + body

    override fun read(buffer: ByteArray, timeoutMs: Int): Int {
        val b = incoming.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: return -1
        b.copyInto(buffer)
        return b.size
    }

    override fun close() {}
}

class OpenPortLinkTest {
    private val kModule = ModuleDef("ecu", "", byteArrayOf(0x10), byteArrayOf(0xF0.toByte()))
    private val canModule = ModuleDef("ecu", "", Hex.parseBytes("0x000007E8"), Hex.parseBytes("0x000007E0"))

    /** A failed open must let go of the USB connection, or its reader takes the next try's answers. */
    @Test fun flashLinkClosesTheCableAfterAFailedOpen() {
        for (silentTo in listOf("ati", "ato6", "atf6")) {
            val good = FakeOpenPort { _, m -> m }
            var closed = 0
            val io = object : BulkIo by good {
                override fun write(data: ByteArray, timeoutMs: Int): Int =
                    if (String(data, Charsets.ISO_8859_1).contains(silentTo)) data.size else good.write(data, timeoutMs)
                override fun close() { closed++; good.close() }
            }
            val link = dev.zzubiromer.flash.OpenPortFlashLink(OpenPort2(io))
            assertTrue(silentTo, runCatching { link.open() }.isFailure)
            link.close()
            assertEquals(silentTo, 1, closed)
        }
    }

    /** Reading the ROM in the car gave 1080 bytes for 1024: the CAN id is repeated in every packet. */
    @Test fun longCanReplyLosesTheRepeatedIds() {
        val id = Hex.parseBytes("0x000007E8")
        // Page data that holds the id itself must survive.
        val page = ByteArray(1024) { (it * 7).toByte() }
        for (at in listOf(100, 333, 700)) id.copyInto(page, at)
        val reply = byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 4, 1, 0x43) + page
        for (chunk in listOf(7, 64, 70, 73, 74, 240)) for (end in listOf(false, true)) {
            val fake = FakeOpenPort { _, _ -> id + reply }.apply { canChunk = chunk; idInEnd = end }
            val link = dev.zzubiromer.flash.OpenPortFlashLink(OpenPort2(fake))
            link.open()
            val got = link.request(dev.zzubiromer.flash.Kernel.read(0, 1024), 2000)
            org.junit.Assert.assertArrayEquals("packets of $chunk", page, dev.zzubiromer.flash.Kernel.data(got, dev.zzubiromer.flash.Kernel.READ_AREA))
            link.close()
        }
    }

    @Test fun kLineExchange() {
        val fake = FakeOpenPort { _, _ ->
            val r = byteArrayOf(0x80.toByte(), 0xF0.toByte(), 0x10, 0x03, 0xE8.toByte(), 0x2E, 0xE0.toByte(), 0)
            r[r.size - 1] = SsmKLine.checksum(r); r
        }
        val link = OpenPort2KLineLink(OpenPort2(fake), kModule)
        link.open()
        assertTrue(fake.commands.contains("ato3 512 4800 0"))
        assertTrue(fake.commands.contains("ats3 7 1"))
        val ssm = SsmKLine(kModule)
        val frame = link.exchange(ssm.readAddressRequest(listOf(0x0E, 0x0F)), 1000)
        assertEquals("2EE0", Hex.toHex(ssm.responseData(frame, 0xE8.toByte())))
        // 80 10 F0 08 A8 00 + 2 x 3 address bytes + checksum = 13 bytes
        assertTrue(fake.commands.contains("att3 13 0"))
        link.close()
    }

    /** Both channels on one cable, from two threads: no reply may reach the wrong link. */
    @Test fun canAndKLineShareOneCable() {
        val kReply = byteArrayOf(0x80.toByte(), 0xF0.toByte(), 0x10, 0x03, 0xE8.toByte(), 0x11, 0x22, 0)
        kReply[kReply.size - 1] = SsmKLine.checksum(kReply)
        val fake = FakeOpenPort { ch, _ ->
            if (ch == 3) kReply else Hex.parseBytes("0x000007E8") + byteArrayOf(0xE8.toByte(), 0x33, 0x44)
        }
        val op = OpenPort2(fake)
        val can = OpenPort2CanLink(op, canModule)
        val k = OpenPort2KLineLink(op, kModule)
        can.open()
        k.open()
        assertEquals(1, fake.commands.count { it == "ata" })
        val kSsm = SsmKLine(kModule)
        val cSsm = SsmCan(canModule)
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        fun run(body: () -> Unit) = Thread { try { repeat(100) { body() } } catch (t: Throwable) { errors += t } }.apply { start() }
        val threads = listOf(
            run { assertEquals("1122", Hex.toHex(kSsm.responseData(k.exchange(kSsm.readAddressRequest(listOf(1, 2)), 1000), 0xE8.toByte()))) },
            run { assertEquals("3344", Hex.toHex(cSsm.responseData(can.exchange(cSsm.readAddressRequest(listOf(1, 2)), 1000), 0xE8.toByte()))) },
        )
        threads.forEach { it.join(20000) }
        assertTrue(errors.joinToString(), errors.isEmpty())
        // Closing K-line must leave CAN working; the cable shuts only after the last one.
        k.close()
        assertTrue(fake.commands.none { it == "atz" })
        can.exchange(cSsm.readAddressRequest(listOf(1, 2)), 1000)
        can.close()
        assertEquals(1, fake.commands.count { it == "atz" })
    }

    @Test fun handshakeIsRetriedAndADeadCableIsReportedAsSuch() {
        val good = FakeOpenPort { _, _ -> ByteArray(0) }
        var dropped = 0
        val lossy = object : BulkIo by good {
            override fun write(data: ByteArray, timeoutMs: Int): Int =
                if (dropped == 0 && String(data).contains("ati")) { dropped++; data.size } else good.write(data, timeoutMs)
        }
        OpenPort2(lossy).apply { openDevice(); close() }
        assertEquals(1, dropped)
        val dead = object : BulkIo {
            override fun write(data: ByteArray, timeoutMs: Int) = -1
            override fun read(buffer: ByteArray, timeoutMs: Int): Int { Thread.sleep(5); return -1 }
            override fun close() {}
        }
        try {
            OpenPort2(dead).openDevice()
            org.junit.Assert.fail("should throw")
        } catch (e: dev.zzubiromer.transport.CableException) {
            assertTrue(e.message!!.contains("unplug the cable"))
        }
    }

    /** Takes data but doesn't answer, as in the car, until the given recovery step (0 = never). */
    private class SilentPort(private val fake: FakeOpenPort, private val wakesAt: Int) : BulkIo by fake {
        val steps = mutableListOf<Int>()
        override fun write(data: ByteArray, timeoutMs: Int): Int =
            if (wakesAt in steps) fake.write(data, timeoutMs) else data.size
        override fun recover(step: Int): String { steps += step; return "step $step" }
    }

    @Test fun silentCableIsRevived() {
        val port = SilentPort(FakeOpenPort { _, _ -> ByteArray(0) }, 2)
        val op = OpenPort2(port)
        op.openDevice()
        assertEquals(listOf(1, 2), port.steps)
        assertTrue(op.openNote!!.contains("step 2"))
        op.close()

        val healthy = SilentPort(FakeOpenPort { _, _ -> ByteArray(0) }, 0)
        try {
            OpenPort2(healthy).openDevice()
            org.junit.Assert.fail("should throw")
        } catch (e: dev.zzubiromer.transport.CableException) {
            assertTrue(e.message!!.contains("step 1, step 2") && e.message!!.contains("plug it back in"))
        }
    }

    @Test fun workingCableIsLeftAlone() {
        val port = object : BulkIo by FakeOpenPort({ _, _ -> ByteArray(0) }) {
            override fun recover(step: Int): String = error("must not be called")
        }
        val op = OpenPort2(port)
        op.openDevice()
        assertEquals(null, op.openNote)
        op.close()
    }

    @Test fun canExchange() {
        val fake = FakeOpenPort { _, _ -> Hex.parseBytes("0x000007E8") + byteArrayOf(0xE8.toByte(), 0x2E, 0xE0.toByte()) }
        val link = OpenPort2CanLink(OpenPort2(fake), canModule)
        link.open()
        assertTrue(fake.commands.contains("ato6 0 500000 0"))
        assertTrue(fake.commands.any { it.startsWith("atf6 3 64 4") })
        val ssm = SsmCan(canModule)
        val frame = link.exchange(ssm.readAddressRequest(listOf(0x0E, 0x0F)), 1000)
        assertEquals("2EE0", Hex.toHex(ssm.responseData(frame, 0xE8.toByte())))
        link.close()
    }
}
