package dev.zzubiromer.can

import java.util.Locale

/**
 * CAN recordings as files: SavvyCAN's own CSV (its "GVRET Logs"), with times in µs. [read] also takes the
 * format this app wrote before 0.75.
 */
object CanRecording {
    const val HEADER = "Time Stamp,ID,Extended,Dir,Bus,LEN,D1,D2,D3,D4,D5,D6,D7,D8"

    /** One line, without the line end. [timeMs] counts from the start of the recording. */
    fun line(f: CanFrame, timeMs: Long, sent: Boolean): String = buildString {
        append(timeMs * 1000).append(',').append(String.format(Locale.US, "%08X", f.id)).append(',')
        append(f.extended).append(',').append(if (sent) "Tx" else "Rx").append(",0,").append(f.data.size).append(',')
        f.data.forEach { append(String.format(Locale.US, "%02X", it.toInt() and 0xFF)).append(',') }
    }

    /**
     * The frames received in a recording, times in ms from its first frame; those sent by the app are left out.
     * Stops [maxMs] in. Lines that can't be read are skipped.
     */
    fun read(lines: Sequence<String>, maxMs: Long = CanReplay.MAX_MS): List<CanFrame> {
        val out = ArrayList<CanFrame>()
        var savvy: Boolean? = null
        var first = 0L
        for (raw in lines) {
            val line = raw.trim().trimStart('\uFEFF')
            if (line.isEmpty()) continue
            if (savvy == null) {
                savvy = when {
                    line.startsWith("Time Stamp,ID,Extended", ignoreCase = true) -> true
                    line.startsWith("Time (ms),Dir,ID", ignoreCase = true) -> false
                    else -> return emptyList()
                }
                if (savvy && !line.startsWith("Time Stamp,ID,Extended,Dir,Bus,LEN", ignoreCase = true)) return emptyList()
                continue
            }
            val f = (if (savvy) savvyLine(line) else oldLine(line)) ?: continue
            if (out.isEmpty()) first = f.timeMs
            val t = f.timeMs - first
            if (t > maxMs) break
            out += CanFrame(f.id, f.data, maxOf(0, t), f.extended)
        }
        return out
    }

    private fun savvyLine(line: String): CanFrame? {
        val p = line.split(',')
        if (p.size < 6 || p[3].trim().equals("Tx", ignoreCase = true)) return null
        val t = p[0].trim().toLongOrNull() ?: return null
        val id = p[1].trim().toIntOrNull(16) ?: return null
        val n = p[5].trim().toIntOrNull()?.takeIf { it in 1..8 && p.size >= 6 + it } ?: return null
        val d = ByteArray(n) { (p[6 + it].trim().toIntOrNull(16) ?: return null).toByte() }
        return CanFrame(id, d, t / 1000, p[2].trim().equals("true", ignoreCase = true))
    }

    private fun oldLine(line: String): CanFrame? {
        val p = line.split(',')
        if (p.size < 5 || p[1] != "Rx") return null
        val d = CanHex.parseBytes(p[4])?.takeIf { it.isNotEmpty() } ?: return null
        return CanFrame(p[2].trim().toIntOrNull(16) ?: return null, d, p[0].toLongOrNull() ?: return null)
    }
}

/** What may be replayed, and when each frame goes. Stricter than [CanSend], as many messages go at once. */
object CanReplay {
    /** Only this much of a recording is used. */
    const val MAX_MS = 60_000L
    /** Never closer together than this. */
    const val MIN_GAP_MS = 2L
    /** With one ID left, its frames are sent this far apart, for at least [MIN_PLAY_MS]. */
    const val ONE_ID_GAP_MS = 50L
    const val MIN_PLAY_MS = 3000L

    /**
     * Whether [id] is never replayed. Subarus keep steering, brakes, engine and gearbox below 0x200 (with more at
     * 0x25C, 0x360-0x373 and 0x513); 0x500 up also has the diagnostics. Only what's left is played.
     */
    fun refused(id: Int) = !(id in 0x200..0x35F || id in 0x374..0x4FF) || id == 0x25C || CanSend.blocked(id)

    /** The IDs whose bytes change in [frames]. One that never does can't hold a button press. */
    fun changing(frames: List<CanFrame>): Set<Int> {
        val first = HashMap<Int, ByteArray>()
        val out = HashSet<Int>()
        for (f in frames) if (!first.getOrPut(f.id) { f.data }.contentEquals(f.data)) out += f.id
        return out
    }

    /**
     * When to send what, in ms from the start. Several IDs go as recorded. A single ID's different frames go one
     * after the other, each for long enough to see: the car only follows a frame while it's being sent.
     */
    fun schedule(frames: List<CanFrame>): List<Pair<Long, CanFrame>> {
        val play = frames.filter { !refused(it.id) && !it.extended }
        if (play.isEmpty()) return emptyList()
        if (play.any { it.id != play[0].id }) return play.map { it.timeMs - play[0].timeMs to it }
        val each = play.distinctBy { CanHex.bytes(it.data) }
        val times = maxOf(1, (MIN_PLAY_MS / ONE_ID_GAP_MS / each.size).toInt())
        return each.flatMap { f -> List(times) { f } }.mapIndexed { i, f -> i * ONE_ID_GAP_MS to f }
    }
}

/**
 * Finds which message made the car react: play everything, then halves. While there are several IDs they're
 * split; after that, the one ID's different frames. Each [answer] gives the next step.
 */
class ReplaySearch private constructor(val frames: List<CanFrame>, val part: Part, val result: Result?) {
    enum class Part { ALL, FIRST, SECOND }
    enum class Result {
        /** One frame is left, and the car reacted to it. */
        FOUND,
        /** The car didn't react to any of it. */
        NOTHING,
        /** It reacted to the whole, but to neither half. */
        TOGETHER,
    }

    constructor(frames: List<CanFrame>) : this(frames, Part.ALL, null)

    val ids: List<Int> get() = frames.map { it.id }.distinct().sorted()

    private fun halves(): Pair<List<CanFrame>, List<CanFrame>> {
        val all = ids
        val first: Set<Any> = if (all.size > 1) all.take((all.size + 1) / 2).toSet()
        else frames.map { CanHex.bytes(it.data) }.distinct().let { it.take((it.size + 1) / 2).toSet() }
        return frames.partition { (if (all.size > 1) it.id else CanHex.bytes(it.data)) in first }
    }

    /** What to play now. */
    val current: List<CanFrame> get() = when (part) {
        Part.ALL -> frames
        Part.FIRST -> halves().first
        Part.SECOND -> halves().second
    }

    private val single get() = frames.all { it.id == frames[0].id && it.data.contentEquals(frames[0].data) }

    /** The next step, once [current] has been played and the car did ([reacted]) or didn't react. */
    fun answer(reacted: Boolean): ReplaySearch {
        if (result != null || frames.isEmpty()) return this
        if (reacted) {
            val left = ReplaySearch(current, Part.FIRST, null)
            return if (left.single) ReplaySearch(left.frames, Part.ALL, Result.FOUND) else left
        }
        return when (part) {
            Part.ALL -> ReplaySearch(frames, part, Result.NOTHING)
            Part.FIRST -> ReplaySearch(frames, Part.SECOND, null)
            Part.SECOND -> ReplaySearch(frames, part, Result.TOGETHER)
        }
    }
}
