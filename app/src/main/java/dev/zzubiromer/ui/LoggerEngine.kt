package dev.zzubiromer.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import dev.zzubiromer.core.EcuDefinitionParser
import dev.zzubiromer.core.EcuRomDefinition
import dev.zzubiromer.core.LoggerDefinition
import dev.zzubiromer.core.LoggerDefinitionParser
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.core.ModuleDef
import dev.zzubiromer.core.ProtocolDef
import dev.zzubiromer.core.ssm.EcuInit
import dev.zzubiromer.core.ssm.SsmCan
import dev.zzubiromer.core.ssm.SsmKLine
import dev.zzubiromer.core.ssm.SsmProtocol
import dev.zzubiromer.logger.Alarm
import dev.zzubiromer.logger.CsvLogWriter
import dev.zzubiromer.core.rom.RomDefinitionParser
import dev.zzubiromer.flash.EcuType
import dev.zzubiromer.flash.Flasher
import dev.zzubiromer.logger.external.ExternalPlugins
import dev.zzubiromer.logger.DtcStatus
import dev.zzubiromer.logger.DualSession
import dev.zzubiromer.logger.GaugeRange
import dev.zzubiromer.logger.IgnitionWatch
import dev.zzubiromer.logger.DefoggerSwitch
import dev.zzubiromer.logger.LearningReader
import dev.zzubiromer.logger.LearningResult
import dev.zzubiromer.logger.LoggerSession
import dev.zzubiromer.logger.Pace
import dev.zzubiromer.logger.ParkedWatch
import dev.zzubiromer.logger.Profile
import dev.zzubiromer.logger.Reading
import dev.zzubiromer.logger.Redline
import dev.zzubiromer.logger.Reports
import dev.zzubiromer.logger.Telemetry
import dev.zzubiromer.logger.movedTo
import dev.zzubiromer.transport.CableException
import dev.zzubiromer.transport.EcuLink
import dev.zzubiromer.transport.OpenPort2
import dev.zzubiromer.transport.OpenPort2CanLink
import dev.zzubiromer.transport.OpenPort2KLineLink
import dev.zzubiromer.transport.SerialAdapter
import dev.zzubiromer.transport.SerialKLineLink
import dev.zzubiromer.transport.UsbBulkIo
import dev.zzubiromer.transport.UsbDenied
import dev.zzubiromer.transport.UsbSerial
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LinkKind(val label: String, val detail: String) {
    OPENPORT_KLINE("OpenPort 2.0 – K-line", "Standard and Extended parameters, slower (SSM over ISO9141, 4800 baud)"),
    OPENPORT_CAN("OpenPort 2.0 – CAN", "Fast, standard parameters; the ECU may refuse Extended ones (SSM over ISO15765, 500 kbps)"),
    OPENPORT_DUAL("OpenPort 2.0 – CAN + K-line", "Both at once: standard parameters over CAN, Extended ones over K-line"),
    SERIAL_KLINE("K-line cable (VAG KKL 409.1)", "Standard and Extended parameters, slower. Logging, codes and learning values only"),
    ;

    /** SSM over K-line only. */
    val isKLine: Boolean get() = this == OPENPORT_KLINE || this == SERIAL_KLINE
}

sealed interface ConnState {
    data object Disconnected : ConnState
    data class Connecting(val step: String) : ConnState
    data class Connected(val ecuId: String, val link: String) : ConnState
    /** The car is off; the recording is kept open until it answers again. */
    data class Waiting(val message: String) : ConnState
    data class Failed(val message: String) : ConnState
}

data class Recording(val fileName: String, val rows: Int)

/** State of a one-off ECU job (reading codes, learning values). */
sealed interface Job2<out T> {
    data object Idle : Job2<Nothing>
    data class Busy(val step: String) : Job2<Nothing>
    data class Done<T>(val value: T) : Job2<T>
    data class Failed(val message: String) : Job2<Nothing>
}

/**
 * The logger itself: definition, connection, polling, recording, trouble codes and
 * learning values. It lives as long as the app process (owned by [ZZubiRomerApp]), not a
 * screen, so logging carries on with the screen off or another app in front while
 * [LoggerService] keeps the process in the foreground.
 */
class LoggerEngine(private val app: Application) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("zzubiromer", Context.MODE_PRIVATE)

    private val _definitionName = MutableStateFlow("Loading…")
    val definitionName: StateFlow<String> = _definitionName.asStateFlow()

    private val _protocol = MutableStateFlow<ProtocolDef?>(null)
    val protocol: StateFlow<ProtocolDef?> = _protocol.asStateFlow()

    private val _linkKind = MutableStateFlow(
        runCatching { LinkKind.valueOf(prefs.getString("linkKind", null) ?: "") }.getOrDefault(LinkKind.OPENPORT_KLINE)
    )
    val linkKind: StateFlow<LinkKind> = _linkKind.asStateFlow()

    private val _conn = MutableStateFlow<ConnState>(ConnState.Disconnected)
    val conn: StateFlow<ConnState> = _conn.asStateFlow()

    /** Ids the connected ECU supports (null = not connected, show everything). */
    private val _supported = MutableStateFlow<Set<String>?>(null)
    val supported: StateFlow<Set<String>?> = _supported.asStateFlow()
    private var supportedParams: List<LoggerParam> = emptyList()

    /** The last connected ECU and its parameters, so the list stays filtered while offline. */
    private val _known = MutableStateFlow(
        prefs.getString("lastEcu", null)?.let { it to prefs.getStringSet("lastSupported", null).orEmpty().toSet() }
    )
    val known: StateFlow<Pair<String, Set<String>>?> = _known.asStateFlow()

    private val _onlyEcu = MutableStateFlow(prefs.getBoolean("onlyEcu", true))
    /** Parameters tab lists only this ECU's parameters. */
    val onlyEcu: StateFlow<Boolean> = _onlyEcu.asStateFlow()

    fun setOnlyEcu(on: Boolean) {
        _onlyEcu.value = on
        prefs.edit().putBoolean("onlyEcu", on).apply()
    }

    private val _collapsed = MutableStateFlow(prefs.getStringSet("collapsed", null).orEmpty().toSet())
    /** Parameter sections that are minimised. */
    val collapsed: StateFlow<Set<String>> = _collapsed.asStateFlow()

    fun setCollapsed(sections: Set<String>) {
        _collapsed.value = sections
        prefs.edit().putStringSet("collapsed", sections).apply()
    }

    private val _scan = MutableStateFlow<Job2<String>>(Job2.Idle)
    val scan: StateFlow<Job2<String>> = _scan.asStateFlow()
    @Volatile private var scanning = false
    @Volatile private var scanRefused: Set<String> = emptySet()

    private val _selected = MutableStateFlow(
        prefs.getString("order", null)?.split(',')?.filter { it.isNotEmpty() }
            ?: prefs.getStringSet("selected", null)?.toList() ?: emptyList()
    )
    /** Selected parameter ids, in selection order. */
    val selected: StateFlow<List<String>> = _selected.asStateFlow()

    private val _units = MutableStateFlow<Map<String, Int>>(emptyMap())
    val units: StateFlow<Map<String, Int>> = _units.asStateFlow()

    private val _readings = MutableStateFlow<Map<String, Reading>>(emptyMap())
    val readings: StateFlow<Map<String, Reading>> = _readings.asStateFlow()

    private val _rate = MutableStateFlow(0.0)
    val rate: StateFlow<Double> = _rate.asStateFlow()

    private val _recording = MutableStateFlow<Recording?>(null)
    val recording: StateFlow<Recording?> = _recording.asStateFlow()

    private val _console = MutableStateFlow<List<String>>(emptyList())
    val console: StateFlow<List<String>> = _console.asStateFlow()

    // ---- look ----
    private val _skin = MutableStateFlow(
        runCatching { Skin.valueOf(prefs.getString("skin", null) ?: "") }.getOrDefault(Skin.DEFAULT)
    )
    val skin: StateFlow<Skin> = _skin.asStateFlow()

    fun setSkin(s: Skin) {
        _skin.value = s
        prefs.edit().putString("skin", s.name).apply()
    }

    // ---- dashboard ----
    private val _dials = MutableStateFlow(prefs.getBoolean("dials", true))
    /** Dashboard shows dial gauges (true) or tiles (false). */
    val dials: StateFlow<Boolean> = _dials.asStateFlow()

    fun setDials(on: Boolean) {
        _dials.value = on
        prefs.edit().putBoolean("dials", on).apply()
    }

    private val _bigGauges = MutableStateFlow(idSet(prefs.getString("bigGauges", null)))
    /** Ids of the gauges shown at double size. */
    val bigGauges: StateFlow<Set<String>> = _bigGauges.asStateFlow()

    private fun idSet(s: String?): Set<String> = s?.split(',')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    fun setBigGauge(id: String, on: Boolean) = setBigGauges(if (on) _bigGauges.value + id else _bigGauges.value - id)

    private fun setBigGauges(ids: Set<String>) {
        _bigGauges.value = ids
        prefs.edit().putString("bigGauges", ids.joinToString(",")).apply()
    }

    private val _night = MutableStateFlow(prefs.getBoolean("night", false))
    /** Night mode: dark, dimmed dashboard for driving. */
    val night: StateFlow<Boolean> = _night.asStateFlow()

    fun setNight(on: Boolean) {
        _night.value = on
        prefs.edit().putBoolean("night", on).apply()
    }

    private val _redlines = MutableStateFlow(
        prefs.all.filterKeys { it.startsWith(REDLINE_PREFIX) }
            .mapNotNull { (k, v) -> (v as? Float)?.let { k.removePrefix(REDLINE_PREFIX) to it.toDouble() } }
            .toMap()
    )
    /** User-set warning points, keyed by "parameterId|units". */
    val redlines: StateFlow<Map<String, Double>> = _redlines.asStateFlow()

    /** Set (or with null, reset to the automatic one) the warning point of a gauge. */
    fun setRedline(key: String, value: Double?) {
        _redlines.update { if (value == null) it - key else it + (key to value) }
        prefs.edit().apply {
            if (value == null) remove(REDLINE_PREFIX + key) else putFloat(REDLINE_PREFIX + key, value.toFloat())
        }.apply()
    }

    private val _warnings = MutableStateFlow(
        prefs.all.filterKeys { it.startsWith(WARN_PREFIX) }
            .mapNotNull { (k, v) -> (v as? Boolean)?.let { k.removePrefix(WARN_PREFIX) to it } }
            .toMap()
    )
    /**
     * Whether a gauge with no alarm on shows its redline and knock warnings, where the user chose.
     * Otherwise it doesn't, unless a redline was set (before there was a choice) and no alarm.
     */
    val warnings: StateFlow<Map<String, Boolean>> = _warnings.asStateFlow()

    fun setWarning(key: String, on: Boolean) {
        _warnings.update { it + (key to on) }
        prefs.edit().putBoolean(WARN_PREFIX + key, on).apply()
    }

    fun warningOn(key: String): Boolean =
        _warnings.value[key] ?: (_redlines.value[key] != null && _alarms.value[key] == null)

    /** Whether a gauge showing [r] is red now: its alarm, or the redline and knock warnings if the user asked for them. */
    fun showsWarning(p: LoggerParam, r: Reading?): Boolean {
        if (r == null || p is LoggerParam.Switch) return false
        val key = Redline.key(p.id, r.units)
        return when {
            _alarms.value[key]?.enabled == true -> telemetry.alarmShowing(key, SystemClock.elapsedRealtime())
            !warningOn(key) -> false
            else -> Redline.warn(p.name, r.value, _redlines.value[key])
        }
    }

    private val _scales = MutableStateFlow(
        prefs.all.filterKeys { it.startsWith(SCALE_PREFIX) }
            .mapNotNull { (k, v) -> (v as? String)?.let(GaugeRange::decode)?.let { k.removePrefix(SCALE_PREFIX) to it } }
            .toMap()
    )
    /** Gauge scales set by the user (lowest to highest), keyed by "parameterId|units". */
    val scales: StateFlow<Map<String, Pair<Double, Double>>> = _scales.asStateFlow()

    /** Set (or with null, go back to the automatic) scale of a gauge. */
    fun setScale(key: String, scale: Pair<Double, Double>?) {
        _scales.update { if (scale == null) it - key else it + (key to scale) }
        prefs.edit().apply {
            if (scale == null) remove(SCALE_PREFIX + key) else putString(SCALE_PREFIX + key, GaugeRange.encode(scale))
        }.apply()
    }

    // ---- lowest/highest values, alarms, graph ----

    /** Fed with every sample, so it's complete with the screen off too. */
    val telemetry = Telemetry()

    /** The Performance tab: timer, road dyno and car profiles. */
    val perf by lazy { PerfController(app, prefs, scope, ::log) }

    /** The Logs page: a saved recording, opened to look through. */
    val logs by lazy { LogViewerController(app, scope) }

    /**
     * The CAN bus page: listening to the bus, finding codes, sending test frames. Starting it disconnects the
     * logger, and connecting the logger stops it; a flash keeps the cable to itself.
     */
    val can by lazy {
        CanController(app, scope, cableBusy = {
            if (flash.running.value) "A flash is running: the CAN bus page can't use the cable until it ends." else null
        }, loggerActive = { loggerActive }, freeCable = ::releaseCable, log = ::log)
    }

    /** Connected, connecting, or waiting for the car with a paused log. */
    private val loggerActive get() = _conn.value.let { it is ConnState.Connected || it is ConnState.Connecting || it is ConnState.Waiting }

    /** The connect in progress, if any. */
    private var connecting: Job? = null

    /** Disconnects the logger for the CAN bus page, saving a recording first. A connect in progress is let finish. */
    private suspend fun releaseCable() {
        connecting?.join()
        if (!loggerActive) return
        toast(if (_recording.value != null) "Saving the recording and disconnecting the logger…" else "Disconnecting the logger…")
        disconnect().join()
    }

    private fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

    // ---- the deck app (see DeckLinkService) ----
    /** Set while the deck app is showing: speed and rpm are then always read, for its parked-only menu. */
    @Volatile var deckWatching = false
        set(on) { if (on != field) parkedWatch.reset(); field = on }
    private val parkedWatch = ParkedWatch()
    @Volatile private var deckReadAt = 0L
    /** The last engine speed read for the deck app's menu. */
    @Volatile var deckRpm = Double.NaN
        private set

    /** Whether the car is known to be standing still, with no timed run or pull armed. */
    fun parked(): Boolean = _conn.value is ConnState.Connected && perf.live.value.mode == PerfMode.NONE &&
        parkedWatch.parked(SystemClock.elapsedRealtime(), busy = _codes.value is Job2.Busy)

    private val _deckGauges = MutableStateFlow(prefs.getString("deckGauges", null)?.split(','))
    /** The deck's own gauges, if chosen there: two dials, then four tiles, "" for an empty place. Null: as on the Dashboard. */
    val deckGauges: StateFlow<List<String>?> = _deckGauges.asStateFlow()

    fun setDeckGauges(ids: List<String>?) {
        _deckGauges.value = ids
        prefs.edit().apply { if (ids == null) remove("deckGauges") else putString("deckGauges", ids.joinToString(",")) }.apply()
    }

    /** The MAF scaling tool, opened from the Logs page. */
    val maf by lazy { MafController(app, scope, rom, logs.file) }

    /** RomRaider's Plugins: wideband controllers and gauges on USB-to-serial adapters. */
    val external: ExternalSensors by lazy { ExternalSensors(app, prefs, ::log, ::kLineCable) }

    /** The ROM editor (Diagnostics tab), using the same ECU definition as the learning view. */
    val rom by lazy {
        RomController(app, prefs, scope, ::log, readings) {
            val uri = prefs.getString("ecuDefUri", null)
            if (uri != null) {
                ecuDefLabel() to { app.contentResolver.openInputStream(Uri.parse(uri)) ?: throw IllegalStateException("Could not open the ECU definition") }
            } else {
                "Default" to { app.assets.open(BUILT_IN_ECU_DEFS) }
            }
        }
    }

    /** Flashing the open ROM to the ECU, on its own page reached from the ROM editor. */
    val flash by lazy { FlashController(app, scope, ::log) }

    /** The Flash page is showing (in place of the Diagnostics tab's cards). */
    val flashOpen = MutableStateFlow(false)

    /** The Read ROM page is showing. */
    val readRomOpen = MutableStateFlow(false)

    /**
     * The type of ECU a CAL ID belongs to, or null if it isn't listed, from the imported ECU
     * definition or else the built-in one. Reads a file: call it off the main thread.
     */
    fun ecuType(calId: String): EcuType? {
        val imported = prefs.getString("ecuDefUri", null)?.let { uri ->
            runCatching {
                RomDefinitionParser.romId({ app.contentResolver.openInputStream(Uri.parse(uri)) ?: error("Could not open the ECU definition") }, calId)
            }.getOrNull()
        }
        return Flasher.ecuType(imported) ?: Flasher.ecuType(RomDefinitionParser.romId({ app.assets.open(BUILT_IN_ECU_DEFS) }, calId))
    }

    /** Forget the lowest and highest values seen and the graph history. */
    fun resetData() = telemetry.reset()

    private val _alarms = MutableStateFlow(
        prefs.all.filterKeys { it.startsWith(ALARM_PREFIX) }
            .mapNotNull { (k, v) -> (v as? String)?.let(Alarm::decode)?.let { k.removePrefix(ALARM_PREFIX) to it } }
            .toMap()
    )
    /** User-set alarms, keyed by "parameterId|units". */
    val alarms: StateFlow<Map<String, Alarm>> = _alarms.asStateFlow()

    fun setAlarm(key: String, alarm: Alarm) {
        _alarms.update { it + (key to alarm) }
        telemetry.clearAlarm(key)
        prefs.edit().putString(ALARM_PREFIX + key, alarm.encode()).apply()
    }

    private val _graph = MutableStateFlow(prefs.getBoolean("graph", false))
    /** Dashboard shows moving graphs instead of gauges. */
    val graph: StateFlow<Boolean> = _graph.asStateFlow()

    fun setGraph(on: Boolean) {
        _graph.value = on
        prefs.edit().putBoolean("graph", on).apply()
    }

    private val _graphCombine = MutableStateFlow(prefs.getBoolean("graphCombine", false))
    val graphCombine: StateFlow<Boolean> = _graphCombine.asStateFlow()

    fun setGraphCombine(on: Boolean) {
        _graphCombine.value = on
        prefs.edit().putBoolean("graphCombine", on).apply()
    }

    private val _graphSeconds = MutableStateFlow(prefs.getInt("graphSeconds", 30))
    val graphSeconds: StateFlow<Int> = _graphSeconds.asStateFlow()

    fun setGraphSeconds(s: Int) {
        _graphSeconds.value = s
        prefs.edit().putInt("graphSeconds", s).apply()
    }

    private val sound = AlarmSound(app, ::log)

    private val nextAlarmLog = HashMap<String, Long>()

    /** Runs on the polling thread for every sample. */
    private fun track(params: List<LoggerParam>, values: Map<String, Reading>) {
        val now = SystemClock.elapsedRealtime()
        val set = _alarms.value
        var beep = false
        var canBeep = false
        for (p in params) {
            val r = values[p.id] ?: continue
            val key = Redline.key(p.id, r.units)
            telemetry.add(key, now, if (r.error == null) r.value else Double.NaN)
            val a = set[key] ?: continue
            if (a.enabled && a.sound) canBeep = true
            if (telemetry.checkAlarm(key, now, a, r.value) && now >= (nextAlarmLog[key] ?: 0L)) {
                nextAlarmLog[key] = now + ALARM_LOG_MS
                log("Alarm: ${p.name} ${r.text} ${r.units} is ${if (a.above) "above" else "below"} ${a.threshold}")
            }
            if (a.sound && a.triggered(r.value)) beep = true
        }
        sound.update(canBeep)
        if (beep) sound.beep()
    }

    // ---- fast poll ----
    private val _fastPoll = MutableStateFlow(prefs.getBoolean("fastPoll", true))
    /** User setting: use SSM continuous reads when possible. */
    val fastPoll: StateFlow<Boolean> = _fastPoll.asStateFlow()

    private val _fastPollSupported = MutableStateFlow(false)
    /** The current connection can fast poll (K-line module with fastpoll="true"). */
    val fastPollSupported: StateFlow<Boolean> = _fastPollSupported.asStateFlow()

    private val _fastPollActive = MutableStateFlow(false)
    val fastPollActive: StateFlow<Boolean> = _fastPollActive.asStateFlow()

    // ---- profiles ----
    private val _profile = MutableStateFlow(prefs.getString("profile", null))
    /** Name of the profile last saved or loaded. */
    val profile: StateFlow<String?> = _profile.asStateFlow()

    private val _profileNote = MutableStateFlow<Pair<Boolean, String>?>(null)
    /** Outcome of the last save or load: whether it worked, and what to show. */
    val profileNote: StateFlow<Pair<Boolean, String>?> = _profileNote.asStateFlow()

    suspend fun profiles(): List<Pair<String, Uri>> =
        withContext(Dispatchers.IO) { runCatching { ProfileStore.list(app) }.getOrDefault(emptyList()) }

    private fun currentProfile(): Profile {
        val byId = _protocol.value?.params.orEmpty().associateBy { it.id }
        return Profile(
            mapOf(
                "linkKind" to _linkKind.value.name, "fastPoll" to "${_fastPoll.value}", "keepLog" to "${_keepLog.value}", "defogLog" to "${_defogLog.value}",
                "onlyEcu" to "${_onlyEcu.value}", "skin" to _skin.value.name, "dials" to "${_dials.value}", "night" to "${_night.value}", "bigGauges" to _bigGauges.value.joinToString(","),
                "graph" to "${_graph.value}", "graphCombine" to "${_graphCombine.value}", "graphSeconds" to "${_graphSeconds.value}", "car" to perf.selectedForProfile(),
            ) + rom.profileSettings(),
            _selected.value,
            _units.value.mapNotNull { (id, i) -> byId[id]?.conversions?.getOrNull(i)?.let { id to it.units } }.toMap(),
            _alarms.value, _redlines.value, _warnings.value, _scales.value, perf.carsForProfile(),
        )
    }

    fun saveProfile(name: String) {
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { ProfileStore.save(app, name, currentProfile()) }
                setProfile(saved)
                _profileNote.value = true to "Saved to Download/ZZubiRomer/profiles/$saved${Profile.EXTENSION}"
                log("Profile saved: $saved")
            } catch (e: Exception) {
                _profileNote.value = false to "Could not save the profile: ${e.message}"
                log("Could not save the profile: ${e.message}")
            }
        }
    }

    private fun setProfile(name: String) {
        _profile.value = name
        prefs.edit().putString("profile", name).apply()
    }

    fun loadProfile(uri: Uri, name: String? = null) {
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) { ProfileStore.read(app, uri) }
                if (_conn.value !is ConnState.Disconnected && _conn.value !is ConnState.Failed) {
                    throw IllegalStateException("Disconnect first.")
                }
                val missing = applyProfile(p)
                val title = name ?: displayName(uri).removeSuffix(Profile.EXTENSION)
                setProfile(title)
                _profileNote.value = true to "Loaded $title: ${_selected.value.size} parameters" +
                    if (missing > 0) ". $missing aren't in this logger definition and were left out." else "."
                log("Profile loaded: $title")
            } catch (e: Exception) {
                _profileNote.value = false to "Could not load the profile: ${e.message}"
                log("Could not load the profile: ${e.message}")
            }
        }
    }

    /** Replaces the settings with the profile's; returns how many parameters the definition lacks. */
    private fun applyProfile(p: Profile): Int {
        val edit = prefs.edit()
        val own = listOf(ALARM_PREFIX, REDLINE_PREFIX, WARN_PREFIX, SCALE_PREFIX, UNIT_PREFIX)
        prefs.all.keys.filter { k -> own.any { k.startsWith(it) } }.forEach { edit.remove(it) }
        p.alarms.forEach { (k, v) -> edit.putString(ALARM_PREFIX + k, v.encode()) }
        p.redlines.forEach { (k, v) -> edit.putFloat(REDLINE_PREFIX + k, v.toFloat()) }
        p.warnings.forEach { (k, v) -> edit.putBoolean(WARN_PREFIX + k, v) }
        p.scales.forEach { (k, v) -> edit.putString(SCALE_PREFIX + k, GaugeRange.encode(v)) }
        p.units.forEach { (k, v) -> edit.putString(UNIT_PREFIX + k, v) }
        edit.apply()
        telemetry.reset()
        _alarms.value = p.alarms
        _redlines.value = p.redlines
        _warnings.value = p.warnings
        _scales.value = p.scales

        val byId = _protocol.value?.params.orEmpty().associateBy { it.id }
        _units.value = p.units.mapNotNull { (id, name) ->
            byId[id]?.conversions?.indexOfFirst { it.units == name }?.takeIf { it > 0 }?.let { id to it }
        }.toMap()
        _selected.value = p.params.filter { it in byId }
        saveOrder()

        val s = p.settings
        fun flag(name: String, set: (Boolean) -> Unit) { s[name]?.toBooleanStrictOrNull()?.let(set) }
        runCatching { LinkKind.valueOf(s["linkKind"] ?: "") }.onSuccess { setLinkKind(it) }
        runCatching { Skin.valueOf(s["skin"] ?: "") }.onSuccess { setSkin(it) }
        flag("fastPoll") { setFastPoll(it) }
        flag("keepLog") { setKeepLog(it) }
        flag("defogLog") { setDefogLog(it) }
        rom.applyProfile(s)
        flag("onlyEcu") { setOnlyEcu(it) }
        flag("dials") { setDials(it) }
        flag("night") { setNight(it) }
        s["bigGauges"]?.let { setBigGauges(idSet(it)) }
        flag("graph") { setGraph(it) }
        flag("graphCombine") { setGraphCombine(it) }
        perf.loadFromProfile(p.cars, s["car"])
        s["graphSeconds"]?.toIntOrNull()?.takeIf { it in listOf(10, 30, 60, 120) }?.let { setGraphSeconds(it) }
        return p.params.count { it !in byId }
    }

    // ---- car switched off while recording ----
    private val _keepLog = MutableStateFlow(prefs.getBoolean("keepLog", false))
    /** Carry on in the same log when the car is switched back on, instead of saving it at once. */
    val keepLog: StateFlow<Boolean> = _keepLog.asStateFlow()

    fun setKeepLog(on: Boolean) {
        _keepLog.value = on
        prefs.edit().putBoolean("keepLog", on).apply()
    }

    // ---- rear defogger starts and stops the log, as in RomRaider ----
    private val _defogLog = MutableStateFlow(prefs.getBoolean("defogLog", false))
    val defogLog: StateFlow<Boolean> = _defogLog.asStateFlow()
    private val defogSwitch = DefoggerSwitch()

    fun setDefogLog(on: Boolean) {
        _defogLog.value = on
        defogSwitch.reset()
        prefs.edit().putBoolean("defogLog", on).apply()
        if (on && _conn.value is ConnState.Connected && DEFOGGER !in _supported.value.orEmpty()) {
            log("This ECU doesn't give the Rear Defogger Switch ($DEFOGGER), so it can't start the log")
        }
    }

    private val ignition = IgnitionWatch()
    @Volatile private var ignitionReset = false

    // ---- diagnostics ----
    private val _codes = MutableStateFlow<Job2<List<DtcStatus>>>(Job2.Idle)
    val codes: StateFlow<Job2<List<DtcStatus>>> = _codes.asStateFlow()

    private val _learning = MutableStateFlow<Job2<LearningResult>>(Job2.Idle)
    val learning: StateFlow<Job2<LearningResult>> = _learning.asStateFlow()

    /** When the shown results were read (and from which ECU); for the saved files. */
    private var codesRead = "" to Date()
    private var learningRead = Date()

    private val _saved = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Outcome of the last save, by section ("codes" or "learning"). */
    val saved: StateFlow<Map<String, String>> = _saved.asStateFlow()

    fun saveCodes() {
        val codes = (_codes.value as? Job2.Done)?.value ?: return
        val (ecuId, at) = codesRead
        saveReport("codes") {
            val name = "zzubiromerDTC_${fileStamp(at)}.csv"
            SaveReport.save(app, name, "text/csv") { it.write(Reports.codesCsv(codes, ecuId, readable(at)).toByteArray()) }
            name
        }
    }

    /** Saves the picture desktop RomRaider saves, and the same values as a CSV. */
    fun saveLearning() {
        val r = (_learning.value as? Job2.Done)?.value ?: return
        val at = learningRead
        saveReport("learning") {
            val name = "zzubiromerLTV_${fileStamp(at)}"
            SaveReport.save(app, "$name.csv", "text/csv") { it.write(Reports.learningCsv(r, readable(at)).toByteArray()) }
            SaveReport.save(app, "$name.png", "image/png") {
                check(SaveReport.learningImage(r, readable(at)).compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not write the picture" }
            }
            "$name.png and .csv"
        }
    }

    private fun saveReport(section: String, save: () -> String) {
        scope.launch {
            val text = try {
                "Saved to Download/ZZubiRomer: " + withContext(Dispatchers.IO) { save() }
            } catch (e: Exception) {
                "Could not save: ${e.message}"
            }
            log(text)
            _saved.update { it + (section to text) }
        }
    }

    private fun fileStamp(d: Date) = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(d)
    private fun readable(d: Date) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(d)

    private val _ecuDefName = MutableStateFlow(ecuDefLabel())
    val ecuDefName: StateFlow<String> = _ecuDefName.asStateFlow()

    private var session: LoggerSession? = null
    /** Set while connected over CAN and K-line together; [session] is then its CAN half. */
    @Volatile private var dual: DualSession? = null

    private val _kRate = MutableStateFlow(0.0)
    /** K-line samples per second in CAN + K-line mode, else 0. */
    val kRate: StateFlow<Double> = _kRate.asStateFlow()
    private var pollJob: Job? = null
    private val writerLock = Any()
    @Volatile private var writer: CsvLogWriter? = null
    private var writerIds: List<String> = emptyList()
    private var romDefCache: Pair<String, EcuRomDefinition?>? = null
    @Volatile private var pauseUntil = 0L
    private var connectedKind: LinkKind? = null
    private var connectedModule: ModuleDef? = null

    init {
        scope.launch { loadDefinition() }
    }

    fun log(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        _console.update { (it + "$ts  $msg").takeLast(200) }
    }

    // ---- definition -----------------------------------------------------------------

    private suspend fun loadDefinition() {
        val saved = prefs.getString("defUri", null)?.let(Uri::parse)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (saved != null) {
                    val def = app.contentResolver.openInputStream(saved)!!.use { LoggerDefinitionParser.parse(it) }
                    def to displayName(saved)
                } else {
                    val def = app.assets.open(BUILT_IN_DEFINITION).use { LoggerDefinitionParser.parse(it) }
                    def to "Default ($BUILT_IN_DEFINITION)"
                }
            }
        }
        result.onSuccess { (def, name) -> applyDefinition(def, name) }
            .onFailure {
                log("Could not load definition: ${it.message}. Falling back to the default definition.")
                prefs.edit().remove("defUri").apply()
                if (saved != null) loadDefinition()
            }
    }

    private fun applyDefinition(def: LoggerDefinition, name: String) {
        val ssm = def.protocol("SSM")
        if (ssm == null) {
            log("Definition has no SSM protocol section")
            return
        }
        _protocol.value = ssm.copy(params = ssm.params + ExternalPlugins.sensors)
        _definitionName.value = name + (def.version?.let { " (v$it)" } ?: "")
        val ids = ssm.params.map { it.id }.toSet() + ExternalPlugins.sensors.map { it.id }
        _selected.update { sel -> sel.filter { it in ids } }
        // Units are saved by name, as their position may differ in another definition.
        val named = prefs.all.filterKeys { it.startsWith(UNIT_PREFIX) }
        _units.value = (ssm.params + ExternalPlugins.sensors).mapNotNull { q ->
            val name = named[UNIT_PREFIX + q.id] as? String ?: return@mapNotNull null
            q.conversions.indexOfFirst { it.units == name }.takeIf { it > 0 }?.let { q.id to it }
        }.toMap()
        log("Loaded definition: ${ssm.params.size} SSM parameters, ${ssm.dtcs.size} trouble codes")
    }

    fun importDefinition(uri: Uri) {
        persist(uri)
        prefs.edit().putString("defUri", uri.toString()).apply()
        scope.launch { loadDefinition() }
    }

    /** The RomRaider logger definition bundled with the app (the default). */
    fun useBuiltInDefinition() {
        prefs.edit().remove("defUri").apply()
        scope.launch { loadDefinition() }
    }

    private fun persist(uri: Uri) {
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun displayName(uri: Uri): String {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment ?: uri.toString()
    }

    // ---- ECU definition (for learning-table axes) ----------------------------------

    private fun ecuDefLabel(): String {
        val uri = prefs.getString("ecuDefUri", null)
            ?: return "Default"
        return runCatching { displayName(Uri.parse(uri)) }.getOrDefault(uri)
    }

    fun importEcuDefinition(uri: Uri) {
        persist(uri)
        prefs.edit().putString("ecuDefUri", uri.toString()).apply()
        romDefCache = null
        _ecuDefName.value = ecuDefLabel()
        log("ECU definition set: ${_ecuDefName.value}")
    }

    /** Go back to the ECU definition bundled with the app. */
    fun useBuiltInEcuDefinition() {
        prefs.edit().remove("ecuDefUri").apply()
        romDefCache = null
        _ecuDefName.value = ecuDefLabel()
        log("ECU definition set: ${_ecuDefName.value}")
    }

    /** The ROM definition for [ecuId]: from the imported file, or else the default combined file. */
    private fun loadRomDef(ecuId: String): EcuRomDefinition? {
        val uri = prefs.getString("ecuDefUri", null)
        val key = "${uri ?: "builtin"}|$ecuId"
        romDefCache?.let { (k, v) -> if (k == key) return v }
        fun parseAsset(name: String) = app.assets.open(name).use {
            EcuDefinitionParser.parse(it, ecuId, LearningReader.ALL_TABLE_NAMES)
        }
        val def = if (uri != null) {
            try {
                app.contentResolver.openInputStream(Uri.parse(uri))!!.use {
                    EcuDefinitionParser.parse(it, ecuId, LearningReader.ALL_TABLE_NAMES)
                }
            } catch (e: Exception) {
                log("Could not read the imported ECU definition (${e.message}). Going back to the default one.")
                useBuiltInEcuDefinition()
                return loadRomDef(ecuId)
            }
        } else {
            parseAsset(BUILT_IN_ECU_DEFS)
        }
        romDefCache = key to def
        return def
    }

    // ---- selection ------------------------------------------------------------------

    fun setLinkKind(kind: LinkKind) {
        _linkKind.value = kind
        prefs.edit().putString("linkKind", kind.name).apply()
    }

    fun setFastPoll(on: Boolean) {
        _fastPoll.value = on
        prefs.edit().putBoolean("fastPoll", on).apply()
        log(if (on) "Fast poll on" else "Fast poll off")
    }

    fun toggle(id: String) {
        if (_recording.value != null) return // columns are fixed while recording
        _selected.update { if (id in it) it - id else it + id }
        saveOrder()
    }

    private fun saveOrder() {
        prefs.edit().putString("order", _selected.value.joinToString(",")).remove("selected").apply()
    }

    /** Moves a gauge to another's place on the dashboard; [saveOrder] follows when it's let go. */
    fun moveGauge(id: String, target: String) = _selected.update { movedTo(it, id, target) }

    fun gaugesMoved() = saveOrder()

    fun clearSelection() {
        if (_recording.value != null) return
        _selected.value = emptyList()
        saveOrder()
    }

    fun cycleUnits(param: LoggerParam) {
        if (param.conversions.size < 2) return
        val i = ((_units.value[param.id] ?: 0) + 1) % param.conversions.size
        _units.update { it + (param.id to i) }
        prefs.edit().putString(UNIT_PREFIX + param.id, param.conversions[i].units).apply()
    }

    // ---- connection -----------------------------------------------------------------

    fun connect() {
        if (loggerActive) return
        if (flash.running.value) { log("A flash is running: the logger can't use the cable until it ends"); return }
        val protocol = _protocol.value ?: run { log("No definition loaded"); return }
        val kind = _linkKind.value
        connecting = scope.launch {
            if (can.active) {
                _conn.value = ConnState.Connecting("Disconnecting CAN bus listening…")
                toast("Disconnecting CAN bus listening…")
                can.stopAndWait()
            }
            _conn.value = ConnState.Connecting("Opening ${kind.label}…")
            try {
                val o = open(kind, protocol)
                val s = o.session
                val d = o.dual
                val init = o.ecu
                val module = o.module
                val transportLabel = if (d?.k != null) "OpenPort 2.0 CAN + K-line" else o.description
                val listed = d?.supportedParams(protocol.params) ?: s.supportedParams()
                val refused = prefs.getStringSet(scanKey(init.ecuId, kind), null).orEmpty().toSet()
                val supported = s.withoutRefused(listed, refused)
                session = s
                dual = d
                connectedKind = kind
                connectedModule = module
                supportedParams = supported
                publishSupported(init.ecuId, supported)
                _scan.value = Job2.Idle
                scanRefused = emptySet()
                if (listed.size != supported.size) log("Hiding ${listed.size - supported.size} parameters an earlier scan couldn't read")
                _fastPollSupported.value = o.fastPoll
                _codes.value = Job2.Idle
                _learning.value = Job2.Idle
                log("ECU id ${init.ecuId}: ${supported.size} of ${protocol.params.count { it !is LoggerParam.External }} parameters supported")
                if (_fastPollSupported.value) log("Fast poll available")
                _conn.value = ConnState.Connected(init.ecuId, transportLabel)
                telemetry.clear()
                if (!LoggerService.start(app, usb = true)) log("Android refused background logging: open ZZubiRomer on the phone and connect again there")
                external.start(scope)
                defogSwitch.reset()
                if (_defogLog.value) log(
                    if (supported.any { it.id == DEFOGGER }) "Rear defogger controls the log: switch it on to record, off to save"
                    else "This ECU doesn't give the Rear Defogger Switch ($DEFOGGER), so it can't start the log"
                )
                startPolling(s)
            } catch (e: Exception) {
                log("Connect failed: ${e.message}")
                session = null
                dual = null
                _conn.value = ConnState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private class Opened(
        val session: LoggerSession, val dual: DualSession?, val ecu: EcuInit,
        val module: ModuleDef, val description: String, val fastPoll: Boolean,
    )

    /** Opens the cable and the ECU; closes them again if anything fails. */
    private suspend fun open(kind: LinkKind, protocol: ProtocolDef, quiet: Boolean = false): Opened {
            var link: EcuLink? = null
            var opening: DualSession? = null
            try {
                val transportId = if (kind.isKLine) "iso9141" else "iso15765"
                val module = pickModule(protocol, transportId)
                if (!quiet) log("Using module $module")
                val ssm: SsmProtocol = if (kind.isKLine) SsmKLine(module) else SsmCan(module)
                val op = if (kind == LinkKind.SERIAL_KLINE) null else openCable(showProgress = !quiet)
                val l = if (op == null) openKLineCable(module, reopening = quiet) else makeLink(op, kind, module)
                link = l
                if (!quiet) _conn.value = ConnState.Connecting("Initialising ECU…")
                val s = LoggerSession(l, ssm, protocol)
                val kModule = pickModule(protocol, "iso9141")
                val d = if (kind == LinkKind.OPENPORT_DUAL) {
                    if (!quiet) log("K-line module $kModule")
                    // What an earlier CAN-only scan of the last ECU couldn't read goes over K-line.
                    val canRefused = _known.value?.first
                        ?.let { prefs.getStringSet(scanKey(it, LinkKind.OPENPORT_CAN), null) }.orEmpty().toSet()
                    DualSession(
                        s, LoggerSession(OpenPort2KLineLink(op!!, kModule), SsmKLine(kModule), protocol),
                        canRefused,
                        kModule.fastPoll, ::log,
                    )
                } else null
                opening = d
                val init = withContext(Dispatchers.IO) { d?.connect() ?: s.connect() }
                op?.openNote?.let(::log)
                val fast = if (d != null) d.k != null && kModule.fastPoll else s.fastPollAvailable && module.fastPoll
                return Opened(s, d, init, module, l.description, fast)
            } catch (e: Exception) {
                withContext(Dispatchers.IO + NonCancellable) { runCatching { opening?.close() ?: link?.close() } }
                throw e
            }
    }

    private fun pickModule(protocol: ProtocolDef, transportId: String): ModuleDef {
        val modules = protocol.transport(transportId)?.modules.orEmpty()
        return modules.firstOrNull { it.id.equals("ecu", ignoreCase = true) } ?: modules.firstOrNull()
            ?: if (transportId == "iso15765") {
                ModuleDef("ecu", "Engine Control Unit", byteArrayOf(0, 0, 0x07, 0xE8.toByte()), byteArrayOf(0, 0, 0x07, 0xE0.toByte()))
            } else {
                ModuleDef("ecu", "Engine Control Unit", byteArrayOf(0x10), byteArrayOf(0xF0.toByte()), fastPoll = true)
            }
    }

    private suspend fun openCable(showProgress: Boolean = true): OpenPort2 {
        val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = UsbBulkIo.findOpenPort(usb)
            ?: throw IllegalStateException(
                "No OpenPort 2.0 found. Plug it in with a USB OTG adapter (and remove its SD card)." +
                    runCatching { UsbSerial.adapters(app) }.getOrDefault(emptyList()).firstOrNull()
                        ?.let { " ${it.label} is plugged in: if that's a K-line cable, choose K-line cable (VAG KKL 409.1)." }.orEmpty(),
            )
        if (showProgress) _conn.value = ConnState.Connecting("Waiting for USB permission…")
        if (!UsbBulkIo.requestPermission(app, usb, device)) throw UsbDenied()
        return OpenPort2(withContext(Dispatchers.IO) { UsbBulkIo.open(usb, device) })
    }

    private val _kLineAdapter = MutableStateFlow(prefs.getString("kLineAdapter", null))
    /** The adapter chosen as the K-line cable (its USB id); null means the app picks. */
    val kLineAdapter: StateFlow<String?> = _kLineAdapter.asStateFlow()

    fun setKLineAdapter(id: String?) {
        _kLineAdapter.value = id
        prefs.edit().apply { if (id == null) remove("kLineAdapter") else putString("kLineAdapter", id) }.apply()
    }

    /** The USB id of the K-line cable in use. */
    @Volatile private var openKLineId: String? = null

    /** Which of the adapters plugged in is the K-line cable; null if this connection doesn't use one. */
    private fun kLineCable(all: List<SerialAdapter>): SerialAdapter? =
        if (_linkKind.value != LinkKind.SERIAL_KLINE || !loggerActive) null
        else SerialKLineLink.pick(all, _kLineAdapter.value, external.givenAdapters(), openKLineId)

    private suspend fun openKLineCable(module: ModuleDef, reopening: Boolean): EcuLink {
        val all = UsbSerial.adapters(app)
        val adapter = SerialKLineLink.pick(all, _kLineAdapter.value, external.givenAdapters(), if (reopening) openKLineId else null)
            ?: throw IllegalStateException(
                if (all.isEmpty()) "No K-line cable found. Plug it in with a USB OTG adapter."
                else "K-line cable not found. Plugged in: ${all.joinToString { it.label }}. Choose the right one under K-line cable."
            )
        if (!reopening) {
            _conn.value = ConnState.Connecting("Opening ${adapter.label}…")
            log("K-line cable: ${adapter.label}")
        }
        val io = withContext(Dispatchers.IO) { adapter.open(SerialKLineLink.BAUD, true) }
        openKLineId = adapter.id
        return SerialKLineLink(io, module, adapter.label)
    }

    private fun makeLink(op: OpenPort2, kind: LinkKind, module: ModuleDef): EcuLink =
        if (kind == LinkKind.OPENPORT_KLINE) OpenPort2KLineLink(op, module) else OpenPort2CanLink(op, module)

    private suspend fun createLink(kind: LinkKind, module: ModuleDef, showProgress: Boolean = true): EcuLink =
        makeLink(openCable(showProgress), kind, module)

    private fun startPolling(first: LoggerSession) {
        pollJob = scope.launch(Dispatchers.IO) {
            var s = first
            var failures = 0
            val reported = HashSet<String>()
            var hinted = false
            var lastTick = System.nanoTime()
            // The screen gets 20 updates a second, which is plenty to look at and keeps the phone cooler.
            // Recording, alarms, MIN/MAX, graphs and timed runs still use every reading.
            val screen = Pace(SCREEN_MS)
            var speed = 0.0
            while (isActive) {
                val protocol = _protocol.value ?: break
                val byId = protocol.params.associateBy { it.id }
                val sup = _supported.value.orEmpty()
                val picked = _selected.value.filter { it in sup }.mapNotNull { byId[it] }
                val outside = picked.filterIsInstance<LoggerParam.External>()
                val chosen = picked.filter { it !is LoggerParam.External }
                    .ifEmpty { if (deckWatching && VEHICLE_SPEED in sup) listOfNotNull(byId[VEHICLE_SPEED]) else emptyList() }
                // While a timer or dyno run is armed, only what it needs is read (unless recording),
                // so it comes as often as possible.
                val perfParams = perf.needs().filter { it in sup }.mapNotNull { byId[it] }
                val params = if (perfParams.isNotEmpty() && writer == null) perfParams else chosen
                if (scanning || System.currentTimeMillis() < pauseUntil) {
                    // ECU restarting after a reset: don't count its silence as errors.
                    delay(200)
                    lastTick = System.nanoTime()
                    continue
                }
                if (params.isEmpty()) {
                    s.stopFastPoll()
                    _fastPollActive.value = false
                    if (outside.isEmpty()) {
                        sound.update(wanted = false)
                        _rate.value = 0.0
                        delay(200)
                    } else {
                        // Only external sensors: they're shown and logged 20 times a second.
                        val ext = external.readings(outside) { _units.value[it] ?: 0 }
                        track(outside, ext)
                        _readings.value = ext
                        synchronized(writerLock) {
                            writer?.let { w -> w.write(writerIds, ext); _recording.value = Recording(w.fileName, w.rows) }
                        }
                        _rate.value = 0.0
                        delay(50)
                    }
                    lastTick = System.nanoTime()
                    continue
                }
                try {
                    val unitMap = _units.value
                    val fast = _fastPoll.value && _fastPollSupported.value
                    val d = dual
                    val units: (String) -> Int = { unitMap[it] ?: 0 }
                    // While recording, also read what tells whether the car is on.
                    val watchIds = (if (writer == null) emptyList() else IGNITION_IDS) +
                        (if (_defogLog.value) listOf(DEFOGGER) else emptyList())
                    fun readable(ids: List<String>) = ids.filter { it in sup }.mapNotNull { byId[it] }
                        .filter { d?.viaK(it) != true && (d == null || it.id !in d.rejectedParams) }
                    fun fits(p: List<LoggerParam>) = s.fitsWith(if (d == null) params else params.filterNot(d::viaK), p)
                    val forLog = readable(watchIds).takeIf(::fits).orEmpty()
                    val forDeck = if (deckWatching) readable(DECK_IDS) else emptyList()
                    // If the deck's two would need a request of their own, they're read once a second.
                    val watch = if (fits(forLog + forDeck) || SystemClock.elapsedRealtime() - deckReadAt >= 1000) (forLog + forDeck).distinct() else forLog
                    val extra = (watch + perfParams.filter { d?.viaK(it) != true }).distinct().filter { it !in params }
                    val all = when {
                        extra.isEmpty() -> d?.poll(params, fast, units) ?: s.poll(params, fast, units)
                        d == null -> s.poll(params + extra, fast, units)
                        // With nothing else on CAN, K-line keeps setting the pace.
                        params.all(d::viaK) -> d.poll(params, fast, units) + d.can.poll(extra, false, units)
                        else -> d.poll(params + extra, fast, units)
                    }
                    val show = screen.due(SystemClock.elapsedRealtime())
                    if (deckWatching) all[VEHICLE_SPEED]?.takeIf { it.error == null }?.let {
                        deckReadAt = SystemClock.elapsedRealtime()
                        parkedWatch.update(deckReadAt, it.value)
                        deckRpm = all[ENGINE_SPEED]?.value ?: Double.NaN
                    }
                    val values = all - extra.map { it.id }.toSet() + external.readings(outside, units)
                    _fastPollActive.value = d?.fastPollActive ?: s.fastPollActive
                    if (show) _kRate.value = d?.kRate ?: 0.0
                    val rejectedNow = d?.rejectedParams ?: s.rejectedParams
                    // A scan logs its own refusals; only report ones found while logging.
                    reported.addAll(scanRefused)
                    val fresh = rejectedNow - reported
                    if (fresh.isNotEmpty()) {
                        val names = fresh.map { id -> byId[id]?.name ?: id }
                        reported.addAll(rejectedNow)
                        log("ECU refuses to read: ${names.joinToString()}. Shown as N/A. ${s.lastRefusal.orEmpty()}")
                        if (!hinted && connectedKind == LinkKind.OPENPORT_CAN && fresh.any { byId[it] is LoggerParam.Extended }) {
                            hinted = true
                            log("This ECU refuses Extended parameters over CAN: connect with K-line to log them.")
                        }
                    }
                    failures = 0
                    if (ignitionReset) { ignitionReset = false; ignition.reset() }
                    if (writer != null) when (
                        ignition.update(
                            SystemClock.elapsedRealtime(),
                            all[ENGINE_SPEED]?.value?.takeUnless { it.isNaN() },
                            all[IGNITION_SWITCH]?.takeUnless { it.value.isNaN() }?.let { it.value != 0.0 },
                        )
                    ) {
                        IgnitionWatch.Event.OFF -> if (_keepLog.value) log("Car switched off: log paused") else {
                            log("Car switched off: saving the log")
                            stopRecording()
                        }
                        IgnitionWatch.Event.ON -> log("Car switched on: log continues")
                        null -> Unit
                    }
                    // The setting was turned off while the log was paused.
                    if (ignition.off && writer != null && !_keepLog.value) stopRecording()
                    if (_defogLog.value) {
                        val on = all[DEFOGGER]?.value?.takeUnless { it.isNaN() }?.let { it != 0.0 }
                        when (defogSwitch.update(on)) {
                            true -> if (writer == null) { log("Rear defogger on: recording"); startRecording() }
                            false -> if (writer != null) { log("Rear defogger off: saving the log"); stopRecording() }
                            null -> Unit
                        }
                    }
                    if (perfParams.isNotEmpty()) {
                        // A wideband plugin chosen for the dyno's A/F ratio, read in gasoline AFR.
                        val wb = perf.externalNeeded()
                        perf.feed(if (wb == null) all else all + external.readings(listOf(wb)) { PerfController.afrUnit(wb) })
                    }
                    track(params + outside, values)
                    if (show) _readings.value = values
                    synchronized(writerLock) {
                        writer?.takeUnless { ignition.off && !ignitionReset }?.let { w ->
                            w.write(writerIds, values)
                            if (show) _recording.value = Recording(w.fileName, w.rows)
                        }
                    }
                    val now = System.nanoTime()
                    val hz = 1e9 / (now - lastTick).coerceAtLeast(1)
                    lastTick = now
                    speed = if (speed == 0.0) hz else speed * 0.8 + hz * 0.2
                    if (show) _rate.value = speed
                } catch (e: Exception) {
                    if (!isActive || e is CancellationException) break
                    failures++
                    log("Poll error ($failures): ${e.message}")
                    if ((e is CableException || failures >= 5) && writer != null && _keepLog.value) {
                        s = waitForCar(s, broken = e is CableException) ?: break
                        failures = 0
                        lastTick = System.nanoTime()
                        continue
                    }
                    if (e is CableException || failures >= 5) {
                        withContext(Dispatchers.Main) { disconnect(if (ignition.off) "The car is off. The log was saved." else if (e is CableException) e.message else "Too many errors: ${e.message}") }
                        break
                    }
                    delay(200)
                    lastTick = System.nanoTime()
                }
            }
        }
    }

    /**
     * The car has gone quiet while recording: keeps the file open and tries until it answers.
     * The open connection is kept, and only reopened if the cable itself fails ([broken]).
     * Returns the session to carry on with, or null if it gave up (and disconnected).
     */
    private suspend fun waitForCar(current: LoggerSession, broken: Boolean): LoggerSession? {
        val was = _conn.value
        val ecuId = current.ecuInit?.ecuId
        val protocol = _protocol.value
        val kind = connectedKind
        suspend fun giveUp(why: String): LoggerSession? {
            withContext(Dispatchers.Main) { disconnect(why) }
            return null
        }
        if (protocol == null || kind == null) return giveUp("Connection lost. The log was saved.")
        _conn.value = ConnState.Waiting("Log paused. It carries on in the same file when the ignition is back on.")
        log("The car isn't answering: log kept open, waiting for the ignition")
        _readings.value = emptyMap()
        _rate.value = 0.0
        _kRate.value = 0.0
        sound.update(wanted = false)
        val end = SystemClock.elapsedRealtime() + KEEP_LOG_MS
        var reopen = broken
        var lastError = ""
        while (true) {
            delay(if (reopen) 3000 else 1000)
            if (writer == null) return giveUp("The log was saved while the car was off.")
            if (!_keepLog.value) return giveUp("The car is off. The log was saved.")
            if (SystemClock.elapsedRealtime() > end) return giveUp("The car was off for an hour. The log was saved.")
            try {
                val next = if (!reopen) {
                    current.ping()
                    current
                } else {
                    val oldDual = dual
                    val old = session
                    dual = null
                    session = null
                    runCatching { oldDual?.close() ?: old?.close() }
                    val o = withContext(NonCancellable) { open(kind, protocol, quiet = true) }
                    // From here disconnect() can see and close it.
                    dual = o.dual
                    session = o.session
                    currentCoroutineContext().ensureActive()
                    if (o.ecu.ecuId != ecuId) return giveUp("A different ECU answered (${o.ecu.ecuId}). The log was saved.")
                    _fastPollSupported.value = o.fastPoll
                    o.session
                }
                ignition.reset()
                _conn.value = was
                log("The car is answering again: log continues" + if (reopen) " (cable reopened)" else "")
                return next
            } catch (e: CancellationException) {
                throw e
            } catch (e: UsbDenied) {
                return giveUp("USB permission denied. The log was saved.")
            } catch (e: Exception) {
                if (e is CableException) reopen = true
                val m = e.message.orEmpty()
                if (reopen && m != lastError) log("Still waiting: $m")
                lastError = m
            }
        }
    }

    /** The job ends once the recording is saved and the cable is closed. */
    fun disconnect(reason: String? = null): Job {
        perf.cancel(quiet = true)
        external.stop()
        val job = pollJob
        val s = session
        pollJob = null
        val d = dual
        session = null
        supportedParams = emptyList()
        return scope.launch {
            withContext(NonCancellable) {
                stopRecording()
                job?.cancelAndJoin()
                withContext(Dispatchers.IO) {
                    runCatching { d?.close() ?: s?.close() }
                    // Opened while waiting for the car, after the lines above were read.
                    val s2 = session
                    val d2 = dual
                    if (s2 != null && s2 !== s) runCatching { d2?.close() ?: s2.close() }
                }
                session = null
            }
            dual = null
            sound.update(wanted = false)
            _kRate.value = 0.0
            _supported.value = null
            if (_scan.value !is Job2.Busy) _scan.value = Job2.Idle
            _readings.value = emptyMap()
            _rate.value = 0.0
            _fastPollSupported.value = false
            _fastPollActive.value = false
            _conn.value = if (reason != null) ConnState.Failed(reason) else ConnState.Disconnected
            LoggerService.stop(app)
            log(reason?.let { "Disconnected: $it" } ?: "Disconnected")
        }
    }

    // ---- parameter scan ---------------------------------------------------------------

    private fun listedKey(ecuId: String, kind: LinkKind) = "listed_${ecuId}_${kind.name}"

    private fun scanKey(ecuId: String, kind: LinkKind) = "refused_${ecuId}_${kind.name}"

    private fun publishSupported(ecuId: String, params: List<LoggerParam>) {
        val ids = params.map { it.id }.toSet()
        supportedParams = params
        _supported.value = ids + EXTERNAL_IDS
        // While offline, list what any kind of connection could read on this ECU: a CAN
        // connection must not hide the Extended ones. (Not if K-line failed to open this time.)
        val kind = connectedKind
        if (kind != null && !(kind == LinkKind.OPENPORT_DUAL && dual?.k == null)) {
            prefs.edit().putStringSet(listedKey(ecuId, kind), ids).apply()
        }
        val all = ids + LinkKind.entries.flatMap { prefs.getStringSet(listedKey(ecuId, it), null).orEmpty() }
        _known.value = ecuId to (all + EXTERNAL_IDS)
        prefs.edit().putString("lastEcu", ecuId).putStringSet("lastSupported", all).apply()
    }

    /** Reads every parameter listed for this ECU and hides the ones it won't answer. */
    fun scanParameters() {
        val s = session ?: return
        val ecuId = s.ecuInit?.ecuId ?: return
        val kind = connectedKind ?: return
        if (scanning || _learning.value is Job2.Busy || _codes.value is Job2.Busy) return
        if (_recording.value != null) { _scan.value = Job2.Failed("Stop recording before scanning."); return }
        val d = dual
        val listed = d?.supportedParams(_protocol.value?.params.orEmpty()) ?: s.supportedParams()
        scanning = true
        scope.launch {
            _scan.value = Job2.Busy("Scanning…")
            _scan.value = try {
                val refused = withContext(Dispatchers.IO) {
                    val step: (Int, Int) -> Unit = { done, total -> _scan.value = Job2.Busy("Scanning $done of $total…") }
                    d?.scan(listed, { session !== s }, step) ?: s.scan(listed, { session !== s }, step)
                }
                scanRefused = refused
                val kept = s.withoutRefused(listed, refused)
                prefs.edit().putStringSet(scanKey(ecuId, kind), refused).apply()
                if (session === s) publishSupported(ecuId, kept)
                val byId = listed.associateBy { it.id }
                val ext = listed.count { it is LoggerParam.Extended }
                val extRefused = refused.count { byId[it] is LoggerParam.Extended }
                log("Scan over ${kind.label}: ${kept.size} of ${listed.size} parameters work; Extended ${ext - extRefused} of $ext")
                if (refused.isNotEmpty()) {
                    log("Not readable: ${refused.joinToString { byId[it]?.name ?: it }}. ${s.lastRefusal.orEmpty()}")
                }
                val hint = if (extRefused > 0 && kind == LinkKind.OPENPORT_CAN) " Extended ones need K-line." else ""
                Job2.Done("${kept.size} of ${listed.size} parameters work.$hint")
            } catch (e: Exception) {
                log("Scan stopped: ${e.message}")
                Job2.Failed("Scan stopped, nothing changed: ${e.message}")
            } finally {
                scanning = false
            }
        }
    }

    // ---- trouble codes --------------------------------------------------------------

    fun readTroubleCodes() {
        val s = session ?: return
        val dtcs = _protocol.value?.dtcs.orEmpty()
        if (dtcs.isEmpty()) {
            _codes.value = Job2.Failed("The logger definition has no trouble codes (dtcodes section).")
            return
        }
        if (_codes.value is Job2.Busy) return
        scope.launch {
            _codes.value = Job2.Busy("Reading ${dtcs.size} trouble codes…")
            _codes.value = try {
                val set = withContext(Dispatchers.IO) { s.readTroubleCodes(dtcs) }
                log("Trouble codes: ${if (set.isEmpty()) "none set" else set.joinToString { it.dtc.name.substringBefore(' ') }}")
                codesRead = s.ecuInit?.ecuId.orEmpty() to Date()
                _saved.update { it - "codes" }
                Job2.Done(set)
            } catch (e: Exception) {
                log("Reading trouble codes failed: ${e.message}")
                Job2.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** ECU reset: clears trouble codes and learned values, then reads the codes again. */
    fun clearTroubleCodes() {
        val s = session ?: return
        if (_codes.value is Job2.Busy || scanning) return
        scope.launch {
            _codes.value = Job2.Busy("Resetting the ECU…")
            try {
                val d = dual
                withContext(Dispatchers.IO) { d?.pausingK { s.resetEcu() } ?: s.resetEcu() }
                log("ECU reset sent: trouble codes and learned values cleared")
                _learning.value = Job2.Idle
                // The ECU restarts after a reset: give it a few seconds before talking again.
                pauseUntil = System.currentTimeMillis() + RESET_PAUSE_MS
                _codes.value = Job2.Busy("Waiting for the ECU to restart…")
                delay(RESET_PAUSE_MS)
                _codes.value = Job2.Idle
                readTroubleCodes()
            } catch (e: Exception) {
                log("ECU reset failed: ${e.message}")
                _codes.value = Job2.Failed("ECU reset failed: ${e.message}")
            }
        }
    }

    // ---- learning values ------------------------------------------------------------

    fun readLearning() {
        val s = session ?: return
        val ecuId = s.ecuInit?.ecuId ?: return
        if (_learning.value is Job2.Busy || scanning) return
        val supported = supportedParams
        scope.launch {
            _learning.value = Job2.Busy("Reading the ECU definition…")
            _learning.value = try {
                val romDef = withContext(Dispatchers.IO) { loadRomDef(ecuId) }
                if (romDef == null) log("ECU id $ecuId isn't in the ECU definition file")
                else log("ECU definition: ${romDef.calId} ${romDef.description}")
                val unitMap = _units.value
                val k = dual?.k
                val result = if (connectedKind == LinkKind.OPENPORT_DUAL) {
                    // K-line is already open next to CAN, so no switching is needed.
                    if (k == null) throw IllegalStateException("K-line isn't open. Connect with K-line or CAN instead.")
                    _learning.value = Job2.Busy("Reading learned values over K-line…")
                    withContext(Dispatchers.IO) {
                        dual!!.pausingK { LearningReader(k, k.supportedParams(), romDef) { unitMap[it] ?: 0 }.read() }
                    }
                } else if (connectedKind == LinkKind.OPENPORT_CAN) {
                    readLearningOverKLine(s, romDef) { unitMap[it] ?: 0 }
                } else {
                    _learning.value = Job2.Busy("Reading learned values…")
                    withContext(Dispatchers.IO) {
                        LearningReader(s, supported, romDef) { unitMap[it] ?: 0 }.read()
                    }
                }
                log("Learning values read")
                learningRead = Date()
                _saved.update { it - "learning" }
                Job2.Done(result)
            } catch (e: Exception) {
                log("Reading learning values failed: ${e.message}")
                Job2.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    companion object {
        const val BUILT_IN_DEFINITION = "logger_STD_EN_v370.xml"

        /** The external sensors' ids: always in the list, whatever the ECU. */
        private val EXTERNAL_IDS: Set<String> by lazy { ExternalPlugins.sensors.map { it.id }.toSet() }
        /** ecu_defs.xml + RR_AZ1N100M.xml + adm-2011_WRX_ecu_defs-REV1.xml merged into one. */
        const val BUILT_IN_ECU_DEFS = "ecu_defs_combined.xml"
        const val RESET_PAUSE_MS = 4000L
        private const val REDLINE_PREFIX = "redline_"
        private const val UNIT_PREFIX = "unit_"
        private const val SCALE_PREFIX = "scale_"
        private const val WARN_PREFIX = "warn_"
        private const val ALARM_PREFIX = "alarm_"
        private const val ALARM_LOG_MS = 10_000L
        /** How long the log is kept open with the car off. */
        private const val KEEP_LOG_MS = 60 * 60 * 1000L

        /** How often the screen is given new readings. */
        private const val SCREEN_MS = 50L
        private const val ENGINE_SPEED = "P8"
        private const val VEHICLE_SPEED = PerfController.SPEED
        private val DECK_IDS = listOf(VEHICLE_SPEED, ENGINE_SPEED)
        private const val IGNITION_SWITCH = "S7"
        private val IGNITION_IDS = listOf(ENGINE_SPEED, IGNITION_SWITCH)
        /** RomRaider's logger-control switch. */
        private const val DEFOGGER = "S20"
    }

    /**
     * RomRaider reads learning values over K-line even when logging over CAN (the CAN side
     * rejects some of the reads). Do the same: close the CAN channel, read over K-line on
     * the same cable, then reopen CAN and carry on polling.
     */
    private suspend fun readLearningOverKLine(
        canSession: LoggerSession,
        romDef: EcuRomDefinition?,
        units: (String) -> Int,
    ): LearningResult {
        if (_recording.value != null) throw IllegalStateException("Stop recording first: on CAN the app briefly switches to K-line to read learning values.")
        val protocol = _protocol.value ?: throw IllegalStateException("No definition loaded")
        val canModule = connectedModule ?: throw IllegalStateException("Not connected")

        // Pause CAN.
        _learning.value = Job2.Busy("Switching to K-line (as RomRaider does)…")
        pollJob?.cancelAndJoin()
        pollJob = null
        session = null
        withContext(Dispatchers.IO) { runCatching { canSession.close() } }
        delay(500) // let the cable settle after closing before it's opened again

        try {
            val kModule = pickModule(protocol, "iso9141")
            val kLink = createLink(LinkKind.OPENPORT_KLINE, kModule, showProgress = false)
            val k = LoggerSession(kLink, SsmKLine(kModule), protocol)
            try {
                _learning.value = Job2.Busy("Reading learned values over K-line…")
                return withContext(Dispatchers.IO) {
                    k.connect()
                    LearningReader(k, k.supportedParams(), romDef, units).read()
                }
            } finally {
                withContext(Dispatchers.IO + NonCancellable) { runCatching { k.close() } }
            }
        } finally {
            // Back to CAN whatever happened.
            withContext(NonCancellable) {
                _learning.value = Job2.Busy("Switching back to CAN…")
                delay(500)
                try {
                    val canLink = createLink(LinkKind.OPENPORT_CAN, canModule, showProgress = false)
                    val s = LoggerSession(canLink, SsmCan(canModule), protocol)
                    withContext(Dispatchers.IO) { s.connect() }
                    session = s
                    startPolling(s)
                } catch (e: Exception) {
                    log("Could not reopen CAN: ${e.message}")
                    disconnect("Could not reopen CAN after reading learning values: ${e.message}")
                }
            }
        }
    }

    // ---- recording ------------------------------------------------------------------

    fun startRecording() {
        if (scanning) { log("Wait for the scan to finish before recording"); return }
        if (writer != null || _conn.value !is ConnState.Connected) return
        val protocol = _protocol.value ?: return
        val byId = protocol.params.associateBy { it.id }
        val sup = _supported.value.orEmpty()
        val ids = _selected.value.filter { it in sup && it in byId }
        if (ids.isEmpty()) { log("Select some parameters first"); return }
        val unitMap = _units.value
        val columns = ids.map { id ->
            val p = byId.getValue(id)
            val units = p.conversions.getOrNull(unitMap[id] ?: 0)?.units ?: ""
            p.name to units
        }
        try {
            val w = CsvLogWriter(app, columns)
            synchronized(writerLock) {
                writerIds = ids
                ignitionReset = true
                writer = w
            }
            _recording.value = Recording(w.fileName, 0)
            log("Recording to Download/ZZubiRomer/${w.fileName}")
        } catch (e: Exception) {
            log("Could not start recording: ${e.message}")
        }
    }

    fun stopRecording() {
        val w = synchronized(writerLock) {
            val w = writer ?: return
            writer = null
            runCatching { w.close() }
            w
        }
        _recording.value = null
        log("Saved ${w.rows} rows to Download/ZZubiRomer/${w.fileName}")
    }
}
