package dev.zzubiromer.ui

import android.app.Application
import android.content.Context
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.PowerManager
import dev.zzubiromer.flash.BlockCrc
import dev.zzubiromer.flash.FileJournal
import dev.zzubiromer.flash.FlashJournal
import dev.zzubiromer.flash.FlashLink
import dev.zzubiromer.flash.FlashListener
import dev.zzubiromer.flash.FlashMode
import dev.zzubiromer.flash.FlashOutcome
import dev.zzubiromer.flash.FlashRom
import dev.zzubiromer.flash.Flasher
import dev.zzubiromer.flash.OpenPortFlashLink
import dev.zzubiromer.flash.EcuType
import dev.zzubiromer.flash.Sh7058
import dev.zzubiromer.flash.UnlistedEcu
import dev.zzubiromer.transport.CableException
import dev.zzubiromer.transport.OpenPort2
import dev.zzubiromer.transport.UsbBulkIo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Flash page: runs [Flasher] on the ROM open in the ROM editor, with the phone kept
 * awake, and keeps its log. The logger must be disconnected: the flasher needs the cable to itself.
 */
class FlashController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
) {
    private val journalFile = File(app.filesDir, "flash-journal.txt")
    private val journal = FileJournal(journalFile)

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _step = MutableStateFlow("")
    val step: StateFlow<String> = _step.asStateFlow()

    private val _progress = MutableStateFlow<Float?>(null)
    val progress: StateFlow<Float?> = _progress.asStateFlow()

    private val _blocks = MutableStateFlow<List<BlockCrc>>(emptyList())
    val blocks: StateFlow<List<BlockCrc>> = _blocks.asStateFlow()

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _outcome = MutableStateFlow<FlashOutcome?>(null)
    val outcome: StateFlow<FlashOutcome?> = _outcome.asStateFlow()

    private val _interrupted = MutableStateFlow(journal.session)
    /** A flash that didn't finish (from the journal), so the page can offer Resume. */
    val interrupted: StateFlow<FlashJournal.Session?> = _interrupted.asStateFlow()

    private val _savedLog = MutableStateFlow<String?>(null)
    val savedLog: StateFlow<String?> = _savedLog.asStateFlow()

    /**
     * Real writes (phase 3). Off every time the page opens, never remembered: they stay off until
     * bench tests on a spare ECU have passed.
     */
    private val _benchUnlocked = MutableStateFlow(false)
    val benchUnlocked: StateFlow<Boolean> = _benchUnlocked.asStateFlow()
    fun setBenchUnlocked(on: Boolean) { if (!_running.value) _benchUnlocked.value = on }

    @Volatile private var stopAsked = false
    fun stop() { stopAsked = true; _step.value = "Stopping at the next safe point…" }

    /** Called when the page opens: the switch starts off and the last result is cleared. */
    fun opened() {
        if (_running.value) return
        _benchUnlocked.value = false
        _interrupted.value = journal.session
    }

    fun clearResult() { if (!_running.value) { _outcome.value = null; _savedLog.value = null } }

    /** A ROM read from the ECU: where it was saved, or why it couldn't be. The bytes are kept for Save a copy. */
    class ReadRom(val name: String, val bytes: ByteArray, val uri: Uri?, val problem: String?, val copied: String? = null)

    private val _readRom = MutableStateFlow<ReadRom?>(null)
    val readRom: StateFlow<ReadRom?> = _readRom.asStateFlow()

    private val _mode = MutableStateFlow<FlashMode?>(null)
    /** What the run shown is or was, so the Read and Flash pages each show only their own. */
    val mode: StateFlow<FlashMode?> = _mode.asStateFlow()

    fun start(rom: FlashRom, mode: FlashMode) {
        val unlocked = _benchUnlocked.value && mode == FlashMode.WRITE
        launchRun(mode, rom) { it.run(rom, mode, unlocked) }
    }

    /** Reads the ECU's ROM and saves it. [confirmed] and [ecuType]: see [Flasher.read]. */
    fun startRead(confirmed: UnlistedEcu? = null, ecuType: (String) -> EcuType?) {
        if (!_running.value) _readRom.value = null
        launchRun(FlashMode.READ, null) { it.read(confirmed, ecuType) }
    }

    private fun saveReadRom(image: ByteArray, started: Date) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(started)
        val id = Sh7058.calId(image)?.filter { it.isLetterOrDigit() }?.ifEmpty { null } ?: "ECU"
        val name = "${id}_read_$stamp.bin"
        _readRom.value = try {
            val uri = SaveReport.save(app, name, "application/octet-stream", ROM_FOLDER) { it.write(image) }
            log("The ECU's ROM was saved to Download/$ROM_FOLDER/$name")
            ReadRom(name, image, uri, null)
        } catch (e: Exception) {
            log("Couldn't save the ECU's ROM: ${e.message}")
            ReadRom(name, image, null, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Save a copy…: the ROM just read, to a place the user picked. */
    fun saveReadRomTo(uri: Uri) {
        val r = _readRom.value ?: return
        scope.launch(Dispatchers.IO) {
            val text = try {
                (app.contentResolver.openOutputStream(uri, "wt") ?: error("the file couldn't be opened")).use { it.write(r.bytes) }
                "Copy saved."
            } catch (e: Exception) {
                "Couldn't save the copy: ${e.message}"
            }
            _readRom.value = ReadRom(r.name, r.bytes, r.uri, r.problem, text)
        }
    }

    private fun launchRun(mode: FlashMode, rom: FlashRom?, run: (Flasher) -> FlashOutcome) {
        if (_running.value) return
        _running.value = true
        _mode.value = mode
        stopAsked = false
        _outcome.value = null
        _savedLog.value = null
        _lines.value = emptyList()
        _blocks.value = emptyList()
        _progress.value = null
        _step.value = "Starting…"
        log("Flash: ${mode.label} of ${rom?.name ?: "the ECU's ROM"} started")
        LoggerService.startForFlash(app)
        scope.launch(Dispatchers.IO) {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zzubiromer:flash").apply { acquire(2 * 60 * 60 * 1000L) }
            val started = Date()
            val outcome = try {
                val kernel = app.assets.open(Flasher.KERNEL_ASSET).use { it.readBytes() }
                run(Flasher(::openLink, kernel, journal, listener, cancelled = { stopAsked }))
            } catch (e: Exception) {
                FlashOutcome.Failed("Unexpected error: ${e.message ?: e.javaClass.simpleName}", "Leave the ignition ON and save the log.",
                    erased = journal.session?.erasing == true, kernelRunning = false, blocks = _blocks.value, log = _lines.value)
            } finally {
                runCatching { wake.release() }
            }
            // Saved before anything says it's finished, so the page never shows a ROM that isn't there yet.
            (outcome as? FlashOutcome.Done)?.image?.let { saveReadRom(it, started) }
            _outcome.value = outcome
            _interrupted.value = journal.session
            _running.value = false
            LoggerService.stop(app)
            log("Flash: " + when (outcome) {
                is FlashOutcome.Done -> outcome.summary
                is FlashOutcome.Failed -> "FAILED: ${outcome.message}"
            })
            saveLog(mode, rom, started, outcome)
        }
    }

    private val listener = object : FlashListener {
        override fun step(text: String) { _step.value = text }
        override fun progress(fraction: Float?) { _progress.value = fraction }
        override fun log(line: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            _lines.update { (it + line.lines().map { l -> "$ts  $l" }).takeLast(400) }
        }
        override fun blocks(blocks: List<BlockCrc>) { _blocks.value = blocks }
    }

    /** Opens the OpenPort for the flasher (also after a drop). Runs on the flasher's thread. */
    private fun openLink(): FlashLink = runBlocking {
        val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = UsbBulkIo.findOpenPort(usb) ?: throw CableException("No OpenPort 2.0 found. Plug it in with the USB OTG adapter.")
        if (!UsbBulkIo.requestPermission(app, usb, device)) throw CableException("USB permission denied")
        val link = OpenPortFlashLink(OpenPort2(UsbBulkIo.open(usb, device)))
        try { link.open() } catch (e: Exception) { link.close(); throw e }
        link
    }

    /** Every run's log goes to Download/ZZubiRomer, for a bench report or for help after a failure. */
    private fun saveLog(mode: FlashMode, rom: FlashRom?, started: Date, outcome: FlashOutcome) {
        val name = "flash_${mode.name.lowercase(Locale.US)}_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(started) + ".txt"
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        val text = buildString {
            appendLine("ZZubiRomer $version flash log")
            appendLine("Mode: ${mode.label}")
            if (rom != null) appendLine("ROM: ${rom.name}  CAL ID ${rom.calId}  SHA-256 ${rom.sha256}")
            else _readRom.value?.let { appendLine("Saved as: ${it.name}${it.problem?.let { p -> " (NOT saved: $p)" } ?: ""}") }
            appendLine("Started: $started")
            appendLine()
            outcome.log.forEach { appendLine(it) }
            appendLine()
            when (outcome) {
                is FlashOutcome.Done -> appendLine("RESULT: ${outcome.summary}")
                is FlashOutcome.Failed -> { appendLine("RESULT: FAILED: ${outcome.message}"); appendLine(outcome.guidance) }
            }
        }
        try {
            SaveReport.save(app, name, "text/plain") { it.write(text.toByteArray()) }
            _savedLog.value = "Log saved to Download/ZZubiRomer/$name"
        } catch (e: Exception) {
            _savedLog.value = "Couldn't save the log: ${e.message}"
        }
    }

    companion object {
        /** Where ROMs read from the ECU are saved, inside Download (user's choice, 0.63). */
        const val ROM_FOLDER = "ZZubiRomer/Rom Tunes"
    }
}
