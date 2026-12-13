package dev.zzubiromer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.flash.FlashMode
import dev.zzubiromer.flash.FlashOutcome
import dev.zzubiromer.flash.Flasher

/** Copies the ROM out of the ECU into a .bin file, as EcuFlash's "Read from ECU" does. */
@Composable
fun ReadRomScreen(vm: LoggerEngine, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val fc = vm.flash
    val conn by vm.conn.collectAsStateWithLifecycle()
    val running by fc.running.collectAsStateWithLifecycle()
    val interrupted by fc.interrupted.collectAsStateWithLifecycle()
    val read by fc.readRom.collectAsStateWithLifecycle()
    val romState by vm.rom.state.collectAsStateWithLifecycle()
    val romVersion by vm.rom.version.collectAsStateWithLifecycle()

    val outcome by fc.outcome.collectAsStateWithLifecycle()
    val unlisted = (outcome as? FlashOutcome.Failed)?.unlisted
    var confirming by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { fc.opened() }
    BackHandler { if (!running) onClose() }
    val view = LocalView.current
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(fc::saveReadRomTo) }
    val loggerBusy = conn !is ConnState.Disconnected && conn !is ConnState.Failed
    val unfinishedWrite = interrupted?.erasing == true
    @Suppress("UNUSED_EXPRESSION") romVersion
    val unsaved = (romState as? RomController.State.Loaded)?.image?.anyChanged == true

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !running, onClick = onClose) { Text("‹ Back") }
            Text("Read ROM from ECU", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text("beta", color = Danger, style = MaterialTheme.typography.labelLarge)
        }

        SectionCard("Read (nothing written)") {
            Text(
                "Copies the ECU's whole 1 MB ROM to Download/ZZubiRomer as a .bin file, which this app, EcuFlash and RomRaider can open. " +
                    "It logs in, loads FastECU's kernel into the ECU's RAM, reads the ROM, checks every block's CRC against the ECU's own, " +
                    "then restarts the ECU. Nothing is erased or written.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "For SH7058 ECUs flashed over CAN (about 2007 to 2014) with a stock login. The app looks up the ECU's CAL ID first: it " +
                    "stops if it's another kind, and asks you if the ROM isn't in the ECU definitions.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                "• Ignition ON, engine OFF. Lights, fan and radio off.\n" +
                    "• A battery charger or support unit is best (not a jump pack). It doesn't start below ${Flasher.MIN_READ_VOLTS} V.\n" +
                    "• The cable firmly in. Keep this page open and don't lock the phone until it's finished. It takes a few minutes.\n" +
                    "• When it's finished, switch the ignition OFF for 10 seconds before starting the engine.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
            )
            if (loggerBusy) Text("The logger is connected: disconnect it first (Connect page). Reading needs the cable to itself.",
                color = Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            if (unfinishedWrite) Text(
                "LEAVE THE IGNITION ON. A write of ${interrupted?.romName} didn't finish: open that ROM and finish it under Flash… before reading.",
                color = Danger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            Button(enabled = !running && !loggerBusy && !unfinishedWrite, onClick = { fc.startRead(ecuType = vm::ecuType) }, modifier = Modifier.padding(top = 8.dp)) {
                Text("Read ROM")
            }
        }

        if (unlisted != null && !running) SectionCard("Not in the ECU definitions") {
            Text("CAL ID ${unlisted.calId ?: "(none)"} · ECU ID ${unlisted.ecuId ?: "(none)"}", style = MaterialTheme.typography.titleSmall)
            Text("The ROM can still be read if the ECU is an SH7058 flashed over CAN. Its maps won't show in the editor until you add a definition for it.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            Button(enabled = !loggerBusy && !unfinishedWrite, onClick = { confirming = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Read anyway…") }
        }

        read?.let { r ->
            if (!running) SectionCard("The ROM") {
                Text(r.name, style = MaterialTheme.typography.titleSmall)
                if (r.uri != null) Text("Saved in Download/ZZubiRomer. Keep a copy somewhere safe: it's what's in the car now.", style = MaterialTheme.typography.bodySmall)
                else Text("Couldn't save it to Download/ZZubiRomer (${r.problem}). Press Save a copy… and pick another place.",
                    color = Danger, style = MaterialTheme.typography.bodySmall)
                r.copied?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
                if (unsaved) Text("The ROM open in the editor has unsaved changes: save or close it before opening this one.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(enabled = r.uri != null && !unsaved, onClick = { r.uri?.let { vm.rom.open(it) }; onClose() }) { Text("Open in editor") }
                    OutlinedButton(onClick = { saveAs.launch(r.name) }) { Text("Save a copy…") }
                }
            }
        }

        FlashResult(fc, FlashMode.READ)
        FlashLog(fc, reading = true)
    }

    if (confirming && unlisted != null) {
        var sure by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Read it anyway?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "The app can't check this ECU's type, and the program it loads only suits an SH7058 flashed over CAN. Another type should refuse " +
                            "the login, but it could hang until the ignition is switched off for 10 seconds.\n\n" +
                            "Nothing is erased or written, and every block is still checked.",
                    )
                    Row(
                        Modifier.padding(top = 12.dp).toggleable(sure, role = Role.Checkbox) { sure = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = sure, onCheckedChange = null)
                        Text("I know this ECU is an SH7058 flashed over CAN", modifier = Modifier.padding(start = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(enabled = sure, onClick = { confirming = false; fc.startRead(unlisted, vm::ecuType) }) { Text("Read anyway") } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}