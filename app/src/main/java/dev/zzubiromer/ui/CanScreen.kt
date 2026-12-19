package dev.zzubiromer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.can.CanCode
import dev.zzubiromer.can.CanFinder
import dev.zzubiromer.can.CanHex
import dev.zzubiromer.can.CanRow
import dev.zzubiromer.can.CanSend
import dev.zzubiromer.can.KnownCan
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private enum class CanTab(val label: String) { LIVE("Live"), FIND("Find"), CODES("Codes"), SEND("Send") }

private val MONO = FontFamily.Monospace
private val CHANGED = Color(0x66F5A623)

/** The CAN bus page: Live, Find, Codes and Send. */
@Composable
fun CanScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val can = vm.can
    val state by can.state.collectAsStateWithLifecycle()
    val message by can.message.collectAsStateWithLifecycle()
    val rate by can.rate.collectAsStateWithLifecycle()
    val rows by can.rows.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(CanTab.LIVE) }
    // The frame to send, filled in from the Live list or a code.
    var sendId by rememberSaveable { mutableStateOf("") }
    var sendData by rememberSaveable { mutableStateOf("") }
    val compact = isCompact()

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val (text, color) = when (val s = state) {
                    CanController.State.Off -> "Not listening" to MaterialTheme.colorScheme.onSurface
                    is CanController.State.Starting -> s.text to MaterialTheme.colorScheme.tertiary
                    CanController.State.Listening -> if (rate == 0) "Listening · nothing coming in. Is the ignition on and the cable plugged in?" to MaterialTheme.colorScheme.error else "Listening · ${String.format(Locale.US, "%,d", rate)} frames/s · ${rows.size} IDs" to MaterialTheme.colorScheme.primary
                    is CanController.State.Failed -> s.text to MaterialTheme.colorScheme.error
                }
                Text(text, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                if (!compact) Text("OBD port CAN bus, 500 kbit/s. Listening disconnects the logger.", style = MaterialTheme.typography.bodySmall)
            }
            when (state) {
                CanController.State.Listening -> OutlinedButton(onClick = { can.stop() }) { Text("Stop") }
                is CanController.State.Starting -> Button(enabled = false, onClick = {}) { Text("Starting…") }
                else -> Button(onClick = { can.start() }) { Text("Listen") }
            }
        }
        message?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { can.clearMessage() }) { Text("OK") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CanTab.entries.forEach { t -> FilterChip(tab == t, onClick = { tab = t }, label = { Text(t.label) }) }
        }
        when (tab) {
            CanTab.LIVE -> LiveTab(can, rows, Modifier.weight(1f)) { r -> sendId = CanHex.id(r.id); sendData = CanHex.bytes(r.data); tab = CanTab.SEND }
            CanTab.FIND -> FindTab(can, Modifier.weight(1f))
            CanTab.CODES -> CodesTab(can, rows, Modifier.weight(1f)) { c, d -> sendId = CanHex.id(c.id); sendData = CanHex.bytes(d); tab = CanTab.SEND }
            CanTab.SEND -> SendTab(can, sendId, { sendId = it }, sendData, { sendData = it }, Modifier.weight(1f))
        }
    }
}

/** What the codes (yours first, then known ones) say about [row]'s bytes. */
private fun decoded(codes: List<CanCode>, row: CanRow): String {
    val mine = codes.filter { it.id == row.id }
    val known = KnownCan.codes.filter { it.id == row.id && mine.none { m -> m.start == it.start && m.length == it.length } }
    return (mine + known).mapNotNull { c -> c.text(row.data)?.let { "${c.name}: $it" } }.joinToString(" · ")
}

@Composable
private fun LiveTab(can: CanController, rows: List<CanRow>, modifier: Modifier, onSend: (CanRow) -> Unit) {
    val codes by can.codes.collectAsStateWithLifecycle()
    val recording by can.recording.collectAsStateWithLifecycle()
    var changedOnly by rememberSaveable { mutableStateOf(false) }
    var paused by remember { mutableStateOf<List<CanRow>?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(250); now = System.currentTimeMillis() } }
    val shown = (paused ?: rows).let { list -> if (changedOnly) list.filter { r -> r.changedAt.any { now - it < 2000 } } else list }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(paused != null, onClick = { paused = if (paused == null) rows else null }, label = { Text(if (paused != null) "Paused" else "Pause") })
            FilterChip(changedOnly, onClick = { changedOnly = !changedOnly }, label = { Text("Changing only") })
            if (recording == null) OutlinedButton(enabled = can.listening, onClick = { can.startRecording() }) { Text("Record") }
            else Button(onClick = { can.stopRecording() }) { Text("Stop · ${String.format(Locale.US, "%,d", recording)}") }
        }
        if (shown.isEmpty()) {
            Text(
                if (rows.isEmpty()) "Press Listen with the OpenPort in the OBD port and the ignition on. Every message on the bus " +
                    "shows here, one row per ID, with its bytes; the ones that just changed are highlighted."
                else "Nothing changing at the moment.",
                style = MaterialTheme.typography.bodyMedium,
            )
            return@Column
        }
        Row { Text("ID", Modifier.width(76.dp), style = MaterialTheme.typography.labelSmall); Text("Hz", Modifier.width(40.dp), style = MaterialTheme.typography.labelSmall); Text("Bytes 0-7 (tap a row to send it)", style = MaterialTheme.typography.labelSmall) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(shown, key = { it.id }) { r ->
                Column(Modifier.fillMaxWidth().clickable { onSend(r) }.padding(vertical = 3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(CanHex.id(r.id), Modifier.width(76.dp), fontFamily = MONO, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(String.format(Locale.US, "%.0f", r.hz), Modifier.width(40.dp), fontFamily = MONO, fontSize = 13.sp)
                        Text(buildAnnotatedString {
                            r.data.forEachIndexed { i, b ->
                                if (i > 0) append(' ')
                                val hot = i < 8 && now - r.changedAt[i] < 1000
                                if (hot) withStyle(SpanStyle(background = CHANGED)) { append(String.format(Locale.US, "%02X", b.toInt() and 0xFF)) }
                                else append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
                            }
                        }, fontFamily = MONO, fontSize = 13.sp)
                    }
                    val d = decoded(codes, r)
                    if (d.isNotEmpty()) Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 76.dp))
                }
                HorizontalDivider()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindTab(can: CanController, modifier: Modifier) {
    val phase by can.findPhase.collectAsStateWithLifecycle()
    val found by can.found.collectAsStateWithLifecycle()
    val marks by can.marks.collectAsStateWithLifecycle()
    val noisy by can.noisy.collectAsStateWithLifecycle()
    val left by can.quietLeft.collectAsStateWithLifecycle()
    var labelA by rememberSaveable { mutableStateOf("On") }
    var labelB by rememberSaveable { mutableStateOf("Off") }
    var saving by remember { mutableStateOf<CanFinder.Candidate?>(null) }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Find what a button or switch in the car changes on the bus.", style = MaterialTheme.typography.bodyMedium)
        SectionCard("1. Quiet", action = {
            Button(enabled = can.listening && phase != CanFinder.Phase.QUIET, onClick = { can.startFind() }) { Text(if (phase == CanFinder.Phase.IDLE) "Start" else "Again") }
        }) {
            Text(
                "Touch nothing for ${CanController.QUIET_MS / 1000} s: whatever changes then (engine speed, counters, clocks) is noise and is left out.",
                style = MaterialTheme.typography.bodySmall,
            )
            when (phase) {
                CanFinder.Phase.QUIET -> Text("Keep still… $left s", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                CanFinder.Phase.ACT -> Text("$noisy bits change on their own: left out.", style = MaterialTheme.typography.bodySmall)
                CanFinder.Phase.IDLE -> if (!can.listening) Text("Press Listen first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        SectionCard("2. Press and mark") {
            Text(
                "Use the car's button, and tap the matching button here at the same moment. Do it at least 3 times each way, " +
                    "a few seconds apart. Rename the buttons to suit, e.g. Lock and Unlock.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedTextField(labelA, { labelA = it.take(16) }, Modifier.weight(1f), singleLine = true, label = { Text("Button 1") })
                OutlinedTextField(labelB, { labelB = it.take(16) }, Modifier.weight(1f), singleLine = true, label = { Text("Button 2") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Button(enabled = phase == CanFinder.Phase.ACT, onClick = { can.mark(labelA.ifBlank { "On" }) }) { Text(labelA.ifBlank { "On" }) }
                Button(enabled = phase == CanFinder.Phase.ACT, onClick = { can.mark(labelB.ifBlank { "Off" }) }) { Text(labelB.ifBlank { "Off" }) }
                Text("$marks marked", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (phase == CanFinder.Phase.ACT) SectionCard("What followed the presses", action = { TextButton(onClick = { can.resetFind() }) { Text("Start over") } }) {
            if (found.isEmpty()) Text(if (marks == 0) "Nothing yet: mark some presses." else "Nothing changed near the marks yet.", style = MaterialTheme.typography.bodySmall)
            found.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${CanHex.id(c.id)} · byte ${c.byte} bit ${c.bit}", fontFamily = MONO, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "${c.hits}/${c.marks} marks" + (if (c.outside > 0) " · ${c.outside} changes between" else "") +
                                (if (c.consistent) " · same each time" else "") + " · after: " + c.after.entries.joinToString { "${it.key} ${it.value}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (c.hits == c.marks && c.consistent && c.outside == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    TextButton(onClick = { saving = c }) { Text("Save…") }
                }
                HorizontalDivider()
            }
            Text(
                "Best first: changed at every mark, the same way each time, and not in between. A value of several bits " +
                    "(e.g. a fan speed) shows as several bits of one byte: save one and set its length.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    saving?.let { c ->
        val code = CanCode(
            name = "", id = c.id, start = c.position, length = 1,
            values = c.after.entries.associate { it.value.toLong() to it.key }.takeIf { c.consistent }.orEmpty(),
            notes = "Found: ${c.hits}/${c.marks} marks${if (c.outside > 0) ", ${c.outside} changes between" else ""}.",
        )
        CodeDialog(code, title = "Save as a code", onDismiss = { saving = null }) { can.putCode(it); saving = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodesTab(can: CanController, rows: List<CanRow>, modifier: Modifier, onSend: (CanCode, ByteArray) -> Unit) {
    val codes by can.codes.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Pair<CanCode, CanCode?>?>(null) }
    var seenOnly by rememberSaveable { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { can.importCodes(it) } }
    val byId = rows.associateBy { it.id }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionCard("Your codes", action = {
            TextButton(onClick = { editing = CanCode("", 0x000, 0, 1, source = CanCode.ADDED) to null }) { Text("Add…") }
        }) {
            if (codes.isEmpty()) Text("None yet. Find one on the Find tab, add one by hand, or copy a known one below.", style = MaterialTheme.typography.bodySmall)
            codes.forEach { c -> CodeRow(c, byId[c.id]?.data, mine = true, onEdit = { editing = c to c }, onSend = onSend) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(enabled = codes.isNotEmpty(), onClick = { can.exportCodes() }) { Text("Save CSV") }
                OutlinedButton(onClick = { import.launch(arrayOf("text/*", "*/*")) }) { Text("Load CSV…") }
            }
            Text(
                "Kept on the phone. Save CSV puts a copy in Download/${CanController.FOLDER} to share or edit in a spreadsheet; " +
                    "Load CSV adds the codes from one.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        SectionCard("Known Subaru codes", action = {
            FilterChip(seenOnly, onClick = { seenOnly = !seenOnly }, label = { Text("On this bus") })
        }) {
            Text(
                "Worked out by others on similar Subarus (comma.ai's opendbc for 2015 Outback / 2017 Forester, and a 2016 WRX " +
                    "capture). ✓ = seen working on a 2014 EDM STI; the rest are unchecked. Check one against the car, then Copy it to your codes and tick Works on this car.",
                style = MaterialTheme.typography.bodySmall,
            )
            KnownCan.codes.groupBy { it.id }.forEach { (id, list) ->
                val data = byId[id]?.data
                if (seenOnly && data == null) return@forEach
                Text(
                    "${CanHex.id(id)} · ${list.first().message}" + if (data == null && can.listening) " · not on this bus" else "",
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp),
                )
                list.forEach { c -> CodeRow(c, data, mine = false, onEdit = { editing = c.copy(checked = false) to null }, onSend = onSend) }
            }
        }
    }
    editing?.let { (code, old) ->
        CodeDialog(code, title = if (old == null) (if (code.name.isEmpty()) "Add a code" else "Copy to your codes") else "Edit code",
            onDelete = old?.let { { can.deleteCode(it); editing = null } },
            onDismiss = { editing = null }) { can.putCode(it, old); editing = null }
    }
}

@Composable
private fun CodeRow(c: CanCode, data: ByteArray?, mine: Boolean, onEdit: () -> Unit, onSend: (CanCode, ByteArray) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                (if (mine) "${CanHex.id(c.id)} · " else "") + c.name + (if (c.checked) "  ✓" else ""),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                c.where() + (if (c.values.isNotEmpty()) " · " + c.values.entries.joinToString { "${it.key}=${it.value}" } else "") +
                    (if (c.source == KnownCan.WRX16) " · 2016 WRX" else "") + (if (c.notes.isNotEmpty()) " · ${c.notes}" else ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        data?.let { d -> c.text(d)?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontFamily = MONO, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp)) } }
        if (mine && c.values.isNotEmpty()) TextButton(onClick = { onSend(c, data ?: ByteArray(8)) }) { Text("Send…") }
        TextButton(onClick = onEdit) { Text(if (mine) "Edit" else "Copy") }
    }
}

/** Adding, saving or changing a code. */
@Composable
private fun CodeDialog(code: CanCode, title: String, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit, onSave: (CanCode) -> Unit) {
    var name by remember { mutableStateOf(code.name) }
    var id by remember { mutableStateOf(CanHex.id(code.id)) }
    var start by remember { mutableStateOf(code.start.toString()) }
    var length by remember { mutableStateOf(code.length.toString()) }
    var intel by remember { mutableStateOf(code.intel) }
    var signed by remember { mutableStateOf(code.signed) }
    var factor by remember { mutableStateOf(code.factor.toString().removeSuffix(".0")) }
    var offset by remember { mutableStateOf(code.offset.toString().removeSuffix(".0")) }
    var unit by remember { mutableStateOf(code.unit) }
    var values by remember { mutableStateOf(code.values.entries.joinToString("; ") { "${it.key}=${it.value}" }) }
    var notes by remember { mutableStateOf(code.notes) }
    var works by remember { mutableStateOf(code.checked) }
    var problem by remember { mutableStateOf<String?>(null) }
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = {
            TextButton(onClick = {
                val i = CanHex.parseId(id)
                val s = start.toIntOrNull()
                val l = length.toIntOrNull()
                val f = factor.toDoubleOrNull()
                problem = when {
                    name.isBlank() -> "Give it a name."
                    i == null -> "The ID is hex, e.g. 375."
                    s == null || s !in 0..63 -> "The start bit is 0 to 63 (byte × 8 + bit)."
                    l == null || l !in 1..32 -> "The length is 1 to 32 bits."
                    f == null || f == 0.0 -> "The factor is a number other than 0."
                    else -> null
                }
                if (problem == null) onSave(code.copy(
                    name = name.trim(), id = i!!, start = s!!, length = l!!, intel = intel, signed = signed, factor = f!!,
                    offset = offset.toDoubleOrNull() ?: 0.0, unit = unit.trim(),
                    values = values.split(';').mapNotNull { p ->
                        val k = p.substringBefore('=').trim().toLongOrNull() ?: return@mapNotNull null
                        k to p.substringAfter('=').trim()
                    }.toMap(),
                    notes = notes.trim(), checked = works,
                ))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                onDelete?.let { TextButton(onClick = it) { Text("Delete", color = MaterialTheme.colorScheme.error) } }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Driver's door lock") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(id, { id = it }, Modifier.weight(1f), label = { Text("ID (hex)") }, singleLine = true)
                    OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("Start bit") }, singleLine = true, keyboardOptions = num)
                    OutlinedTextField(length, { length = it }, Modifier.weight(1f), label = { Text("Bits") }, singleLine = true, keyboardOptions = num)
                }
                Text("Start bit = byte × 8 + bit, counting from 0; bit 0 is the 01 bit of the byte.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(intel, onClick = { intel = true }, label = { Text("Intel") })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(!intel, onClick = { intel = false }, label = { Text("Motorola") })
                    Spacer(Modifier.width(12.dp))
                    Checkbox(signed, { signed = it }); Text("Signed")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(factor, { factor = it }, Modifier.weight(1f), label = { Text("Factor") }, singleLine = true)
                    OutlinedTextField(offset, { offset = it }, Modifier.weight(1f), label = { Text("Offset") }, singleLine = true)
                    OutlinedTextField(unit, { unit = it }, Modifier.weight(1f), label = { Text("Unit") }, singleLine = true)
                }
                OutlinedTextField(values, { values = it }, label = { Text("Values, e.g. 0=Locked; 1=Unlocked") })
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(works, { works = it }); Text("Works on this car") }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SendTab(can: CanController, id: String, onId: (String) -> Unit, data: String, onData: (String) -> Unit, modifier: Modifier) {
    val sent by can.sent.collectAsStateWithLifecycle()
    val sending by can.sending.collectAsStateWithLifecycle()
    val codes by can.codes.collectAsStateWithLifecycle()
    var interval by rememberSaveable { mutableStateOf(100L) }
    var parked by rememberSaveable { mutableStateOf(false) }
    val holding = remember { AtomicBoolean(false) }
    val parsedId = CanHex.parseId(id)
    val parsedData = CanHex.parseBytes(data)
    val problem = CanSend.problem(parsedId, parsedData, interval, parked, can.rpm())

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp)).padding(10.dp)) {
            Text(
                "Only with the engine off and the car parked, ignition on. Frames sent here reach every module on the bus, " +
                    "the ABS, steering and engine ones too. A module that sends the same ID keeps sending its own, so a copy " +
                    "may only flicker. The OBD and ECU diagnostic IDs (7DF-7EF) can't be sent from here.",
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { parked = !parked }) {
            Checkbox(parked, { parked = it }); Text("Engine off, car parked")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(id, { onId(it.take(8)) }, Modifier.weight(1f), label = { Text("ID (hex)") }, singleLine = true)
            OutlinedTextField(data, { onData(it.take(24)) }, Modifier.weight(2.6f), label = { Text("Bytes (hex)") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MONO))
        }
        // A code with named values sets its bits in the frame.
        parsedId?.let { pid ->
            val mine = codes.filter { it.id == pid && it.values.isNotEmpty() }
            val known = KnownCan.codes.filter { it.id == pid && it.values.isNotEmpty() }
            (mine + known).forEach { c ->
                Text(c.name + if (c.source == CanCode.FOUND || c.source == CanCode.ADDED) "" else " (known)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val base = parsedData ?: can.data(pid) ?: ByteArray(8)
                    c.values.forEach { (raw, label) ->
                        FilterChip(c.raw(base) == raw, onClick = { onData(CanHex.bytes(c.encode(base, raw))) }, label = { Text(label) })
                    }
                }
            }
            if (parsedData == null) can.data(pid)?.let { d ->
                TextButton(onClick = { onData(CanHex.bytes(d)) }) { Text("Use the latest frame on the bus: ${CanHex.bytes(d)}") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Every", Modifier.width(64.dp))
            OutlinedButton(onClick = { interval = (interval - 50).coerceAtLeast(CanSend.MIN_INTERVAL_MS) }) { Text("−") }
            Text("$interval ms", Modifier.width(72.dp), fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { interval = (interval + 50).coerceAtMost(CanSend.MAX_INTERVAL_MS) }) { Text("+") }
        }
        val canSend = problem == null && can.listening
        val ready = canSend && !sending
        // The gesture outlives recompositions: restarting it when sending starts would lose the release.
        val press by rememberUpdatedState {
            if (ready) {
                holding.set(true)
                can.send(parsedId!!, parsedData!!, interval, parked) { holding.get() }
            }
        }
        DisposableEffect(Unit) { onDispose { holding.set(false) } }
        if (parsedId != null && parsedData != null) can.data(parsedId)?.let { now ->
            if (CanSend.sameAsCar(parsedData, now, (codes + KnownCan.codes).filter { it.id == parsedId })) Text(
                "This says the same as the car's own ${CanHex.id(parsedId)} now, so sending it shouldn't change anything. Change a value first.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
            )
        }
        Box(
            Modifier.fillMaxWidth()
                .background(if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        press()
                        try {
                            // Taking every move keeps the page from scrolling or swiping away under the finger.
                            do {
                                val e = awaitPointerEvent()
                                e.changes.forEach { it.consume() }
                            } while (e.changes.any { it.pressed })
                        } finally {
                            holding.set(false)
                        }
                    }
                }
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (sending) "Sending…" else "Hold to send",
                color = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold,
            )
        }
        Text(
            when {
                !can.listening -> "Press Listen first: sending uses the cable, and the list shows what changes."
                problem != null -> problem
                else -> "Sends every $interval ms while held, for up to ${CanSend.MAX_HOLD_MS / 1000} s. Let go to stop; a quick tap sends one or two frames."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (problem != null || !can.listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (sent.isNotEmpty()) SectionCard("Sent") {
            sent.forEach { s ->
                Text("${s.time}  ${CanHex.id(s.id)}  ${CanHex.bytes(s.data)} ×${s.count}", fontFamily = MONO, fontSize = 12.sp)
                Text(s.result, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}
