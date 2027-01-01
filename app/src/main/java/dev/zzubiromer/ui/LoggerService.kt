package dev.zzubiromer.ui

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** Holds the [LoggerEngine] for the life of the process. */
class ZZubiRomerApp : Application() {
    val engine: LoggerEngine by lazy { LoggerEngine(this) }
}

val Context.engine: LoggerEngine get() = (applicationContext as ZZubiRomerApp).engine

/**
 * Foreground service that runs while connected to the ECU. It keeps the app process and
 * the CPU awake (partial wake lock) so polling and recording continue with the screen off
 * or another app in front, and shows a notification with a Disconnect action. It also runs during
 * a ROM read, compare or flash, whose notification has no action: those stop from their own page.
 */
class LoggerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "ECU logging", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while the app is connected to the ECU"
            }
        )
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZZubiRomer:logging")
            .apply { setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            engine.disconnect()
            return START_NOT_STICKY
        }
        val usb = intent?.getBooleanExtra(EXTRA_USB, true) ?: true
        goForeground(usb)
        if (!started) {
            started = true
            scope.launch {
                // Refresh the notification text (state, rate, rows recorded) every 2 s.
                while (isActive) {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
                    delay(2000)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(usb: Boolean) {
        val n = buildNotification()
        val type = if (usb) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
        } catch (e: Exception) {
            // connectedDevice needs a granted USB permission; fall back to dataSync.
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }
    }

    private fun buildNotification(): Notification {
        val e = engine
        val flashing = e.flash.running.value
        val conn = e.conn.value
        val rec = e.recording.value
        val title = if (flashing) "ECU ${e.flash.mode.value?.label?.lowercase(Locale.US) ?: "flash"}: leave the ignition on" else when (conn) {
            is ConnState.Connected -> "Connected to ECU ${conn.ecuId}"
            is ConnState.Connecting -> conn.step
            is ConnState.Waiting -> "Car is off: log kept open"
            else -> "ZZubiRomer"
        }
        val text = if (flashing) e.flash.step.value else buildString {
            if (conn is ConnState.Waiting) append("Waiting for the ignition") else append(String.format(Locale.US, "%.1f samples/s", e.rate.value))
            if (e.fastPollActive.value) append(" · fast poll")
            if (rec != null) append(" · ● REC ${rec.rows} rows")
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnect = PendingIntent.getService(
            this, 1, Intent(this, LoggerService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .apply { if (!flashing) addAction(0, "Disconnect", disconnect) }
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "logging"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_DISCONNECT = "dev.zzubiromer.DISCONNECT"
        private const val EXTRA_USB = "usb"

        /** False if Android doesn't allow it, which it may not when the app isn't on screen. */
        fun start(context: Context, usb: Boolean): Boolean {
            val i = Intent(context, LoggerService::class.java).putExtra(EXTRA_USB, usb)
            return runCatching { ContextCompat.startForegroundService(context, i) }.isSuccess
        }

        /**
         * For a flash run, started from its page. A plain start, as the app is in front: one that ends at
         * once (no cable) may stop the service before it's up, which startForegroundService doesn't allow.
         */
        fun startForFlash(context: Context) {
            runCatching { context.startService(Intent(context, LoggerService::class.java).putExtra(EXTRA_USB, true)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LoggerService::class.java))
        }
    }
}
