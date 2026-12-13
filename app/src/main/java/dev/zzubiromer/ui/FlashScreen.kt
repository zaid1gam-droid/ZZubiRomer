package dev.zzubiromer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.flash.BlockCrc
import dev.zzubiromer.flash.FlashMode
import dev.zzubiromer.flash.FlashOutcome
import dev.zzubiromer.flash.FlashRom
import dev.zzubiromer.flash.Flasher
import dev.zzubiromer.flash.Sh7058
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

internal val Danger = Color(0xFFC62828)

/** The Flash page: compare, test write and (bench only) write the ROM open in the ROM editor. */
@Composable
fun FlashScreen(vm: LoggerEngine, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val fc = vm.flash
    val romState by vm.rom.state.collectAsStateWithLifecycle()
    val version by vm.rom.version.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val running by fc.running.collectAsStateWithLifecycle()
    val interrupted by fc.interrupted.collectAsStateWithLifecycle()
    val bench by fc.benchUnlocked.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { fc.opened() }
    // Leaving the page mid-flash would hide what's happening: Back does nothing until it ends.
    BackHandler { if (!running) onClose() }
    // The screen stays on while flashing (a wake lock keeps the CPU going too).
    val view = LocalView.current
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    val loaded = romState as? RomController.State.Loaded
    @Suppress("UNUSED_EXPRESSION") version
    val rom = remember(loaded, version) {
        loaded?.let { FlashRom(it.fileName, it.image.bytes.copyOf(), it.def.ecuId.takeIf { id -> id.isNotBlank() }) }
    }
    val sums = loaded?.image?.checksumErrors()
    val loggerBusy = conn !is ConnState.Disconnected && conn !is ConnState.Failed

    var benchDialog by remember { mutableStateOf(false) }
    var writeDialog by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !running, onClick = onClose) { Text("‹ Back") }
            Text("Flash ECU", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text("beta", color = Danger, style = MaterialTheme.typography.labelLarge)
        }

        interrupted?.let { s ->
            if (!running) SectionCard("Interrupted flash") {
                Text(
                    "${s.mode.label} of ${s.romName} didn't finish (started ${DateFormat.getDateTimeInstance().format(Date(s.startedAt))})." +
                        if (s.erasing) " Part of the ECU's flash was erased." else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (s.erasing) "LEAVE THE IGNITION ON and don't start the car. Open the same ROM and press ${FlashMode.WRITE.label} again " +
                        "(with Bench testing on) to finish it: it finds the kernel, compares, and rewrites what differs."
                    else "Nothing was erased. Run it again, or switch the ignition off for 10 seconds to restart the ECU.",
                    color = if (s.erasing) Danger else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (s.erasing) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        SectionCard("ROM") {
            if (loaded == null || rom == null) {
                Text("Open a ROM in the ROM editor first.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("${loaded.fileName} · ${loaded.def.xmlId}", style = MaterialTheme.typography.titleSmall)
                Text("CAL ID at 0x2004: ${rom.calId ?: "none"} · ECU ID: ${rom.ecuId ?: "not in the definition"}", style = MaterialTheme.typography.bodySmall)
                Text("Size: ${rom.bytes.size} bytes" + if (rom.bytes.size != Sh7058.ROM_SIZE) " (must be 1,048,576)" else "", style = MaterialTheme.typography.bodySmall)
                Text(
                    when (sums) { null -> "No checksum table found"; 0 -> "Checksums OK"; else -> "$sums checksum(s) wrong: Save as… corrects them" },
                    color = if (sums == 0) MaterialTheme.colorScheme.onSurface else Danger, style = MaterialTheme.typography.bodySmall,
                )
                Text("SHA-256 ${rom.sha256.take(16)}…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        }

        SectionCard("Before you start") {
            Text(
                "• Ignition ON, engine OFF. Lights, fan and radio off.\n" +
                    "• A battery charger or support unit on the battery (not a jump pack). Compare and test write need ${Flasher.MIN_READ_VOLTS} V, a write ${Flasher.MIN_START_VOLTS} V.\n" +
                    "• Phone charged, the cable firmly in, no other USB devices on the hub.\n" +
                    "• Keep this page open until it says it's finished. The screen stays on: don't lock the phone.\n" +
                    "• If anything goes wrong: LEAVE THE IGNITION ON and read what the page says.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (loggerBusy) Text("The logger is connected: disconnect it first (Connect page). The flasher needs the cable to itself.",
                color = Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }

        val canStart = rom != null && !running && !loggerBusy
        val writable = canStart && sums == 0
        SectionCard("1. Compare (read only)") {
            Text("Logs in, uploads FastECU's kernel to the ECU's RAM, CRC-checks its 16 flash blocks against this ROM and shows which " +
                "differ, then restarts the ECU. Nothing is erased or written.", style = MaterialTheme.typography.bodySmall)
            Button(enabled = canStart, onClick = { rom?.let { fc.start(it, FlashMode.COMPARE) } }, modifier = Modifier.padding(top = 8.dp)) { Text("Compare") }
        }
        FlashResult(fc, FlashMode.COMPARE)
        SectionCard("2. Test write (nothing written)") {
            Text("Everything a write does — erase, 512-byte transfers, 4 KB CRC checks — with the kernel's flash locked, so it only " +
                "pretends to erase and never writes. Only blocks that differ from the ECU are tested. Then it checks nothing changed and restarts the ECU.", style = MaterialTheme.typography.bodySmall)
            if (canStart && sums != 0) Text("Save the ROM first (Save as… corrects the checksums).", color = Danger, style = MaterialTheme.typography.bodySmall)
            Button(enabled = writable, onClick = { rom?.let { fc.start(it, FlashMode.TEST_WRITE) } }, modifier = Modifier.padding(top = 8.dp)) { Text("Test write") }
        }
        FlashResult(fc, FlashMode.TEST_WRITE)
        SectionCard("3. Write — bench testing only") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bench testing", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(checked = bench, enabled = !running, onCheckedChange = { if (it) benchDialog = true else fc.setBenchUnlocked(false) })
            }
            Text(
                "Real writes haven't been tested on an ECU yet. Until a bench volunteer with a spare ECU and boot-mode recovery has " +
                    "tested them, keep this off and flash with EcuFlash on a laptop. Off every time this page opens.",
                color = Danger, style = MaterialTheme.typography.bodySmall,
            )
            if (bench) Button(
                enabled = writable, onClick = { writeDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Danger), modifier = Modifier.padding(top = 8.dp),
            ) { Text("Write to ECU…") }
        }

        FlashResult(fc, FlashMode.WRITE)
        FlashLog(fc, reading = false)

        SectionCard("About") {
            Text(
                "Flashing uses FastECU's \"subarucan\" method and its SH7058 CAN kernel (GPL v3), by miikasyvanen, fenugrec, rimwall " +
                    "and the FastECU contributors. FB01–FB08 (the bootloader) are never erased; the ECU's CAL ID and ID must match the " +
                    "ROM; the ECU is only restarted after the final check passes. See MANUAL.md, \"Flash\".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }
    }

    if (benchDialog) {
        var sure by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { benchDialog = false },
            title = { Text("Turn on real writes?") },
            text = {
                Column {
                    Text(
                        "A real write ERASES flash blocks in the ECU. This code has only been tested against a simulator. A dropped " +
                            "cable, a flat battery or a bug can leave the ECU unable to start, and fixing that needs boot-mode recovery " +
                            "with the case open.\n\nOnly for a SPARE ECU on a bench, with boot-mode recovery ready. Never on your car " +
                            "until the bench tests in MANUAL.md have passed.",
                        color = Danger,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Checkbox(checked = sure, onCheckedChange = { sure = it })
                        Text("This is a spare ECU on a bench, and I can recover it in boot mode.")
                    }
                }
            },
            confirmButton = { TextButton(enabled = sure, onClick = { fc.setBenchUnlocked(true); benchDialog = false }) { Text("Turn on") } },
            dismissButton = { TextButton(onClick = { benchDialog = false }) { Text("Cancel") } },
        )
    }

    if (writeDialog && rom != null) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { writeDialog = false },
            title = { Text("Write ${rom.name}?") },
            text = {
                Column {
                    Text("This erases and rewrites the blocks that differ (compared first; FB01–FB08 never). Type WRITE to go on.", color = Danger)
                    OutlinedTextField(value = typed, onValueChange = { typed = it }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = typed.trim() == "WRITE", onClick = { writeDialog = false; fc.start(rom, FlashMode.WRITE) }) { Text("Write") }
            },
            dismissButton = { TextButton(onClick = { writeDialog = false }) { Text("Cancel") } },
        )
    }
}

/**
 * The run of [of] going on or just finished, and its blocks, shown under the card that starts it.
 * Scrolls itself into view when the run starts, when the blocks appear and when it ends.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlashResult(fc: FlashController, of: FlashMode) {
    val running by fc.running.collectAsStateWithLifecycle()
    val step by fc.step.collectAsStateWithLifecycle()
    val progress by fc.progress.collectAsStateWithLifecycle()
    val blocks by fc.blocks.collectAsStateWithLifecycle()
    val outcome by fc.outcome.collectAsStateWithLifecycle()
    val savedLog by fc.savedLog.collectAsStateWithLifecycle()
    val mode by fc.mode.collectAsStateWithLifecycle()
    if (mode != of) return
    val view = remember { BringIntoViewRequester() }
    // A result left from before the page was opened doesn't move the page.
    var ranHere by remember { mutableStateOf(false) }
    LaunchedEffect(running, blocks.isNotEmpty(), savedLog) {
        if (running) ranHere = true
        if (ranHere) {
            delay(100) // laid out first
            view.bringIntoView()
        }
    }
    Column(Modifier.bringIntoViewRequester(view)) {
        if (running || outcome != null || blocks.isNotEmpty()) SectionCard(if (running) "Working" else "Result") {
            if (running) {
                Text(step, fontWeight = FontWeight.Bold, color = if (step.contains("IGNITION ON")) Danger else MaterialTheme.colorScheme.onSurface)
                val p = progress
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedButton(onClick = { fc.stop() }, modifier = Modifier.padding(top = 8.dp)) { Text("Stop at a safe point") }
            }
            when (val o = outcome) {
                is FlashOutcome.Done -> Text(o.summary, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                is FlashOutcome.Failed -> {
                    Text(o.message, color = Danger, fontWeight = FontWeight.Bold)
                    Text(o.guidance, fontWeight = if (o.erased) FontWeight.Bold else FontWeight.Normal,
                        color = if (o.erased) Danger else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 6.dp))
                }
                null -> Unit
            }
            savedLog?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp)) }
            if (blocks.isNotEmpty()) BlockGrid(blocks, of == FlashMode.READ)
        }
    }
}

/** The log of the last run, for the Read page or the Flash page. */
@Composable
internal fun FlashLog(fc: FlashController, reading: Boolean) {
    val lines by fc.lines.collectAsStateWithLifecycle()
    val mode by fc.mode.collectAsStateWithLifecycle()
    if ((mode == FlashMode.READ) != reading || lines.isEmpty()) return
    SectionCard("Log") {
        Text(lines.takeLast(60).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
    }
}

/** The 16 blocks: grey not read, green same as the ROM, amber different; FB01–FB08 marked as locked. */
@Composable
private fun BlockGrid(blocks: List<BlockCrc>, reading: Boolean) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in blocks.chunked(8)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (b in row) {
                    val bg = when {
                        b.ecu == null -> MaterialTheme.colorScheme.surfaceVariant
                        b.same -> Color(0xFF81C784)
                        else -> Color(0xFFFFB74D)
                    }
                    Box(
                        Modifier.weight(1f).height(36.dp).background(bg)
                            .border(if (b.block.protected) 2.dp else 0.dp, if (b.block.protected) Color.DarkGray else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(b.block.name.removePrefix("FB"), fontSize = 12.sp, textAlign = TextAlign.Center, color = Color.Black)
                    }
                }
            }
        }
        Text(if (reading) "Green: read, and its CRC matches the ECU's." else "Green: same as the ROM. Amber: different. Outlined: FB01–FB08, never erased.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(2.dp))
    }
}
