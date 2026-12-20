package dev.zzubiromer.ui

import android.app.Application
import android.content.Context
import android.hardware.usb.UsbManager
import android.net.Uri
import dev.zzubiromer.can.CanCode
import dev.zzubiromer.can.CanCodesCsv
import dev.zzubiromer.can.CanFinder
import dev.zzubiromer.can.CanFrame
import dev.zzubiromer.can.CanHex
import dev.zzubiromer.can.CanRecording
import dev.zzubiromer.can.CanReplay
import dev.zzubiromer.can.CanLive
import dev.zzubiromer.can.CanRow
import dev.zzubiromer.can.CanSend
import dev.zzubiromer.can.KnownCan
import dev.zzubiromer.can.ReplaySearch
import dev.zzubiromer.can.SavedFrame
import dev.zzubiromer.can.SavedFramesCsv
import dev.zzubiromer.transport.OpenPort2
import dev.zzubiromer.transport.OpenPortStreamParser
import dev.zzubiromer.transport.UsbBulkIo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * The CAN bus page: listens to every frame on the OBD port's CAN bus through the OpenPort 2.0 (J2534 raw CAN,
 * 500 kbit/s, a filter that lets everything through), finds the bits that follow a button, keeps the codes
 * found, and sends test frames within [CanSend]'s limits.
 *
 * [cableBusy] says why the cable can't be used (a flash has it), or null. If [loggerActive], [freeCable]
 * disconnects the logger before listening starts.
 */
class CanController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val cableBusy: () -> String?,
    private val loggerActive: () -> Boolean,
    private val freeCable: suspend () -> Unit,
    private val log: (String) -> Unit,
) {
    sealed class State {
        data object Off : State()
        data class Starting(val text: String) : State()
        data object Listening : State()
        data class Failed(val text: String) : State()
    }

    class Sent(val time: String, val id: Int, val data: ByteArray, val count: Int, val result: String)

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()
    val listening get() = _state.value == State.Listening

    private val _rows = MutableStateFlow<List<CanRow>>(emptyList())
    val rows: StateFlow<List<CanRow>> = _rows.asStateFlow()
    private val _rate = MutableStateFlow(0)
    val rate: StateFlow<Int> = _rate.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val lock = Any()
    private val live = CanLive()
    private val finder = CanFinder()

    private val _findPhase = MutableStateFlow(CanFinder.Phase.IDLE)
    val findPhase: StateFlow<CanFinder.Phase> = _findPhase.asStateFlow()
    private val _found = MutableStateFlow<List<CanFinder.Candidate>>(emptyList())
    val found: StateFlow<List<CanFinder.Candidate>> = _found.asStateFlow()
    private val _marks = MutableStateFlow(0)
    val marks: StateFlow<Int> = _marks.asStateFlow()
    private val _noisy = MutableStateFlow(0)
    val noisy: StateFlow<Int> = _noisy.asStateFlow()
    private val _quietLeft = MutableStateFlow(0)
    val quietLeft: StateFlow<Int> = _quietLeft.asStateFlow()

    private val _codes = MutableStateFlow(loadCodes())
    val codes: StateFlow<List<CanCode>> = _codes.asStateFlow()

    private val _frames = MutableStateFlow(runCatching { SavedFramesCsv.read(framesFile.readText()) }.getOrDefault(emptyList()))
    /** Whole frames kept from the Send tab. */
    val frames: StateFlow<List<SavedFrame>> = _frames.asStateFlow()

    /** The tab open and the frame being made, kept here so turning the phone doesn't lose them. */
    val tab = MutableStateFlow(0)
    val sendId = MutableStateFlow("")
    val sendData = MutableStateFlow("")
    val sendEvery = MutableStateFlow(100L)

    private val _sent = MutableStateFlow<List<Sent>>(emptyList())
    val sent: StateFlow<List<Sent>> = _sent.asStateFlow()
    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _recording = MutableStateFlow<Long?>(null)
    /** Frames written so far while recording, or null. */
    val recording: StateFlow<Long?> = _recording.asStateFlow()
    private var recordFile: File? = null
    private var recorder: BufferedWriter? = null
    private var recordStart = 0L
    private var recorded = 0L

    @Volatile private var op: OpenPort2? = null

    /** The cable's own reports of frames sent, since the last send began: "done" packets and echoes. */
    private val txDone = AtomicInteger()
    private val txEcho = AtomicInteger()
    private var job: Job? = null

    // ---- listening ----

    fun start() {
        if (_state.value is State.Starting || listening) return
        cableBusy()?.let { _state.value = State.Failed(it); return }
        _state.value = State.Starting(if (loggerActive()) "Disconnecting the logger…" else "Opening the OpenPort…")
        job = scope.launch {
            try {
                freeCable()
                _state.value = State.Starting("Opening the OpenPort…")
                val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
                val device = UsbBulkIo.findOpenPort(usb)
                    ?: throw IllegalStateException("No OpenPort 2.0 found. Plug it in with a USB OTG adapter.")
                _state.value = State.Starting("Waiting for USB permission…")
                if (!UsbBulkIo.requestPermission(app, usb, device)) throw IllegalStateException("USB permission denied")
                val cable = OpenPort2(withContext(Dispatchers.IO) { UsbBulkIo.open(usb, device) })
                op = cable
                withContext(Dispatchers.IO) {
                    cable.openDevice()
                    cable.connect(OpenPort2.PROTOCOL_CAN, CAN_ID_BOTH, 500000)
                    val all = ByteArray(4)
                    cable.startFilter(OpenPort2.PROTOCOL_CAN, OpenPort2.PASS_FILTER, 0, all, all, null)
                    // Echo each frame we send once it's on the bus, so Send can say whether it got there.
                    runCatching { cable.setConfig(OpenPort2.PROTOCOL_CAN, OpenPort2.LOOPBACK, 1) }
                        .onFailure { log("CAN bus: the cable won't echo sent frames (${it.message})") }
                }
                synchronized(lock) { live.clear() }
                _state.value = State.Listening
                log("CAN bus: listening (OpenPort ${cable.firmware})")
                launch(Dispatchers.Default) { ticker() }
                withContext(Dispatchers.IO) { readLoop(cable) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
                log("CAN bus: ${e.message}")
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { closeCable() }
            }
        }
    }

    /** Listening, or about to. */
    val active get() = listening || _state.value is State.Starting

    fun stop() { scope.launch { stopAndWait() } }

    /** Stops listening, saves a recording, and returns once the cable is closed. */
    suspend fun stopAndWait() {
        val j = job
        j?.cancelAndJoin()
        if (job === j) job = null
        stopRecording()
        if (_state.value !is State.Failed) _state.value = State.Off
    }

    private fun closeCable() {
        val c = op ?: return
        op = null
        runCatching { c.disconnect(OpenPort2.PROTOCOL_CAN) }
        runCatching { c.close() }
    }

    private suspend fun readLoop(cable: OpenPort2) {
        val ctx = kotlin.coroutines.coroutineContext
        while (ctx.isActive) {
            val p = cable.pollData(CHANNEL, 100) ?: continue
            if (p.type == OpenPortStreamParser.TX_DONE) txDone.incrementAndGet()
            if (p.type == OpenPortStreamParser.TX_LB_MSG) txEcho.incrementAndGet()
            if (p.type in SKIP || p.body.size < 8) continue
            val b = p.body
            val id = ((b[4].toInt() and 0x1F) shl 24) or ((b[5].toInt() and 0xFF) shl 16) or ((b[6].toInt() and 0xFF) shl 8) or (b[7].toInt() and 0xFF)
            val f = CanFrame(id, b.copyOfRange(8, minOf(b.size, 16)), System.currentTimeMillis())
            synchronized(lock) {
                live.feed(f)
                finder.feed(f)
                recorder?.let { w -> write(w, f, sent = false) }
            }
        }
    }

    private suspend fun ticker() {
        var last = System.currentTimeMillis()
        var lastTotal = 0L
        while (listening) {
            delay(TICK_MS)
            val now = System.currentTimeMillis()
            synchronized(lock) {
                _rows.value = live.tick(now - last)
                _rate.value = ((live.total - lastTotal) * 1000 / maxOf(1, now - last)).toInt()
                lastTotal = live.total
                _noisy.value = finder.noisyBits
                if (finder.phase == CanFinder.Phase.QUIET) {
                    val left = ((QUIET_MS - (now - finder.quietSince)) / 1000).toInt() + 1
                    _quietLeft.value = left.coerceAtLeast(0)
                    if (now - finder.quietSince >= QUIET_MS) { finder.startAct(); _findPhase.value = finder.phase }
                }
                if (finder.phase == CanFinder.Phase.ACT) _found.value = finder.results()
                _recording.value = if (recorder != null) recorded else null
            }
            last = now
        }
    }

    // ---- find ----

    fun startFind() {
        if (!listening) { _message.value = "Start listening first."; return }
        synchronized(lock) { finder.startQuiet(System.currentTimeMillis()) }
        _findPhase.value = CanFinder.Phase.QUIET
        _found.value = emptyList(); _marks.value = 0
    }

    fun mark(label: String) {
        synchronized(lock) { finder.mark(System.currentTimeMillis(), label); _marks.value = finder.marks.size }
    }

    fun resetFind() {
        synchronized(lock) { finder.reset() }
        _findPhase.value = CanFinder.Phase.IDLE
        _found.value = emptyList(); _marks.value = 0
    }

    // ---- codes ----

    private val codesFile get() = File(app.filesDir, "can_codes.csv")

    private fun loadCodes(): List<CanCode> = runCatching { CanCodesCsv.read(codesFile.readText()) }.getOrDefault(emptyList())

    private fun saveCodes(list: List<CanCode>) {
        _codes.value = list
        runCatching { codesFile.writeText(CanCodesCsv.write(list)) }
            .onFailure { _message.value = "Couldn't keep the codes: ${it.message}" }
    }

    fun putCode(code: CanCode, replacing: CanCode? = null) {
        val list = _codes.value.toMutableList()
        val i = if (replacing != null) list.indexOf(replacing) else -1
        if (i >= 0) list[i] = code else list += code
        saveCodes(list)
    }

    fun deleteCode(code: CanCode) = saveCodes(_codes.value - code)

    private val framesFile get() = File(app.filesDir, "can_frames.csv")

    fun putFrame(f: SavedFrame) = saveFrames(_frames.value.filter { it.name != f.name } + f)

    fun deleteFrame(f: SavedFrame) = saveFrames(_frames.value - f)

    private fun saveFrames(list: List<SavedFrame>) {
        _frames.value = list
        runCatching { framesFile.writeText(SavedFramesCsv.write(list)) }
            .onFailure { _message.value = "Couldn't keep the frames: ${it.message}" }
    }

    fun exportCodes() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val name = "zzubiromerCanCodes_" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".csv"
                SaveReport.save(app, name, "text/csv", FOLDER) { it.write(CanCodesCsv.write(_codes.value).toByteArray()) }
                name
            }.onSuccess { _message.value = "Saved $it in Download/$FOLDER." }
                .onFailure { _message.value = "Couldn't save the codes: ${it.message}" }
        }
    }

    fun importCodes(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = app.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                CanCodesCsv.read(text)
            }.onSuccess { new ->
                if (new.isEmpty()) { _message.value = "No codes in that file. It needs the columns Name, ID, Start bit and Length."; return@onSuccess }
                val have = _codes.value
                val added = new.filter { n -> have.none { it.id == n.id && it.start == n.start && it.length == n.length && it.name == n.name } }
                saveCodes(have + added)
                _message.value = "Added ${added.size} code(s)" + if (added.size < new.size) "; ${new.size - added.size} were already here." else "."
            }.onFailure { _message.value = "Couldn't read that file: ${it.message}" }
        }
    }

    /** The latest bytes of [id] on the bus, or null. */
    fun data(id: Int): ByteArray? = synchronized(lock) { live.data(id) }

    /** The engine speed the bus reports now, or null if 0x140 hasn't come in the last 2 s. */
    fun rpm(): Double? = synchronized(lock) {
        val t = live.lastMs(0x140) ?: return null
        if (System.currentTimeMillis() - t > 2000) return null
        live.data(0x140)?.let { KnownCan.engineSpeed.value(it) }
    }

    // ---- send ----

    /** Sends [data] every [intervalMs] while [holding], for up to [CanSend.MAX_HOLD_MS]; at least one frame. */
    fun send(id: Int, data: ByteArray, intervalMs: Long, parked: Boolean, holding: () -> Boolean) {
        val cable = op
        if (!listening || cable == null) { _message.value = "Start listening first: sending needs the cable, and the list shows what changes."; return }
        CanSend.problem(id, data, intervalMs, parked, rpm())?.let { _message.value = it; return }
        if (_sending.value) return
        _sending.value = true
        scope.launch(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val before = synchronized(lock) { live.tick(0) }
            var n = 0
            txDone.set(0); txEcho.set(0)
            try {
                val flags = if (id > 0x7FF) CAN_29BIT_ID else 0
                val msg = byteArrayOf((id shr 24).toByte(), (id shr 16).toByte(), (id shr 8).toByte(), id.toByte()) + data
                while (n == 0 || (holding() && System.currentTimeMillis() - start < CanSend.MAX_HOLD_MS)) {
                    if (op !== cable) throw IllegalStateException("the cable was closed")
                    CanSend.problem(id, data, intervalMs, parked, rpm())?.let { throw IllegalStateException(it) }
                    cable.writeMsg(OpenPort2.PROTOCOL_CAN, flags, msg)
                    synchronized(lock) { recorder?.let { write(it, CanFrame(id, data, System.currentTimeMillis()), sent = true) } }
                    n++
                    delay(intervalMs)
                }
                val entry = Sent(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(start)), id, data, n, "watching…")
                _sent.value = (listOf(entry) + _sent.value).take(30)
                delay(WATCH_MS)
                val after = synchronized(lock) { live.tick(0) }
                val confirmed = maxOf(txDone.get(), txEcho.get())
                log("CAN bus: sent ${CanHex.id(id)} ${CanHex.bytes(data)} ×$n, the cable confirmed $confirmed")
                val changed = CanSend.changedAfter(before, after, start, QUIET_BEFORE_MS, id)
                val onBus = if (confirmed > 0) "cable confirmed $confirmed on the bus; " else "no confirmation from the cable; "
                val result = onBus + if (changed.isEmpty()) "nothing else changed" else "then changed: " + changed.take(6).joinToString("; ") + if (changed.size > 6) " …" else ""
                _sent.value = _sent.value.map { if (it === entry) Sent(it.time, it.id, it.data, it.count, result) else it }
            } catch (e: Exception) {
                _message.value = "Sending stopped: ${e.message}"
            } finally {
                _sending.value = false
            }
        }
    }

    // ---- replay ----

    /** A recording to play back: what the car sent, at most [CanReplay.MAX_MS] of it. */
    class Replay(val name: String, val frames: List<CanFrame>) {
        val lengthMs = frames.lastOrNull()?.timeMs ?: 0L
        val counts = frames.groupingBy { it.id }.eachCount().toSortedMap()
        val changing = CanReplay.changing(frames)
        /** The IDs that can be played. */
        val ids = counts.keys.filter { !CanReplay.refused(it) }
    }

    private val _replay = MutableStateFlow<Replay?>(null)
    val replay: StateFlow<Replay?> = _replay.asStateFlow()
    private val _replayIds = MutableStateFlow<Set<Int>>(emptySet())
    val replayIds: StateFlow<Set<Int>> = _replayIds.asStateFlow()
    /** The steps of the search so far; the last is the one to do now. */
    private val _search = MutableStateFlow<List<ReplaySearch>>(emptyList())
    val search: StateFlow<List<ReplaySearch>> = _search.asStateFlow()
    /** How far the replay is, 0 to 1, or null. */
    private val _playing = MutableStateFlow<Float?>(null)
    val playing: StateFlow<Float?> = _playing.asStateFlow()
    /** What the last replay sent, or null if the step hasn't been played to the end. */
    private val _played = MutableStateFlow<String?>(null)
    val played: StateFlow<String?> = _played.asStateFlow()
    @Volatile private var stopPlaying = false

    private fun useForReplay(r: Replay) {
        stopPlaying = true
        _replay.value = r
        setReplayIds(r.ids.filter { it in r.changing }.toSet())
    }

    /** Chooses the IDs to play, and starts the search again. */
    fun setReplayIds(ids: Set<Int>) {
        stopPlaying = true
        val r = _replay.value ?: return
        _replayIds.value = ids.filter { it in r.ids }.toSet()
        restartSearch()
    }

    fun restartSearch() {
        stopPlaying = true
        val frames = _replay.value?.frames.orEmpty().filter { it.id in _replayIds.value }
        _played.value = null
        _search.value = if (frames.isEmpty()) emptyList() else listOf(ReplaySearch(frames))
    }

    fun answer(reacted: Boolean) {
        if (_playing.value != null || _played.value == null) return
        val s = _search.value.lastOrNull() ?: return
        _played.value = null
        _search.value += s.answer(reacted)
    }

    fun searchBack() {
        if (_playing.value != null || _search.value.size < 2) return
        _played.value = null
        _search.value = _search.value.dropLast(1)
    }

    fun loadReplay(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openInputStream(uri)!!.bufferedReader().useLines { CanRecording.read(it) }
            }.onSuccess { frames ->
                if (frames.isEmpty()) _message.value = "No frames in that file. It takes this app's recordings and SavvyCAN's (GVRET CSV)."
                else useForReplay(Replay("Loaded file", frames))
            }.onFailure { _message.value = "Couldn't read that file: ${it.message}" }
        }
    }

    fun stopReplay() { stopPlaying = true }

    /** Plays the step of the search to do now, checking [CanSend]'s and [CanReplay]'s limits before every frame. */
    fun play(parked: Boolean) {
        val cable = op
        if (!listening || cable == null) { _message.value = "Press Listen first: replaying uses the cable."; return }
        val step = _search.value.lastOrNull() ?: return
        val plan = CanReplay.schedule(step.current)
        if (plan.isEmpty()) return
        CanSend.problem(plan[0].second.id, plan[0].second.data, 100, parked, rpm())?.let { _message.value = it; return }
        if (!_sending.compareAndSet(expect = false, update = true)) return
        stopPlaying = false
        _played.value = null
        _playing.value = 0f
        scope.launch(Dispatchers.IO) {
            var n = 0
            txDone.set(0); txEcho.set(0)
            try {
                val start = System.currentTimeMillis()
                val length = plan.last().first.coerceAtLeast(1)
                for ((at, f) in plan) {
                    // Waits in short steps, so Stop works in a gap too.
                    while (!stopPlaying) {
                        val wait = start + at - System.currentTimeMillis()
                        if (wait <= 0) break
                        delay(minOf(wait, 100))
                    }
                    if (stopPlaying) break
                    if (op !== cable) throw IllegalStateException("the cable was closed")
                    CanSend.problem(f.id, f.data, 100, parked, rpm())?.let { throw IllegalStateException(it) }
                    check(!CanReplay.refused(f.id)) { "${CanHex.id(f.id)} isn't replayed" }
                    cable.writeMsg(OpenPort2.PROTOCOL_CAN, 0, byteArrayOf(0, 0, (f.id shr 8).toByte(), f.id.toByte()) + f.data)
                    synchronized(lock) { recorder?.let { write(it, CanFrame(f.id, f.data, System.currentTimeMillis()), sent = true) } }
                    n++
                    _playing.value = (at.toFloat() / length).coerceIn(0f, 1f)
                    delay(CanReplay.MIN_GAP_MS)
                }
                val stopped = stopPlaying
                delay(200)
                val confirmed = maxOf(txDone.get(), txEcho.get())
                log("CAN bus: replayed $n of ${plan.size} frames (${step.current.map { it.id }.distinct().joinToString { CanHex.id(it) }}), the cable confirmed $confirmed")
                // Stopping early still lets you answer: you may have seen it already.
                if (n > 0 && _search.value.lastOrNull() === step)
                    _played.value = (if (stopped) "Stopped after " else "Played ") + "$n frames, the cable confirmed $confirmed."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Replay stopped: ${e.message}"
            } finally {
                _playing.value = null
                _sending.value = false
            }
        }
    }

    // ---- recording ----

    fun startRecording() {
        if (!listening || recorder != null) return
        val f = File(app.cacheDir, "can_recording.csv")
        synchronized(lock) {
            recordFile = f
            recordStart = System.currentTimeMillis()
            recorded = 0
            recorder = f.bufferedWriter().also { it.write(CanRecording.HEADER + "\n") }
        }
    }

    fun stopRecording() {
        val w: BufferedWriter
        val f: File
        synchronized(lock) {
            w = recorder ?: return
            f = recordFile ?: return
            recorder = null
        }
        _recording.value = null
        scope.launch(Dispatchers.IO) {
            runCatching {
                w.close()
                val name = "zzubiromerCan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(recordStart)) + ".csv"
                SaveReport.save(app, name, "text/csv", FOLDER) { out -> f.inputStream().use { it.copyTo(out) } }
                val frames = f.useLines { CanRecording.read(it) }
                f.delete()
                useForReplay(Replay(name, frames))
                name
            }.onSuccess { _message.value = "Saved $it ($recorded frames) in Download/$FOLDER." }
                .onFailure { _message.value = "Couldn't save the recording: ${it.message}" }
        }
    }

    private fun write(w: BufferedWriter, f: CanFrame, sent: Boolean) {
        w.write(CanRecording.line(f, maxOf(0, f.timeMs - recordStart), sent) + "\n")
        recorded++
    }

    fun clearMessage() { _message.value = null }

    companion object {
        const val FOLDER = "ZZubiRomer/can"
        private const val CHANNEL = 0x35
        private const val CAN_ID_BOTH = 0x0800
        private const val CAN_29BIT_ID = 0x0100
        private const val TICK_MS = 250L
        const val QUIET_MS = 5000L
        private const val WATCH_MS = 1500L
        private const val QUIET_BEFORE_MS = 1000L
        /** Not received frames: the cable's own "sent" and loopback packets. */
        private val SKIP = setOf(OpenPortStreamParser.TX_DONE, OpenPortStreamParser.TX_LB_MSG, OpenPortStreamParser.LB_MSG_END_IND, OpenPortStreamParser.TX_LB_START_IND)
    }
}
