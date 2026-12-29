package dev.zzubiromer.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.Reading
import dev.zzubiromer.logger.external.ExternalPlugin
import dev.zzubiromer.logger.external.ExternalPlugins
import dev.zzubiromer.transport.SerialAdapter
import dev.zzubiromer.transport.SerialIo
import dev.zzubiromer.transport.UsbSerial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * RomRaider's Plugins: wideband controllers and gauges on USB-to-serial adapters, read
 * alongside the ECU. Each plugin that's turned on gets its own adapter and runs on its own
 * while the app is connected; its sensors are in the Parameters list under External sensors.
 */
class ExternalSensors(
    private val app: Context,
    private val prefs: SharedPreferences,
    private val log: (String) -> Unit,
    /** Picks out the adapter that is the K-line cable, if the logger uses one: no plugin may take it. */
    private val kLineCable: (List<SerialAdapter>) -> SerialAdapter? = { null },
) {
    /** A row in the list of adapters: its key and what to call it. */
    data class Adapter(val key: String, val label: String, val id: String = key)

    private val _enabled = MutableStateFlow(prefs.getStringSet(ENABLED, null).orEmpty().toSet())
    /** Ids of the plugins turned on. */
    val enabled: StateFlow<Set<String>> = _enabled.asStateFlow()

    private val _ports = MutableStateFlow(
        ExternalPlugins.all.mapNotNull { p -> prefs.getString(PORT + p.id, null)?.let { p.id to it } }.toMap(),
    )
    /** The adapter chosen for each plugin; none means the first free one. */
    val ports: StateFlow<Map<String, String>> = _ports.asStateFlow()

    private val _adapters = MutableStateFlow<List<Adapter>>(emptyList())
    val adapters: StateFlow<List<Adapter>> = _adapters.asStateFlow()

    private val _status = MutableStateFlow<Map<String, String>>(emptyMap())
    /** What each running plugin is doing, to show under it. */
    val status: StateFlow<Map<String, String>> = _status.asStateFlow()

    /** Latest value of each sensor, and when it came. */
    private val latest = ConcurrentHashMap<String, Pair<Double, Long>>()
    private val jobs = HashMap<String, Job>()
    private var scope: CoroutineScope? = null
    /** Adapters in use, by plugin. */
    private val inUse = ConcurrentHashMap<String, String>()

    fun refreshAdapters() {
        _adapters.value = runCatching { findAdapters() }.getOrDefault(emptyList()).map { Adapter(it.key, it.label, it.id) }
    }

    /** The adapters plugged in now that a plugin can use. */
    private fun findAdapters(): List<SerialAdapter> {
        val all = UsbSerial.adapters(app)
        val cable = kLineCable(all)?.key
        return all.filter { it.key != cable }
    }

    /** The adapters that turned-on plugins have been given. */
    fun givenAdapters(): Set<String> = _ports.value.filterKeys { it in _enabled.value }.values.toSet()

    fun setEnabled(id: String, on: Boolean) {
        _enabled.update { if (on) it + id else it - id }
        prefs.edit().putStringSet(ENABLED, _enabled.value).apply()
        val s = scope
        if (s != null) { if (on) launch(s, id) else stopOne(id) }
    }

    fun setPort(id: String, key: String?) {
        _ports.update { if (key == null) it - id else it + (id to key) }
        prefs.edit().apply { if (key == null) remove(PORT + id) else putString(PORT + id, key) }.apply()
        val s = scope
        if (s != null && id in _enabled.value) { stopOne(id); launch(s, id) }
    }

    /** Starts every plugin that's turned on. Called when the app connects. */
    fun start(scope: CoroutineScope) {
        if (this.scope != null) return
        this.scope = scope
        refreshAdapters()
        _enabled.value.forEach { launch(scope, it) }
    }

    /** Stops them all. Called when the app disconnects. */
    fun stop() {
        scope = null
        jobs.keys.toList().forEach(::stopOne)
        latest.clear()
        _status.value = emptyMap()
    }

    private fun stopOne(id: String) {
        jobs.remove(id)?.cancel()
        inUse.remove(id)
        _status.update { it - id }
        ExternalPlugins.plugin(id)?.sensors?.forEach { latest.remove(it.id) }
    }

    private fun say(id: String, text: String) = _status.update { it + (id to text) }

    private fun launch(scope: CoroutineScope, id: String) {
        val plugin = ExternalPlugins.plugin(id) ?: return
        if (plugin.unavailable != null || jobs[id]?.isActive == true) return
        jobs[id] = scope.launch(Dispatchers.IO) {
            var reported = ""
            while (isActive) {
                try {
                    run(plugin)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val m = e.message ?: e.javaClass.simpleName
                    say(id, m)
                    if (m != reported) log("${plugin.name}: $m")
                    reported = m
                } finally {
                    inUse.remove(id)
                }
                delay(3000) // try again: the adapter may have been plugged back in
            }
        }
    }

    /** Opens the plugin's adapter and reads it until cancelled or the adapter goes. */
    private suspend fun run(plugin: ExternalPlugin) {
        val all = findAdapters()
        _adapters.value = all.map { Adapter(it.key, it.label, it.id) }
        val wanted = _ports.value[plugin.id]
        val adapter = if (wanted != null) {
            all.firstOrNull { it.key == wanted } ?: throw IllegalStateException("Its adapter isn't plugged in")
        } else {
            all.firstOrNull { it.key !in inUse.values } ?: throw IllegalStateException(
                if (all.isEmpty()) "No USB-to-serial adapter found" else "Every adapter is in use by another plugin",
            )
        }
        if (inUse.entries.any { it.key != plugin.id && it.value == adapter.key }) throw IllegalStateException("${adapter.label} is in use by another plugin")
        inUse[plugin.id] = adapter.key
        say(plugin.id, "Opening ${adapter.label}…")
        val io: SerialIo = adapter.open(plugin.baud, false)
        io.use { port ->
            val d = plugin.decoder()
            var lastData = 0L
            d.emit = { key, x -> latest["X_${plugin.id}_$key"] = x to SystemClock.elapsedRealtime(); lastData = SystemClock.elapsedRealtime() }
            d.note = { log("${plugin.name}: $it") }
            var deviceState: String? = null
            d.says = { deviceState = it }
            log("${plugin.name}: reading ${adapter.label} at ${plugin.baud} baud")
            for (c in d.opening()) { port.write(c.bytes); if (c.pauseMs > 0) delay(c.pauseMs) }
            val buf = ByteArray(256)
            var lastByte = SystemClock.elapsedRealtime()
            var shown = ""
            try {
                while (currentCoroutineContextActive()) {
                    val n = port.read(buf, 100)
                    val now = SystemClock.elapsedRealtime()
                    if (n > 0) {
                        lastByte = now
                        for (i in 0 until n) d.push(buf[i])?.let(port::write)
                    } else if (now - lastByte > 1000) {
                        lastByte = now
                        d.idle()?.let(port::write)
                    }
                    val said = deviceState
                    val text = when {
                        said != null && now - lastByte < STALE_MS -> "The device says: $said"
                        now - lastData < STALE_MS -> "Reading from ${adapter.label}"
                        now - lastByte < STALE_MS -> "Data is coming, but no readings yet (warming up?)"
                        else -> "Nothing from the device on ${adapter.label}"
                    }
                    if (text != shown) { shown = text; say(plugin.id, text) }
                }
            } finally {
                d.closing()?.let { runCatching { port.write(it) } }
            }
        }
    }

    private suspend fun currentCoroutineContextActive() = kotlinx.coroutines.currentCoroutineContext().isActive

    /** Readings for the external sensors in [params]. */
    fun readings(params: List<LoggerParam.External>, unit: (String) -> Int): Map<String, Reading> {
        val now = SystemClock.elapsedRealtime()
        val on = _enabled.value
        return params.associate { p ->
            val conv = p.conversions.getOrNull(unit(p.id)) ?: p.conversions.firstOrNull()
            val units = conv?.units.orEmpty()
            val v = latest[p.id]?.takeIf { now - it.second < STALE_MS }?.first
            p.id to when {
                p.plugin !in on -> Reading(Double.NaN, "—", units, conv, "Turn on ${ExternalPlugins.plugin(p.plugin)?.name} under Plugins on the Connect page")
                v == null || conv == null -> Reading(Double.NaN, "—", units, conv)
                else -> conv.evaluate(v).let { Reading(it, conv.format(it), units, conv) }
            }
        }
    }

    companion object {
        private const val ENABLED = "extPlugins"
        private const val PORT = "extPort_"
        /** A value older than this is no longer shown. */
        const val STALE_MS = 2000L
    }
}
