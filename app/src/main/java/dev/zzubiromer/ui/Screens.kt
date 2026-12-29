package dev.zzubiromer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.zzubiromer.logger.Profile
import androidx.compose.material3.Icon
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.external.ExternalPlugins
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import java.util.Locale

@Composable
fun ConnBadge(conn: ConnState) {
    val (text, color) = when (conn) {
        is ConnState.Connected -> "Connected" to MaterialTheme.colorScheme.primary
        is ConnState.Connecting -> "Connecting…" to MaterialTheme.colorScheme.tertiary
        is ConnState.Waiting -> "Car off" to MaterialTheme.colorScheme.tertiary
        is ConnState.Failed -> "Error" to MaterialTheme.colorScheme.error
        ConnState.Disconnected -> "Offline" to MaterialTheme.colorScheme.outline
    }
    Text(text, color = color, modifier = Modifier.padding(end = 16.dp), style = MaterialTheme.typography.labelLarge)
}

/** The connection's state as a coloured dot with a word, for the narrow bar when held sideways. */
@Composable
fun ConnDot(conn: ConnState) {
    val (text, color) = when (conn) {
        is ConnState.Connected -> "On" to Color(0xFF22C04B)
        is ConnState.Connecting -> "Wait" to Color(0xFFF2B705)
        is ConnState.Waiting -> "Car off" to Color(0xFFF2B705)
        is ConnState.Failed -> "Error" to Color(0xFFFF3B30)
        ConnState.Disconnected -> "Offline" to MaterialTheme.colorScheme.outline
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(text, fontSize = with(LocalDensity.current) { 10.dp.toSp() }, lineHeight = with(LocalDensity.current) { 12.dp.toSp() }, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------
// Connect
// ---------------------------------------------------------------------------------------

@Composable
fun ConnectScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val defName by vm.definitionName.collectAsStateWithLifecycle()
    val protocol by vm.protocol.collectAsStateWithLifecycle()
    val kind by vm.linkKind.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val console by vm.console.collectAsStateWithLifecycle()
    val fastPoll by vm.fastPoll.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importDefinition(uri)
    }
    val keepLog by vm.keepLog.collectAsStateWithLifecycle()
    val defogLog by vm.defogLog.collectAsStateWithLifecycle()
    val busy = conn is ConnState.Connecting || conn is ConnState.Waiting || conn is ConnState.Connected

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The button is at the top, so connecting never needs scrolling.
        SectionCard("Connection", action = {
            when (conn) {
                is ConnState.Connected -> OutlinedButton(onClick = { vm.disconnect() }) { Text("Disconnect") }
                is ConnState.Waiting -> OutlinedButton(onClick = { vm.disconnect() }) { Text("Save and disconnect") }
                is ConnState.Connecting -> Button(enabled = false, onClick = {}) { Text("Connecting…") }
                is ConnState.Failed -> Button(enabled = protocol != null, onClick = { vm.connect() }) { Text("Retry") }
                ConnState.Disconnected -> Button(enabled = protocol != null, onClick = { vm.connect() }) { Text("Connect") }
            }
        }) {
            when (val c = conn) {
                is ConnState.Connected -> {
                    Text("ECU ID: ${c.ecuId}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(c.link, style = MaterialTheme.typography.bodySmall)
                }
                is ConnState.Waiting -> Text(c.message)
                is ConnState.Connecting -> {
                    Text(c.step)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                is ConnState.Failed -> Text(c.message, color = MaterialTheme.colorScheme.error)
                ConnState.Disconnected -> Unit
            }
            if (conn !is ConnState.Disconnected) Spacer(Modifier.height(8.dp))
            LinkKind.entries.forEach { k ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = kind == k, enabled = !busy, onClick = { vm.setLinkKind(k) })
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = kind == k, onClick = null, enabled = !busy)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(k.label, style = MaterialTheme.typography.bodyLarge)
                        Text(k.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (kind == LinkKind.SERIAL_KLINE) KLineAdapterRow(vm, busy)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Fast poll", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "The ECU streams values instead of being asked each time. About twice the " +
                            "samples per second. K-line only.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = fastPoll, onCheckedChange = { vm.setFastPoll(it) })
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Continue log after ignition off", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (keepLog) "The log pauses when the car is switched off and carries on in the same file when " +
                            "it's back on, for up to an hour."
                        else "The log is saved and recording stops when the car is switched off.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = keepLog, onCheckedChange = { vm.setKeepLog(it) })
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Rear defogger starts the log", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (defogLog) "While connected, switching the rear defogger on starts recording the ticked " +
                            "parameters and switching it off saves the log. The Record button still works too."
                        else "Use the rear defogger button in the car to start and stop recording, as in RomRaider.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = defogLog, onCheckedChange = { vm.setDefogLog(it) })
            }
        }

        PluginsCard(vm, online = conn is ConnState.Connected || conn is ConnState.Waiting)

        ProfileCard(vm, busy)

        SectionCard("Logger definition") {
            Text(defName, style = MaterialTheme.typography.bodyLarge)
            protocol?.let { p -> Text("${p.params.count { it !is LoggerParam.External }} SSM parameters", style = MaterialTheme.typography.bodySmall) }
            protocol?.let { Text("${it.dtcs.size} trouble codes", style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { vm.useBuiltInDefinition() }) { Text("Default") }
                Button(enabled = !busy, onClick = { picker.launch(arrayOf("text/xml", "application/xml", "*/*")) }) {
                    Text("+ Logger file")
                }
            }
            Text(
                "Default is RomRaider's ${LoggerEngine.BUILT_IN_DEFINITION}. Use + Logger file to load a " +
                    "different logger_*.xml.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        SectionCard("Log") {
            SelectionContainer {
                Text(
                    if (console.isEmpty()) AnnotatedString("—") else buildAnnotatedString {
                        console.takeLast(40).forEachIndexed { i, line ->
                            if (i > 0) append("\n")
                            // Alarms going off stand out.
                            if (line.drop(10).startsWith("Alarm: ")) withStyle(SpanStyle(color = ALARM_TEXT, fontWeight = FontWeight.Bold)) { append(line) }
                            else append(line)
                        }
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

private val ALARM_TEXT = Color(0xFFFF3B30)

/** Which USB-to-serial adapter is the K-line cable. Only matters with more than one plugged in. */
@Composable
private fun KLineAdapterRow(vm: LoggerEngine, busy: Boolean) {
    val chosen by vm.kLineAdapter.collectAsStateWithLifecycle()
    val adapters by vm.external.adapters.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!busy) vm.external.refreshAdapters() }
    if (busy || (chosen == null && adapters.size < 2)) return
    Box(Modifier.padding(start = 28.dp)) {
        TextButton(onClick = { vm.external.refreshAdapters(); open = true }) {
            Text("Cable: " + (adapters.firstOrNull { it.id == chosen }?.label ?: if (chosen != null) "not plugged in" else "picked by the app"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Let the app pick") }, onClick = { vm.setKLineAdapter(null); open = false })
            adapters.forEach { a -> DropdownMenuItem(text = { Text(a.label) }, onClick = { vm.setKLineAdapter(a.id); open = false }) }
        }
    }
}

/** RomRaider's Plugins menu: external sensors on USB-to-serial adapters. */
@Composable
private fun PluginsCard(vm: LoggerEngine, online: Boolean) {
    val ext = vm.external
    val enabled by ext.enabled.collectAsStateWithLifecycle()
    val adapters by ext.adapters.collectAsStateWithLifecycle()
    val ports by ext.ports.collectAsStateWithLifecycle()
    val status by ext.status.collectAsStateWithLifecycle()
    var all by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { ext.refreshAdapters() }

    SectionCard("Plugins", action = {
        TextButton(onClick = { all = !all }) { Text(if (all) "Hide list" else "Choose…") }
    }) {
        Text(
            "Wideband controllers and gauges on a USB-to-serial adapter, as in RomRaider. Turn yours on, then tick " +
                "its sensors under External sensors on the Parameters page. They're read while the app is connected; " +
                "use a USB hub to plug in the OpenPort and the adapter together.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (adapters.isEmpty()) "No USB-to-serial adapter found." else "Adapters: " + adapters.joinToString { it.label },
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { ext.refreshAdapters() }) { Text("Refresh") }
        }
        val shown = ExternalPlugins.all.filter { all || it.id in enabled }
        if (shown.isEmpty()) Text("None turned on.", style = MaterialTheme.typography.bodyMedium)
        shown.forEach { p ->
            val on = p.id in enabled
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge)
                    val note = when {
                        p.unavailable != null -> p.unavailable
                        !on -> "${p.sensors.size} sensor${if (p.sensors.size == 1) "" else "s"} · ${p.baud} baud"
                        online -> status[p.id] ?: "Starting…"
                        else -> "Starts when you connect."
                    }
                    Text(note, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = on, enabled = p.unavailable == null, onCheckedChange = { ext.setEnabled(p.id, it) })
            }
            if (on && adapters.size > 1) {
                var open by remember { mutableStateOf(false) }
                val chosen = ports[p.id]
                Box {
                    TextButton(onClick = { open = true }) {
                        Text("Adapter: " + (adapters.firstOrNull { it.key == chosen }?.label ?: if (chosen != null) "not plugged in" else "first free one"))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        DropdownMenuItem(text = { Text("First free one") }, onClick = { ext.setPort(p.id, null); open = false })
                        adapters.forEach { a -> DropdownMenuItem(text = { Text(a.label) }, onClick = { ext.setPort(p.id, a.key); open = false }) }
                    }
                }
            }
        }
    }
}

/** Saving everything that's set up under a name, and getting it back. */
@Composable
private fun ProfileCard(vm: LoggerEngine, busy: Boolean) {
    val name by vm.profile.collectAsStateWithLifecycle()
    val note by vm.profileNote.collectAsStateWithLifecycle()
    var saving by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Pair<String, Uri>>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(PickProfile()) { if (it != null) vm.loadProfile(it) }
    LaunchedEffect(saving, loading) { if (saving || loading) list = vm.profiles() }

    SectionCard("Profile") {
        Text(name ?: "None saved or loaded yet", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Saves the connection, parameters, their order and units, alarms, redlines, dial scales and look.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { saving = true }) { Text("Save") }
            OutlinedButton(enabled = !busy, onClick = { loading = true }) { Text("Load") }
        }
        if (busy) Text("Disconnect to load a profile.", style = MaterialTheme.typography.bodySmall)
        note?.let { (ok, text) ->
            Text(text, style = MaterialTheme.typography.bodySmall, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
    }

    val solid = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    if (saving) {
        var text by remember { mutableStateOf(name ?: "My profile") }
        val clean = Profile.cleanName(text)
        val exists = clean != null && list.any { it.first.equals(clean, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { saving = false },
            containerColor = solid,
            title = { Text("Save profile") },
            text = {
                Column {
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Name") }, singleLine = true, isError = clean == null)
                    Text(
                        if (exists) "This replaces the profile \"$clean\"." else "Saved in Download/ZZubiRomer/profiles.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = clean != null, onClick = { saving = false; vm.saveProfile(clean!!) }) { Text(if (exists) "Replace" else "Save") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
    if (loading) {
        AlertDialog(
            onDismissRequest = { loading = false },
            containerColor = solid,
            title = { Text("Load profile") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("This replaces your current settings.", style = MaterialTheme.typography.bodySmall)
                    if (list.isEmpty()) Text("No profiles saved on this phone yet.", modifier = Modifier.padding(vertical = 12.dp))
                    list.forEach { (n, uri) ->
                        Text(
                            n,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { loading = false; vm.loadProfile(uri, n) }.padding(vertical = 12.dp),
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { loading = false; picker.launch(arrayOf("*/*")) }) { Text("Browse…") } },
            dismissButton = { TextButton(onClick = { loading = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun SectionCard(title: String, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

// ---------------------------------------------------------------------------------------
// Parameters
// ---------------------------------------------------------------------------------------

@Composable
fun ParametersScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val protocol by vm.protocol.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val known by vm.known.collectAsStateWithLifecycle()
    val onlyEcu by vm.onlyEcu.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val collapsed by vm.collapsed.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    val all = protocol?.params.orEmpty()
    val filter = if (onlyEcu) supported ?: known?.second else null
    val visible = remember(all, filter, query) {
        all.filter { p ->
            (filter == null || p.id in filter || p is LoggerParam.External) &&
                (query.isBlank() || p.name.contains(query, ignoreCase = true) || p.id.equals(query, ignoreCase = true))
        }.groupBy { it.category }
    }
    val selectedSet = selected.toSet()
    val searching = query.isNotBlank() // a search always shows its matches

    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search parameters") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Only this ECU's parameters", style = MaterialTheme.typography.bodyMedium)
                val note = when {
                    !onlyEcu -> "Showing every parameter in the definition"
                    supported != null -> "Connected ECU ${known?.first.orEmpty()}"
                    known != null -> "Last ECU: ${known?.first}"
                    else -> "Connect once to filter the list"
                }
                Text(note, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = onlyEcu, onCheckedChange = { vm.setOnlyEcu(it) })
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                enabled = supported != null && recording == null && scan !is Job2.Busy,
                onClick = { vm.scanParameters() },
            ) { Text("Scan ECU") }
            Spacer(Modifier.weight(1f))
            val names = visible.keys
            val allClosed = names.isNotEmpty() && names.all { it in collapsed }
            TextButton(enabled = !searching, onClick = { vm.setCollapsed(if (allClosed) collapsed - names else collapsed + names) }) {
                Text(if (allClosed) "Expand all" else "Minimise all")
            }
            TextButton(enabled = recording == null && selected.isNotEmpty(), onClick = { vm.clearSelection() }) { Text("Clear") }
        }
        val status = when (val j = scan) {
            is Job2.Busy -> j.step
            is Job2.Done -> j.value
            is Job2.Failed -> j.message
            Job2.Idle -> null
        }
        Text(
            listOfNotNull(
                "${selected.size} selected",
                if (recording != null) "stop recording to change the selection" else null,
                status,
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            for ((category, params) in visible) {
                val open = searching || category !in collapsed
                item(key = "h_$category") {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(
                                enabled = !searching,
                                onClickLabel = if (open) "Minimise $category" else "Expand $category",
                            ) { vm.setCollapsed(if (open) collapsed + category else collapsed - category) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ticked = params.count { it.id in selectedSet }
                        Text(
                            "$category (${params.size})" + if (ticked > 0) " · $ticked selected" else "",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (open) {
                    items(params, key = { it.id }) { p ->
                        ParamRow(p, p.id in selectedSet, enabled = recording == null) { vm.toggle(p.id) }
                    }
                }
            }
        }
    }
}
@Composable
private fun ParamRow(p: LoggerParam, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(8.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val units = p.conversions.joinToString(" / ") { it.units }.ifBlank { if (p is LoggerParam.Switch) "on/off" else "" }
            Text("${p.id}  $units", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

