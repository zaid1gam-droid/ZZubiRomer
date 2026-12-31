package dev.zzubiromer.logger

/** Says when something that may happen at most once every [periodMs] is due, keeping to that average. */
class Pace(private val periodMs: Long) {
    private var next: Long? = null

    fun due(nowMs: Long): Boolean {
        val at = next ?: nowMs
        if (nowMs < at) return false
        // Counted from when it was due, so readings that come a little late don't slow it down.
        next = if (nowMs - at < periodMs) at + periodMs else nowMs + periodMs
        return true
    }
}
