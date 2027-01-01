package dev.zzubiromer.logger

/** Tells from the ECU's speed whether the car is standing still, for the deck app's menu. Anything unsure counts as moving. */
class ParkedWatch {
    private var readAt = -1L
    private var stillSince = -1L
    private var busyAt = -1L

    /** [speed] in any units; null if it wasn't read. */
    @Synchronized fun update(now: Long, speed: Double?) {
        if (speed == null || speed.isNaN()) return
        readAt = now
        if (speed != 0.0) stillSince = -1 else if (stillSince < 0) stillSince = now
    }

    @Synchronized fun reset() { readAt = -1; stillSince = -1; busyAt = -1 }

    /** [busy]: reading or clearing codes, which holds up the other readings until a moment after it's done. */
    @Synchronized fun parked(now: Long, busy: Boolean): Boolean {
        if (busy) busyAt = now
        val held = busyAt >= 0 && now - busyAt <= STALE_MS
        return stillSince >= 0 && readAt - stillSince >= STILL_MS && now - readAt <= if (held) BUSY_MS else STALE_MS
    }

    companion object {
        const val STILL_MS = 1500L
        const val STALE_MS = 3000L
        const val BUSY_MS = 20_000L
    }
}
