package dev.zzubiromer.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import dev.zzubiromer.logger.BeepWave

/**
 * Plays alarm beeps with no start-up delay: it plays silence all the time, because opening
 * the sound output only when an alarm goes off is slow.
 * Always from the phone's own speaker: playing over Bluetooth stopped the user's music (2026-11-30).
 */
class AlarmSound(private val context: Context, private val log: (String) -> Unit) {
    private class Player(val wave: BeepWave) { @Volatile var running = true }

    private val rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).coerceIn(8000, 48000)
    private var player: Player? = null

    /** Keeps the output ready (or not). Cheap to call often. */
    @Synchronized fun update(wanted: Boolean) {
        val p = player
        if (p != null && !wanted) { p.running = false; player = null }
        if (wanted && player == null) {
            val n = Player(BeepWave(rate))
            player = n
            Thread({ run(n) }, "alarm-sound").apply { isDaemon = true }.start()
        }
    }

    @Volatile private var lastRoute = ""

    private val am get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** The phone's own speaker. */
    private fun target(): AudioDeviceInfo? = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    /** Notes in the Log where Android really plays the sound, when that changes. */
    private fun report(actual: AudioDeviceInfo?) {
        actual ?: return
        val text = if (actual.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) "Alarm sound: phone speaker"
        else "Alarm sound: ${actual.productName}, though the phone speaker was asked for"
        if (text != lastRoute) { lastRoute = text; log(text) }
    }

    fun beep() { player?.wave?.trigger() }

    private fun run(p: Player) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val piece = ShortArray(rate / 100) // 10 ms
        while (p.running) {
            var track: AudioTrack? = null
            try {
                val wanted = target()
                track = open(wanted)
                track.play()
                var pieces = 0
                // Fails if the output device goes away: open it again.
                while (p.running) {
                    p.wave.fill(piece)
                    if (track.write(piece, 0, piece.size) < 0) break
                    // About once a second.
                    if (++pieces % 100 == 0) {
                        report(track.routedDevice)
                        if (target()?.id != wanted?.id) break
                    }
                }
            } catch (e: Exception) {
                Log.w("AlarmSound", "sound output failed", e)
            } finally {
                track?.let { t -> runCatching { t.pause(); t.flush() }; t.release() }
            }
            if (p.running) runCatching { Thread.sleep(500) }
        }
    }

    private fun open(wanted: AudioDeviceInfo?): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(min)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (wanted != null) track.preferredDevice = wanted
        return track
    }
}
