package dev.zzubiromer.logger

/**
 * Tells when the car is switched off and on again, from the engine speed and (where the ECU
 * reports it) the ignition switch.
 *
 * Off: the engine was running and has been at 0 rpm for [holdMs], or the ignition switch was on
 * and has read off for [holdMs]. A running engine always counts as on, whatever the switch says.
 * On again: the engine turns, or the ignition switch goes back on.
 */
class IgnitionWatch(private val holdMs: Long = 1000) {
    enum class Event { OFF, ON }

    var off = false
        private set
    private var ran = false
    private var switchOn = false
    private var switchOffSeen = false
    private var stoppedAt: Long? = null
    private var switchOffAt: Long? = null

    fun reset() {
        off = false
        ran = false
        switchOn = false
        switchOffSeen = false
        stoppedAt = null
        switchOffAt = null
    }

    /** [rpm] and [ignition] are null when unknown. */
    fun update(now: Long, rpm: Double?, ignition: Boolean?): Event? {
        val running = rpm != null && rpm > 0
        if (off) {
            if (ignition == false) switchOffSeen = true
            if (!running && !(ignition == true && switchOffSeen)) return null
            reset()
            ran = running
            switchOn = ignition == true
            return Event.ON
        }
        if (running) {
            ran = true
            stoppedAt = null
            switchOffAt = null
            if (ignition == true) switchOn = true
            return null
        }
        stoppedAt = if (ran && rpm != null) stoppedAt ?: now else null
        if (ignition == true) switchOn = true
        switchOffAt = if (switchOn && ignition == false) switchOffAt ?: now else null
        val due = listOfNotNull(stoppedAt, switchOffAt).any { now - it >= holdMs }
        if (!due) return null
        off = true
        switchOffSeen = ignition == false
        return Event.OFF
    }
}
