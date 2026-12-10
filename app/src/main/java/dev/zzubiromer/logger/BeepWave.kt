package dev.zzubiromer.logger

import kotlin.math.PI
import kotlin.math.sin

/**
 * The alarm's sound, made a small piece at a time: beeps while triggered, silence otherwise.
 * A beep that has begun is always finished, so a one-sample alarm is still heard.
 */
class BeepWave(private val sampleRate: Int) {
    @Volatile private var triggers = 0
    private var seen = 0
    /** Position within the beep-and-pause being played, or -1 when silent. */
    private var pos = -1
    private val beep = sampleRate * BEEP_MS / 1000
    private val cycle = beep + sampleRate * PAUSE_MS / 1000
    private val ramp = sampleRate * 5 / 1000

    /** Called for every sample past the threshold. Only one thread may trigger. */
    fun trigger() { triggers++ }

    fun fill(out: ShortArray) {
        for (i in out.indices) {
            if (pos < 0 && triggers != seen) { seen = triggers; pos = 0 }
            if (pos < 0) { out[i] = 0; continue }
            out[i] = if (pos < beep) {
                // Soft edges, so it doesn't click.
                val edge = (minOf(pos, beep - pos).toDouble() / ramp).coerceAtMost(1.0)
                (sin(2 * PI * FREQUENCY * pos / sampleRate) * edge * 0.9 * Short.MAX_VALUE).toInt().toShort()
            } else 0
            if (++pos >= cycle) pos = -1
        }
    }

    companion object {
        const val FREQUENCY = 2000
        const val BEEP_MS = 180
        const val PAUSE_MS = 120
    }
}
