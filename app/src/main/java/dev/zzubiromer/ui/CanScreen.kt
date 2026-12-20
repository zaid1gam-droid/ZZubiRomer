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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.can.CanCode
import dev.zzubiromer.can.CanFinder
import dev.zzubiromer.can.CanHex
import dev.zzubiromer.can.CanReplay
import dev.zzubiromer.can.CanRow
import dev.zzubiromer.can.CanSend
import dev.zzubiromer.can.KnownCan
import dev.zzubiromer.can.ReplaySearch
import dev.zzubiromer.can.SavedFrame
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private enum class CanTab(val label: String) { LIVE("Live"), FIND("Find"), CODES("Codes"), SEND("Send"), REPLAY("Replay") }

private val MONO = FontFamily.Monospace
private val CHANGED = Color(0x66F5A623)

/** The CAN bus page: Live, Find, Codes, Send and Replay. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CanScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val can = vm.can
    val state by can.state.collectAsStateWithLifecycle()
    val message by can.message.collectAsStateWithLifecycle()
    val rate by can.rate.collectAsStateWithLifecycle()
    val rows by can.rows.collectAsStateWithLifecycle()
    val tabIndex by can.tab.collectAsStateWithLifecycle()
    val tab = CanTab.entries[tabIndex]
    val open: (CanTab) -> Unit = { can.tab.value = it.ordinal }
    // The frame to send, filled in from the Live list or a code.
    val sendTo: (Int, ByteArray?) -> Unit = { id, d ->
        can.sendId.value = CanHex.id(id); can.sendData.value = d?.let(CanHex::bytes).orEmpty(); open(CanTab.SEND)
    }
    val compact = isCompact()

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Sideways there's little height: the tabs share this row.
            if (compact) CanTab.entries.forEach { t -> FilterChip(tab == t, onClick = { open(t) }, label = { Text(t.label) }) }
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
        if (!compact) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CanTab.entries.forEach { t -> FilterChip(tab == t, onClick = { open(t) }, label = { Text(t.label) }) }
        }
        when (tab) {
            CanTab.LIVE -> LiveTab(can, rows, Modifier.weight(1f)) { r -> sendTo(r.id, r.data) }
            CanTab.FIND -> FindTab(can, Modifier.weight(1f)) { id, d -> sendTo(id, d) }
            CanTab.CODES -> CodesTab(can, rows, Modifier.weight(1f)) { c, d -> sendTo(c.id, d) }
            CanTab.SEND -> SendTab(can, Modifier.weight(1f))
            CanTab.REPLAY -> ReplayTab(can, Modifier.weight(1f)) { id, d -> sendTo(id, d) }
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
private fun FindTab(can: CanController, modifier: Modifier, onSend: (Int, ByteArray) -> Unit) {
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
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column {
                        Text("${CanHex.id(c.id)} · byte ${c.byte} bit ${c.bit}", fontFamily = MONO, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "${c.hits}/${c.marks} marks" + (if (c.outside > 0) " · ${c.outside} changes between" else "") +
                                (if (c.consistent) " · same each time" else "") + " · after: " + c.after.entries.joinToString { "${it.key} ${it.value}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (c.hits == c.marks && c.consistent && c.outside == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    // The whole frame the car itself sent after each button, not one made up from this bit.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        c.frames.forEach { (label, d) -> TextButton(onClick = { onSend(c.id, d) }) { Text("Send $label…") } }
                        TextButton(onClick = { saving = c }) { Text("Save…") }
                    }
                }
                HorizontalDivider()
            }
            Text(
                "Best first: changed at every mark, the same way each time, and not in between. A value of several bits " +
                    "(e.g. a fan speed) shows as several bits of one byte: save one and set its length. Send opens the whole frame the car sent after that button.",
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
        CodeDialog(code, title = "Save as a code", live = can::data, onDismiss = { saving = null }) { can.putCode(it); saving = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodesTab(can: CanController, rows: List<CanRow>, modifier: Modifier, onSend: (CanCode, ByteArray?) -> Unit) {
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
        CodeDialog(code, title = if (old == null) (if (code.name.isEmpty()) "Add a code" else "Copy to your codes") else "Edit code", live = can::data,
            onDelete = old?.let { { can.deleteCode(it); editing = null } },
            onDismiss = { editing = null }) { can.putCode(it, old); editing = null }
    }
}

@Composable
private fun CodeRow(c: CanCode, data: ByteArray?, mine: Boolean, onEdit: () -> Unit, onSend: (CanCode, ByteArray?) -> Unit) {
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
        if (mine && (c.values.isNotEmpty() || c.single)) TextButton(onClick = { onSend(c, data) }) { Text("Send…") }
        TextButton(onClick = onEdit) { Text(if (mine) "Edit" else "Copy") }
    }
}

/** Adding, saving or changing a code. */
@Composable
private fun CodeDialog(code: CanCode, title: String, live: (Int) -> ByteArray?, onDelete: (() -> Unit)? = null, onDismiss: () -> Unit, onSave: (CanCode) -> Unit) {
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
                // The same thing as whole frames, as the Send tab shows them.
                val shape = run {
                    val i = CanHex.parseId(id); val s = start.toIntOrNull(); val l = length.toIntOrNull()
                    if (i == null || s == null || s !in 0..63 || l == null || l !in 1..32) null else CanCode("", i, s, l, intel)
                }?.takeIf { c -> c.bits().all { it in 0..63 } }
                val car = shape?.let { live(it.id) }
                if (shape != null && car != null) {
                    val named = values.split(';').mapNotNull { p -> p.substringBefore('=').trim().toLongOrNull()?.let { it to p.substringAfter('=').trim() } }
                    Text("As bytes, for the Send tab", style = MaterialTheme.typography.labelLarge)
                    val lines = listOf("now" to car) + (named.ifEmpty { if (shape.single) listOf(0L to "0", 1L to "1") else emptyList() })
                        .take(8).map { (raw, label) -> label to shape.encode(car, raw) }
                    lines.forEach { (label, d) -> Text("${CanHex.bytes(d)}  $label", fontFamily = MONO, fontSize = 12.sp) }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(works, { works = it }); Text("Works on this car") }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SendTab(can: CanController, modifier: Modifier) {
    val id by can.sendId.collectAsStateWithLifecycle()
    val data by can.sendData.collectAsStateWithLifecycle()
    val onId: (String) -> Unit = { can.sendId.value = it }
    val onData: (String) -> Unit = { can.sendData.value = it }
    val sent by can.sent.collectAsStateWithLifecycle()
    val sending by can.sending.collectAsStateWithLifecycle()
    val codes by can.codes.collectAsStateWithLifecycle()
    val interval by can.sendEvery.collectAsStateWithLifecycle()
    var parked by rememberSaveable { mutableStateOf(false) }
    val holding = remember { AtomicBoolean(false) }
    val frames by can.frames.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    val compact = isCompact()
    val parsedId = CanHex.parseId(id)
    val parsedData = CanHex.parseBytes(data)
    val problem = CanSend.problem(parsedId, parsedData, interval, parked, can.rpm())

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!compact) Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp)).padding(10.dp)) {
            Text(
                "Only with the engine off and the car parked, ignition on. Frames sent here reach every module on the bus, " +
                    "the ABS, steering and engine ones too. The car keeps sending its own, so anything you change " +
                    "lasts only while you hold the button. The OBD and ECU diagnostic IDs (7DF-7EF) can't be sent from here.",
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { parked = !parked }) {
            Checkbox(parked, { parked = it }); Text("Engine off, car parked")
            if (compact) Text(
                "Ignition on. Frames reach every module, the ABS, steering and engine ones too.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 12.dp),
            )
        }
        val every: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Every")
                OutlinedButton(onClick = { can.sendEvery.value = (interval - 50).coerceAtLeast(CanSend.MIN_INTERVAL_MS) }) { Text("−") }
                Text("$interval ms", Modifier.width(72.dp), fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { can.sendEvery.value = (interval + 50).coerceAtMost(CanSend.MAX_INTERVAL_MS) }) { Text("+") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(id, { onId(it.take(8)) }, Modifier.weight(1f), label = { Text("ID (hex)") }, singleLine = true)
            OutlinedTextField(data, { onData(it.take(24)) }, Modifier.weight(2.6f), label = { Text("Bytes (hex)") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MONO))
            if (compact) every()
        }
        if (!compact) every()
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
        sent.firstOrNull()?.let { s ->
            Text("Last sent ${s.time}: ${CanHex.id(s.id)} ×${s.count}, ${s.result}", style = MaterialTheme.typography.bodySmall)
        }
        val car = parsedId?.let { can.data(it) }
        if (parsedId != null && car != null) {
            if (parsedData != null && parsedData.size < car.size) Text(
                "The car's ${CanHex.id(parsedId)} has ${car.size} bytes and this has ${parsedData.size}: a module may ignore it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            ) else if (parsedData != null && CanSend.sameAsCar(parsedData, car, (codes + KnownCan.codes).filter { it.id == parsedId })) Text(
                "This says the same as the car's own ${CanHex.id(parsedId)} now, so sending it shouldn't change anything. Change a value first.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = parsedId != null && parsedData != null, onClick = { naming = true }) { Text("Save…") }
            if (car != null) OutlinedButton(onClick = { onData(CanHex.bytes(car)) }) { Text("Car's bytes now") }
            if (car != null && parsedData != null && parsedData.size < car.size)
                OutlinedButton(onClick = { onData(CanHex.bytes(CanSend.fill(parsedData, car))) }) { Text("Fill in the rest") }
        }
        // A code with named values, or a single bit, sets its bits in the frame.
        parsedId?.let { pid ->
            val mine = codes.filter { it.id == pid && (it.values.isNotEmpty() || it.single) }
            val known = KnownCan.codes.filter { it.id == pid && (it.values.isNotEmpty() || it.single) }
            if (mine.isNotEmpty() || known.isNotEmpty()) Text(
                "Tapping a value only changes the bytes above; nothing is sent until you hold the button.",
                style = MaterialTheme.typography.bodySmall,
            )
            (mine + known).forEach { c ->
                Text(c.name + if (c.source == CanCode.FOUND || c.source == CanCode.ADDED) "" else " (known)", style = MaterialTheme.typography.labelLarge)
                if (c.source == KnownCan.STI14 && c.notes.isNotEmpty()) Text(c.notes, style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val base = parsedData ?: can.data(pid) ?: ByteArray(8)
                    c.values.ifEmpty { mapOf(0L to "0", 1L to "1") }.forEach { (raw, label) ->
                        FilterChip(c.raw(base) == raw, onClick = { onData(CanHex.bytes(c.encode(base, raw))) }, label = { Text(label) })
                    }
                }
            }
        }
        SectionCard("Saved frames") {
            (frames + KnownCan.frames).forEach { f ->
                val known = f in KnownCan.frames
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name + if (known) " (known) ✓" else "", style = MaterialTheme.typography.bodyMedium)
                        Text("${CanHex.id(f.id)}  ${f.bytes}", fontFamily = MONO, fontSize = 12.sp)
                    }
                    TextButton(onClick = { onId(CanHex.id(f.id)); onData(f.bytes) }) { Text("Use") }
                    if (!known) TextButton(onClick = { can.deleteFrame(f) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        if (naming && parsedId != null && parsedData != null) {
            var name by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { naming = false }, title = { Text("Save this frame") },
                confirmButton = {
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        can.putFrame(SavedFrame(name.trim(), parsedId, CanHex.bytes(parsedData))); naming = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${CanHex.id(parsedId)}  ${CanHex.bytes(parsedData)}", fontFamily = MONO, fontSize = 13.sp)
                        OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true)
                        if (frames.any { it.name == name.trim() }) Text("Replaces the one with this name.", style = MaterialTheme.typography.bodySmall)
                    }
                },
            )
        }
        if (sent.isNotEmpty()) SectionCard("Sent") {
            sent.forEach { s ->
                Text("${s.time}  ${CanHex.id(s.id)}  ${CanHex.bytes(s.data)} ×${s.count}", fontFamily = MONO, fontSize = 12.sp)
                Text(s.result, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

/** Plays a recording back, and narrows it down to the message the car reacts to. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplayTab(can: CanController, modifier: Modifier, onSend: (Int, ByteArray) -> Unit) {
    val replay by can.replay.collectAsStateWithLifecycle()
    val ids by can.replayIds.collectAsStateWithLifecycle()
    val search by can.search.collectAsStateWithLifecycle()
    val playing by can.playing.collectAsStateWithLifecycle()
    val played by can.played.collectAsStateWithLifecycle()
    val recording by can.recording.collectAsStateWithLifecycle()
    var parked by rememberSaveable { mutableStateOf(false) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { can.loadReplay(it) } }
    // Leaving the tab or the app stops it.
    LifecycleStartEffect(Unit) { onStopOrDispose { can.stopReplay() } }
    val scroll = rememberScrollState()
    // The question is at the end: show it once a replay is done.
    LaunchedEffect(played) { if (played != null) { delay(100); scroll.animateScrollTo(scroll.maxValue) } }

    Column(modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Record the car while you press one of its buttons, play that back, and see if the car does it again. Then halve it until " +
                "one message is left.",
            style = MaterialTheme.typography.bodyMedium,
        )
        SectionCard("1. Record") {
            Text(
                "Press Record, wait 3 s, press the car's button on and off a few times, 3 s apart, then Stop. 15 to 20 s is plenty.",
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recording == null) Button(enabled = can.listening && playing == null, onClick = { can.startRecording() }) { Text("Record") }
                else Button(onClick = { can.stopRecording() }) { Text("Stop · ${String.format(Locale.US, "%,d", recording)}") }
                OutlinedButton(enabled = playing == null && recording == null, onClick = { load.launch(arrayOf("text/*", "*/*")) }) { Text("Load…") }
            }
            if (!can.listening) Text("Press Listen first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            replay?.let { r ->
                Text(
                    "${r.name}: ${String.format(Locale.US, "%,d", r.frames.size)} frames, ${r.lengthMs / 1000} s" +
                        if (r.lengthMs >= CanReplay.MAX_MS - 100) " (only the first minute is used)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        replay?.let { r ->
            SectionCard("2. What to play") {
                if (r.ids.isEmpty()) Text("Nothing in this recording can be played.", style = MaterialTheme.typography.bodySmall)
                r.ids.forEach { id ->
                    val on = id in ids
                    val flip = { can.setReplayIds(if (on) ids - id else ids + id) }
                    Row(Modifier.fillMaxWidth().clickable(enabled = playing == null, onClick = flip), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, onCheckedChange = { flip() }, enabled = playing == null)
                        Text(CanHex.id(id), Modifier.width(56.dp), fontFamily = MONO, fontWeight = FontWeight.Bold)
                        Text(
                            listOfNotNull(KnownCan.codes.firstOrNull { it.id == id }?.message, if (id in r.changing) null else "never changed").joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                val out = r.counts.keys.filter { CanReplay.refused(it) }
                if (out.isNotEmpty()) Text(
                    "Never played, as they're in the ranges used for steering, brakes, engine and diagnostics: " + out.joinToString { CanHex.id(it) } + ".",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        val step = search.lastOrNull()
        if (step != null) SectionCard("3. Play and narrow down", action = {
            if (search.size > 1) TextButton(enabled = playing == null, onClick = { can.restartSearch() }) { Text("Start over") }
        }) {
            val now = step.current
            val nowIds = now.map { it.id }.distinct().sorted()
            when (step.result) {
                ReplaySearch.Result.FOUND -> {
                    val f = now.first()
                    Text("Found it", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text("${CanHex.id(f.id)}  ${CanHex.bytes(f.data)}", fontFamily = MONO)
                    Text("Check it on the Send tab, where you can also save it.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onSend(f.id, f.data) }) { Text("Send…") }
                }
                ReplaySearch.Result.NOTHING -> Text(
                    "No reaction to any of it, so this button probably can't be worked with these messages. Check that the recording " +
                        "has the button being pressed, and that the car wasn't already doing it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ReplaySearch.Result.TOGETHER -> Text(
                    "It reacted to these together but to neither half: " + step.ids.joinToString { CanHex.id(it) } + ". It may need more " +
                        "than one message, or a reaction was missed. Go Back and play that step again.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                null -> {
                    Text(
                        "Step ${search.size}: " + when (step.part) {
                            ReplaySearch.Part.ALL -> "all of it"
                            ReplaySearch.Part.FIRST -> "first half"
                            ReplaySearch.Part.SECOND -> "second half"
                        }, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (nowIds.size > 1) nowIds.joinToString { CanHex.id(it) }
                        else "${CanHex.id(nowIds[0])}, ${now.distinctBy { CanHex.bytes(it.data) }.size} different frame(s)",
                        fontFamily = MONO, fontSize = 13.sp,
                    )
                    Text(
                        "Before each Play, put the car back to how it was (e.g. A/C off), so you can see it change.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { parked = !parked }) {
                        Checkbox(parked, { parked = it }); Text("Engine off, car parked, ignition on")
                    }
                    if (playing == null) Button(enabled = parked && can.listening && recording == null, onClick = { can.play(parked) }) { Text(if (played == null) "Play" else "Play again") }
                    else Button(onClick = { can.stopReplay() }) { Text("Stop playing") }
                    playing?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
                    played?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                        Text("Did the car react?", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { can.answer(true) }) { Text("Yes") }
                            OutlinedButton(onClick = { can.answer(false) }) { Text("No") }
                        }
                    }
                }
            }
            if (search.size > 1) TextButton(enabled = playing == null, onClick = { can.searchBack() }) { Text("Back") }
        }
        Text(
            "If a warning light comes on, stop, and switch the ignition off and on.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
    }
}
