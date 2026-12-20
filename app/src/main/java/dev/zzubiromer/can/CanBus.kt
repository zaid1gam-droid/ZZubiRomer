package dev.zzubiromer.can

/** One ID on the bus as it stands: how often it comes, its latest bytes, and when each byte last changed. */
class CanRow(
    val id: Int,
    val extended: Boolean,
    val count: Long,
    val hz: Double,
    val data: ByteArray,
    val changedAt: LongArray,
    val lastMs: Long,
)

/** Every ID seen, for the Live list. Not thread-safe: the caller locks. */
class CanLive {
    private class Entry(val id: Int, val extended: Boolean) {
        var count = 0L
        var data = ByteArray(0)
        val changedAt = LongArray(8)
        var lastMs = 0L
        var countAtTick = 0L
        var hz = 0.0
    }

    private val ids = HashMap<Int, Entry>()
    var total = 0L
        private set

    fun feed(f: CanFrame) {
        val e = ids.getOrPut(f.id) { Entry(f.id, f.extended) }
        val old = e.data
        for (i in 0 until minOf(8, f.data.size)) {
            if (i >= old.size || old[i] != f.data[i]) e.changedAt[i] = f.timeMs
        }
        e.data = f.data
        e.count++
        e.lastMs = f.timeMs
        total++
    }

    /** The latest bytes of [id], or null if it hasn't been seen. */
    fun data(id: Int): ByteArray? = ids[id]?.data

    fun lastMs(id: Int): Long? = ids[id]?.lastMs

    /** Works out each ID's rate over the [dtMs] since the last call (0: leaves the rates), and returns the rows by ID. */
    fun tick(dtMs: Long): List<CanRow> = ids.values.sortedBy { it.id }.map { e ->
        if (dtMs > 0) {
            val rate = (e.count - e.countAtTick) * 1000.0 / dtMs
            e.hz = if (e.hz == 0.0) rate else e.hz * 0.6 + rate * 0.4
            e.countAtTick = e.count
        }
        CanRow(e.id, e.extended, e.count, e.hz, e.data.copyOf(), e.changedAt.copyOf(), e.lastMs)
    }

    fun clear() { ids.clear(); total = 0 }
}

/**
 * Finds the bits that follow a button in the car. First, a while with nothing touched: bits that change
 * then are noise (counters, rpm, clocks) and are left out. Then the button is pressed several times and the
 * app is told each time with a label (e.g. "On" / "Off"): a bit that changes near every mark, the same way
 * for the same label, is what's wanted.
 */
class CanFinder {
    enum class Phase { IDLE, QUIET, ACT }

    class Mark(val timeMs: Long, val label: String)

    /** A bit that changed near marks: [hits] of [marks] marks, [outside] changes away from any. */
    class Candidate(
        val id: Int,
        val byte: Int,
        val bit: Int,
        val hits: Int,
        val marks: Int,
        val outside: Int,
        val consistent: Boolean,
        /** The bit's value after each label's marks, e.g. "Lock" -> 1. */
        val after: Map<String, Int>,
        /** The whole frame the car was sending after each label's last mark. */
        val frames: Map<String, ByteArray> = emptyMap(),
    ) {
        val position get() = byte * 8 + bit
    }

    var phase = Phase.IDLE
        private set
    var quietSince = 0L
        private set

    private val noisy = HashMap<Int, ByteArray>()
    private val last = HashMap<Int, ByteArray>()
    private val startData = HashMap<Int, ByteArray>()
    private val sizes = HashMap<Int, Int>()
    private val history = HashMap<Int, MutableList<Pair<Long, ByteArray>>>()
    private val _marks = mutableListOf<Mark>()
    val marks: List<Mark> get() = _marks

    /** Bits left out as noise. */
    val noisyBits: Int get() = noisy.values.sumOf { b -> b.sumOf { Integer.bitCount(it.toInt() and 0xFF) } }

    fun startQuiet(nowMs: Long) {
        noisy.clear(); last.clear(); history.clear(); _marks.clear(); startData.clear()
        phase = Phase.QUIET
        quietSince = nowMs
    }

    fun startAct() {
        phase = Phase.ACT
        history.clear(); _marks.clear()
        startData.clear()
        last.forEach { (id, d) -> startData[id] = d.copyOf() }
    }

    fun reset() {
        phase = Phase.IDLE
        noisy.clear(); last.clear(); history.clear(); _marks.clear(); startData.clear()
    }

    fun mark(timeMs: Long, label: String) {
        if (phase == Phase.ACT) _marks += Mark(timeMs, label)
    }

    fun feed(f: CanFrame) {
        if (phase == Phase.IDLE) return
        val old = last[f.id]
        val d = f.data.copyOf(8)
        sizes[f.id] = f.data.size
        when (phase) {
            Phase.QUIET -> if (old != null) {
                val n = noisy.getOrPut(f.id) { ByteArray(8) }
                for (i in 0 until 8) n[i] = (n[i].toInt() or (old[i].toInt() xor d[i].toInt())).toByte()
            }
            Phase.ACT -> {
                if (old == null) startData.getOrPut(f.id) { d.copyOf() }
                else if (!old.contentEquals(d)) history.getOrPut(f.id) { mutableListOf() } += f.timeMs to d
            }
            Phase.IDLE -> Unit
        }
        last[f.id] = d
    }

    private fun dataAt(id: Int, timeMs: Long): ByteArray? {
        var d = startData[id]
        for ((t, data) in history[id].orEmpty()) { if (t <= timeMs) d = data else break }
        return d
    }

    private fun bitAt(id: Int, pos: Int, timeMs: Long): Int =
        dataAt(id, timeMs)?.let { (it[pos / 8].toInt() shr (pos % 8)) and 1 } ?: 0

    /**
     * The bits that changed within [beforeMs] before to [afterMs] after a mark, best first: most marks, the same
     * way each time, fewest changes away from the marks. Noisy bits are left out.
     */
    fun results(beforeMs: Long = 1500, afterMs: Long = 2500, max: Int = 30): List<Candidate> {
        if (_marks.isEmpty()) return emptyList()
        val out = mutableListOf<Candidate>()
        for ((id, changes) in history) {
            val noise = noisy[id] ?: ByteArray(8)
            val frames = _marks.associate { it.label to it.timeMs + afterMs }
                .mapNotNull { (label, t) -> dataAt(id, t)?.let { label to it.copyOf(sizes[id] ?: 8) } }.toMap()
            for (pos in 0 until 64) {
                val byte = pos / 8
                val bit = pos % 8
                if ((noise[byte].toInt() shr bit) and 1 == 1) continue
                val times = ArrayList<Long>()
                var prev = startData[id]
                for ((t, d) in changes) {
                    val p = prev
                    if (p != null && ((p[byte].toInt() xor d[byte].toInt()) shr bit) and 1 == 1) times += t
                    prev = d
                }
                if (times.isEmpty()) continue
                val hits = _marks.count { m -> times.any { it >= m.timeMs - beforeMs && it <= m.timeMs + afterMs } }
                if (hits == 0) continue
                val outside = times.count { t -> _marks.none { m -> t >= m.timeMs - beforeMs && t <= m.timeMs + afterMs } }
                val afterByLabel = _marks.groupBy { it.label }.mapValues { (_, ms) -> ms.map { bitAt(id, pos, it.timeMs + afterMs) } }
                val sameEach = afterByLabel.values.all { it.distinct().size == 1 }
                val differ = afterByLabel.size < 2 || afterByLabel.values.map { it.first() }.distinct().size > 1
                out += Candidate(id, byte, bit, hits, _marks.size, outside, sameEach && differ, afterByLabel.mapValues { it.value.last() }, frames)
            }
        }
        return out.sortedWith(compareByDescending<Candidate> { it.hits }.thenByDescending { it.consistent }.thenBy { it.outside }.thenBy { it.id }.thenBy { it.position })
            .take(max)
    }
}

/** The limits on sending, so a test can't flood the bus or reach the engine's diagnostics. */
object CanSend {
    /** Sending stops by itself after this long, even if the button is still held. */
    const val MAX_HOLD_MS = 10_000L
    const val MIN_INTERVAL_MS = 50L
    const val MAX_INTERVAL_MS = 2000L

    /** OBD and the ECU's diagnostic IDs, which flashing and logging use. */
    fun blocked(id: Int) = id in 0x7DF..0x7EF || id in 0x18DA0000..0x18DBFFFF

    /** Why sending isn't allowed, or null if it is. [rpm] is the engine speed the bus reports, if any. */
    fun problem(id: Int?, data: ByteArray?, intervalMs: Long, parked: Boolean, rpm: Double?): String? = when {
        !parked -> "Tick \"Engine off, car parked\" first."
        rpm != null && rpm > 0 -> "The engine is running (${rpm.toInt()} rpm on 0x140). Switch it off, ignition on."
        id == null -> "Enter the ID in hex, e.g. 375."
        blocked(id) -> "${CanHex.id(id)} is an OBD or ECU diagnostic ID, which this page doesn't send to."
        data == null -> "Enter up to 8 bytes in hex, e.g. 00 01 00 00 00 00 00 00."
        intervalMs !in MIN_INTERVAL_MS..MAX_INTERVAL_MS -> "Leave $MIN_INTERVAL_MS to $MAX_INTERVAL_MS ms between frames."
        else -> null
    }

    /**
     * Whether [data] says nothing different from [current], the car's own latest frame of the same ID: every
     * named value or single bit in [codes] (all for that ID) is the same, or, with none of those, every byte is.
     */
    fun sameAsCar(data: ByteArray, current: ByteArray, codes: List<CanCode>): Boolean {
        val named = codes.filter { it.values.isNotEmpty() || it.single }
        return data.contentEquals(current) || (named.isNotEmpty() && named.all { it.raw(data) == it.raw(current) })
    }

    /** [data] made as long as the car's own frame, the missing bytes taken from it. A module may ignore a shorter one. */
    fun fill(data: ByteArray, car: ByteArray): ByteArray = if (data.size >= car.size) data else data + car.copyOfRange(data.size, car.size)

    /**
     * The bytes of other IDs that changed after [sentMs] ([after]) but hadn't changed in the [quietMs] before it
     * ([before], taken as sending started): what the frames may have done.
     */
    fun changedAfter(before: List<CanRow>, after: List<CanRow>, sentMs: Long, quietMs: Long, sentId: Int): List<String> {
        val was = before.associateBy { it.id }
        return after.filter { it.id != sentId }.mapNotNull { r ->
            val b = was[r.id]
            val bytes = r.changedAt.indices.filter { i ->
                r.changedAt[i] >= sentMs && (b == null || b.changedAt[i] < sentMs - quietMs)
            }
            if (bytes.isEmpty()) null else "${CanHex.id(r.id)} byte ${bytes.joinToString(",")}"
        }
    }
}
