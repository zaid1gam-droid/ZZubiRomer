package dev.zzubiromer.ui

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.DeckPage
import dev.zzubiromer.logger.GaugeRange
import dev.zzubiromer.logger.Redline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Gives the separate deck app (the ZZDeckTest project, installed from Google Play) the readings to show on an Android
 * Auto deck, and lets it start and stop a recording and arm or cancel the acceleration timer and the road dyno.
 * It can connect as set up on the phone and, only while the car stands still, offers the menu in [DeckMenu]. No ROM work,
 * no flashing and nothing sent on the CAN bus.
 * Only that app's package is answered. The numbers below are also in its ZZLink.kt: change both together.
 */
class DeckLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** One for each screen listening: the deck, and the deck app's page on the phone. */
    private val sending = HashMap<IBinder, Job>()

    private val menu by lazy { DeckMenu(applicationContext, engine, scope) }
    /** The menu page open on a screen, for the listeners that have one open. */
    private val menuOpen = HashMap<IBinder, OpenPage>()

    /** A new one each time a page is opened, so the page is then sent even if it's the same as before. */
    private class OpenPage(val path: String)

    private val incoming = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (packageManager.getPackagesForUid(msg.sendingUid)?.contains(DECK_APP) != true) return
            when (msg.what) {
                MSG_START -> msg.replyTo?.let(::send)
                MSG_STOP -> msg.replyTo?.let { stop(it.binder) }
                MSG_RECORD -> if (msg.arg1 == 1) engine.startRecording() else engine.stopRecording()
                MSG_TIMER -> arm(PerfMode.TIMER, msg.arg1 == 1)
                MSG_DYNO -> arm(PerfMode.DYNO, msg.arg1 == 1)
                MSG_CONNECT -> connect()
                MSG_MENU -> msg.replyTo?.let { menu(it, msg.data.getString("path").orEmpty(), msg.data.getString("press")) }
            }
        }
    })

    override fun onBind(intent: Intent?): IBinder = incoming.binder

    override fun onUnbind(intent: Intent?): Boolean {
        sending.keys.toList().forEach(::stop)
        return false
    }

    override fun onDestroy() {
        engine.deckWatching = false
        scope.cancel()
    }

    private fun stop(listener: IBinder) {
        sending.remove(listener)?.cancel()
        menuOpen.remove(listener)
        engine.deckWatching = sending.isNotEmpty()
    }

    private fun connect() {
        scope.launch {
            withTimeoutOrNull(10_000) { engine.protocol.first { it != null } } // the app may only just have been started
            engine.connect()
        }
    }

    /** Opens a menu page ("" closes the menu), or does what was pressed on it. */
    private fun menu(from: Messenger, path: String, press: String?) {
        if (path.isEmpty() || !engine.parked()) { menuOpen.remove(from.binder); return }
        if (press == null) {
            menuOpen[from.binder] = OpenPage(path)
            menu.opened(path)
        } else menu.press(path, press)?.let { text ->
            runCatching { from.send(Message.obtain(null, MSG_SAY).apply { data = Bundle().apply { putString("text", text) } }) }
        }
    }

    /** Arms or cancels the timer or the dyno ([which]). One that's armed is never replaced by the other. */
    private fun arm(which: PerfMode, on: Boolean) {
        val mode = engine.perf.live.value.mode
        if (!on) { if (mode == which) engine.perf.cancel(); return }
        if (mode != PerfMode.NONE || engine.conn.value !is ConnState.Connected) return
        if (which == PerfMode.DYNO) engine.perf.armDyno(engine.supported.value, engine.external.enabled.value, save = true)
        else engine.perf.armTimer(engine.supported.value, save = true)
    }

    private fun send(to: Messenger) {
        sending.remove(to.binder)?.cancel()
        engine.deckWatching = true
        sending[to.binder] = scope.launch {
            var last: Page? = null
            var lastMenu: DeckMenu.Page? = null
            var lastOpen: OpenPage? = null
            var sentAt = 0L
            while (isActive) {
                val page = page()
                val now = SystemClock.elapsedRealtime()
                // Unchanged pages are only repeated to show that the link is alive.
                if (page != last || now - sentAt >= ALIVE_MS) {
                    try {
                        to.send(Message.obtain(null, MSG_PAGE).apply { data = page.bundle() })
                    } catch (_: RemoteException) { // the deck app has gone
                        return@launch
                    }
                    last = page
                    sentAt = now
                }
                val opened = menuOpen[to.binder]
                val open = opened?.let { menu.page(it.path) }
                if (open != null && (open != lastMenu || opened !== lastOpen)) {
                    try {
                        to.send(Message.obtain(null, MSG_MENU_PAGE).apply { data = open.bundle() })
                    } catch (_: RemoteException) {
                        return@launch
                    }
                }
                lastMenu = open
                lastOpen = opened
                delay(PAGE_MS)
            }
        }
    }

    private data class Gauge(
        val name: String, val value: String, val units: String, val fraction: Float, val warn: Boolean, val dial: Boolean,
    )

    /** The timer. [mode]: 0 not armed, 1 armed or running, 2 can't be armed now. */
    private data class Timer(
        val mode: Int, val status: String, val seconds: String, val speed: String, val distance: String, val results: List<DeckPage.Result>,
    )

    /** The road dyno. [mode] as for the timer. [now]: a big figure and two smaller ones, each followed by what it is. */
    private data class Dyno(val mode: Int, val status: String, val now: List<String>, val results: List<DeckPage.Result>)

    private data class Page(
        val state: Int, val status: String, val rows: Int, val gauges: List<Gauge>, val timer: Timer, val dyno: Dyno,
        /** What to do about the connection, if there's something. */
        val hint: String,
        val parked: Boolean,
    ) {
        fun bundle() = Bundle().apply {
            putInt("version", VERSION)
            putInt("state", state)
            putString("status", status)
            putInt("rows", rows)
            putString("hint", hint)
            putBoolean("parked", parked)
            putBoolean("connect", true) // this version can connect and has the menu
            putStringArray("names", gauges.map { it.name }.toTypedArray())
            putStringArray("values", gauges.map { it.value }.toTypedArray())
            putStringArray("units", gauges.map { it.units }.toTypedArray())
            putFloatArray("fractions", gauges.map { it.fraction }.toFloatArray())
            putBooleanArray("warnings", gauges.map { it.warn }.toBooleanArray())
            putBooleanArray("dials", gauges.map { it.dial }.toBooleanArray())
            putInt("timerMode", timer.mode)
            putString("timerStatus", timer.status)
            putStringArray("timerNow", arrayOf(timer.seconds, timer.speed, timer.distance))
            putStringArray("resultNames", timer.results.map { it.label }.toTypedArray())
            putStringArray("resultTimes", timer.results.map { it.time }.toTypedArray())
            putStringArray("resultNotes", timer.results.map { it.note }.toTypedArray())
            putInt("dynoMode", dyno.mode)
            putString("dynoStatus", dyno.status)
            putStringArray("dynoNow", dyno.now.toTypedArray())
            putStringArray("dynoNames", dyno.results.map { it.label }.toTypedArray())
            putStringArray("dynoValues", dyno.results.map { it.time }.toTypedArray())
            putStringArray("dynoNotes", dyno.results.map { it.note }.toTypedArray())
        }
    }

    private fun page(): Page {
        val e = engine
        val conn = e.conn.value
        val live = conn is ConnState.Connected
        val byId = e.protocol.value?.params.orEmpty().associateBy { it.id }
        val supported = e.supported.value
        val (dials, tiles) = e.deckGauges.value?.let { own ->
            fun known(ids: List<String>) = ids.filter { it in byId && supported?.contains(it) ?: true }
            known(own.take(DeckPage.DIALS)) to known(own.drop(DeckPage.DIALS))
        } ?: DeckMenu.shownOnPhone(e)
        val readings = e.readings.value
        val gauges = (dials + tiles).map { id ->
            val p = byId.getValue(id)
            val r = readings[id].takeIf { live }
            val conv = r?.conversion ?: p.conversions.getOrNull(e.units.value[id] ?: 0)
            val units = r?.units ?: conv?.units.orEmpty()
            val key = Redline.key(id, units)
            val ok = r != null && r.error == null && !r.value.isNaN()
            val (lo, hi) = e.scales.value[key]
                ?: GaugeRange.of(p.name, units, conv?.gaugeMin, conv?.gaugeMax, e.telemetry.range(key))
            val switch = p is LoggerParam.Switch
            Gauge(
                name = p.name.trimEnd('*', ' '),
                value = when {
                    r == null -> "–"
                    !ok -> "N/A"
                    switch -> if (r.value > 0) "On" else "Off"
                    else -> r.text
                },
                units = if (switch) "" else units,
                fraction = if (ok) Redline.fraction(r!!.value, lo, hi) else -1f, // no needle
                warn = live && e.showsWarning(p, r),
                dial = id in dials,
            )
        }
        val status = when (conn) {
            is ConnState.Connected -> String.format(Locale.US, "Connected, %.0f/s", maxOf(e.rate.value, e.kRate.value))
            is ConnState.Connecting -> "Connecting…"
            is ConnState.Waiting -> "Car is off: log paused"
            else -> "Not connected"
        }
        val hint = when (conn) {
            is ConnState.Connecting -> if (conn.step.contains("permission")) "Allow USB access on the phone" else ""
            is ConnState.Failed -> conn.message
            else -> ""
        }
        return Page(if (live) 2 else if (conn is ConnState.Connecting || conn is ConnState.Waiting) 1 else 0, status, e.recording.value?.rows ?: -1, gauges, timerNow(live), dynoNow(live), hint, e.parked())
    }

    private fun n(format: String, v: Double) = if (v.isNaN()) "–" else String.format(Locale.US, format, v)

    /** Whether a run is in the saved ones. Looking it up goes through all its samples, so it's only done when something changed. */
    private class SavedCheck {
        private var run: Any? = null
        private var metric = false
        private var saved: Set<Any>? = null
        private var yes = false

        operator fun invoke(r: Any, m: Boolean, all: Set<Any>, key: Any): Boolean {
            if (r !== run || m != metric || all !== saved) { run = r; metric = m; saved = all; yes = key in all }
            return yes
        }
    }

    private val slipSaved = SavedCheck()
    private val dynoSaved = SavedCheck()

    private fun timerNow(connected: Boolean): Timer {
        val now = engine.perf.live.value
        val last = engine.perf.slip.value
        if (now.mode == PerfMode.TIMER) {
            // The last run's results go as soon as a new one is armed.
            return Timer(1, now.status, n("%.2f", now.elapsed), n("%.0f", now.kmh), n("%.0f", now.distance), DeckPage.results(null))
        }
        val problem = when {
            !connected -> "Connect in ZZubiRomer first."
            now.mode == PerfMode.DYNO -> "The road dyno is armed."
            PerfController.SPEED !in engine.supported.value.orEmpty() -> "This ECU doesn't give Vehicle Speed."
            else -> null
        }
        val status = problem ?: when {
            last == null -> "Press Arm with the car stopped."
            last.complete -> "Last run"
            else -> "Last run, ended early"
        } + if (last != null && slipSaved(last, false, engine.perf.saved.value, last)) ". Saved." else ""
        return Timer(
            if (problem == null) 0 else 2, status,
            last?.samples?.lastOrNull()?.let { n("%.2f", it.first) } ?: "–", last?.let { n("%.0f", it.peakKmh) } ?: "–",
            last?.let { n("%.0f", it.distanceM) } ?: "–", DeckPage.results(last),
        )
    }

    private fun dynoNow(connected: Boolean): Dyno {
        val perf = engine.perf
        val now = perf.live.value
        val metric = perf.metric.value
        if (now.mode == PerfMode.DYNO) {
            // Shorter than the phone's words, to be read at a glance.
            val status = if (now.elapsed > 0) "Pulling: hold full throttle" else "Ready. Full throttle from 2500 rpm"
            return Dyno(
                1, status, listOf(n("%.0f", now.rpm), "rpm", n("%.0f", now.kmh) + " km/h", "speed", n("%.1f", now.elapsed) + " s", "pull"),
                DeckPage.dynoResults(null, metric),
            )
        }
        val problem = when {
            !connected -> "Connect in ZZubiRomer first."
            now.mode == PerfMode.TIMER -> "The timer is armed."
            else -> perf.dynoBlock(engine.supported.value, engine.external.enabled.value)
        }
        val failed = perf.dynoProblem.value
        // After a pull that couldn't be worked out, the one before it isn't shown as if it were the last.
        val last = perf.dyno.value.takeIf { failed == null }
        val power = last?.let { DeckPage.power(it, metric) }
        val status = problem ?: failed ?: when {
            last == null -> "Press Arm, then pull in 3rd or 4th gear."
            dynoSaved(last, metric, perf.saved.value, last to metric) -> "Last pull. Saved."
            else -> "Last pull"
        }
        return Dyno(
            if (problem == null) 0 else 2, status,
            listOf(
                power?.first ?: "–", power?.second ?: if (metric) "kW" else "whp", last?.gear?.toString() ?: "–", "gear",
                last?.let { n("%.1f s", it.samples.last().seconds - it.samples.first().seconds) } ?: "–", "pull",
            ),
            DeckPage.dynoResults(last, metric),
        )
    }

    private companion object {
        const val DECK_APP = "dev.zzubiromer.decktest"
        const val VERSION = 1
        const val MSG_START = 1
        const val MSG_STOP = 2
        const val MSG_RECORD = 3
        const val MSG_TIMER = 4
        const val MSG_DYNO = 5
        const val MSG_MENU = 6
        const val MSG_CONNECT = 7
        const val MSG_PAGE = 10
        const val MSG_MENU_PAGE = 11
        const val MSG_SAY = 12
        const val PAGE_MS = 50L
        const val ALIVE_MS = 1000L
    }
}
