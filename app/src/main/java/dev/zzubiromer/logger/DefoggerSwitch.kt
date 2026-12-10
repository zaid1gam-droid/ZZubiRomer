package dev.zzubiromer.logger

/**
 * The rear defogger switch as a remote for the log, as in RomRaider: switching it on starts
 * recording, switching it off saves the log.
 *
 * It reacts only to a change, so a log started or stopped by hand is left alone until the switch
 * is next used. Until the first reading the switch counts as off, so a defogger that's already
 * on when logging begins starts a log. A new state must read the same [confirm] times in a row,
 * so one bad reading doesn't start or stop anything.
 */
class DefoggerSwitch(private val confirm: Int = 2) {
    private var state = false
    private var pending: Boolean? = null
    private var count = 0

    fun reset() {
        state = false
        pending = null
        count = 0
    }

    /** [on] is null when there's no reading. Returns true to start, false to stop, null for nothing. */
    fun update(on: Boolean?): Boolean? {
        if (on == null) return null
        if (on == state) { pending = null; count = 0; return null }
        if (pending != on) { pending = on; count = 0 }
        if (++count < confirm) return null
        state = on
        pending = null
        count = 0
        return on
    }
}
