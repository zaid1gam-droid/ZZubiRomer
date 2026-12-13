package dev.zzubiromer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.rom.MapUnit
import dev.zzubiromer.core.rom.RomAxis
import dev.zzubiromer.core.rom.RomTable
import dev.zzubiromer.core.rom.TableKind
import dev.zzubiromer.core.rom.TableValues
import dev.zzubiromer.core.rom.UnitChoice
import dev.zzubiromer.core.rom.UnitKind
import dev.zzubiromer.core.rom.hasUnits
import dev.zzubiromer.core.rom.inUnits
import java.util.Locale

/** The ROM editor's card on the Diagnostics tab. */
@Composable
fun RomCard(vm: LoggerEngine) {
    val rom = vm.rom
    val state by rom.state.collectAsStateWithLifecycle()
    val version by rom.version.collectAsStateWithLifecycle()
    val message by rom.message.collectAsStateWithLifecycle()
    val ecuDefName by vm.ecuDefName.collectAsStateWithLifecycle()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(rom::open) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(rom::save) }
    val pickFlash = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) rom.useEcuFlash(it) }
    val flash by rom.ecuFlash.collectAsStateWithLifecycle()
    val flashNames = remember(flash) { rom.ecuFlashNames() }

    SectionCard("ROM editor") {
        Text(
            "Open a ROM file (.bin or .hex) to see and change its maps, as in RomRaider and EcuFlash. " +
                "Save as… corrects the checksums. Read from ECU… copies the ROM out of the car (beta). Flash… compares the ROM with the ECU or test-writes it (beta); " +
                "real writes are for bench testing only, so flash the car with EcuFlash for now.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
        val loaded = state as? RomController.State.Loaded
        // Where the tables come from: RomRaider's ecu_defs.xml, or EcuFlash's metadata files.
        Text(
            if (flash.isEmpty()) "Definitions: RomRaider ($ecuDefName, set under Learning values)"
            else "Definitions: EcuFlash — ${flashNames.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        val unsaved = loaded?.image?.anyChanged == true
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !unsaved, onClick = { pickFlash.launch(arrayOf("text/xml", "application/xml", "*/*")) }) {
                Text(if (flash.isEmpty()) "Use EcuFlash XML…" else "Pick EcuFlash XML…")
            }
            if (flash.isNotEmpty()) TextButton(enabled = !unsaved, onClick = { rom.useRomRaider() }) { Text("Use RomRaider's") }
        }
        if (unsaved) Text("Save or close the ROM before changing definitions.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        else if (flash.isEmpty()) Text(
            "For EcuFlash's definitions, pick your ROM's XML and every file it includes, e.g. AZ1N100M.xml and 32BITBASE.xml " +
                "from EcuFlash's rommetadata folder (copied to the phone).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = { pick.launch(arrayOf("*/*")) }) { Text(if (loaded == null) "Open ROM…" else "Open…") }
            if (loaded != null) {
                OutlinedButton(onClick = {
                    val base = loaded.fileName.substringBeforeLast('.')
                    val ext = if (loaded.image.wasHex) "hex" else "bin"
                    saveAs.launch("${base}_edited.$ext")
                }) { Text("Save as…") }
                TextButton(onClick = { rom.close() }) { Text("Close") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.readRomOpen.value = true }) { Text("Read from ECU…") }
            if (loaded != null) OutlinedButton(onClick = { vm.flashOpen.value = true }) { Text("Flash…") }
        }
        when (val s = state) {
            RomController.State.Empty -> Unit
            is RomController.State.Loading -> {
                Text(s.step, modifier = Modifier.padding(top = 8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            is RomController.State.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            is RomController.State.Loaded -> {
                @Suppress("UNUSED_EXPRESSION") version
                val sums = s.image.checksumErrors()
                Spacer(Modifier.height(8.dp))
                Text("${s.def.xmlId} · ${s.def.car}", style = MaterialTheme.typography.titleSmall)
                Text(s.defName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                Text(
                    "${s.fileName} · ${s.image.size / 1024} KB · ${s.def.tables.size} tables · " + when (sums) {
                        null -> "no checksum table found"
                        0 -> "checksums OK"
                        else -> "$sums checksum(s) to correct on saving"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                if (s.image.anyChanged) Text("Changed — not saved yet", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = if (it.startsWith("Could not")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                TableList(rom, s, version) { rom.openTable.value = it.name }
            }
        }
    }
}

@Composable
private fun TableList(rom: RomController, s: RomController.State.Loaded, version: Int, onOpen: (RomTable) -> Unit) {
    // Kept in the controller, so they're still there after a map's Back and switching tabs.
    val query by rom.query.collectAsStateWithLifecycle()
    val expanded by rom.expanded.collectAsStateWithLifecycle()
    OutlinedTextField(
        value = query, onValueChange = { rom.query.value = it }, singleLine = true,
        label = { Text("Search tables") },
        // Table names aren't words: autocorrect only gets in the way.
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    val q = query.trim()
    val shown = s.def.tables.filter { q.isEmpty() || it.name.contains(q, true) || it.category.contains(q, true) }
    val byCategory = shown.groupBy { it.category }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
    @Suppress("UNUSED_EXPRESSION") version
    byCategory.forEach { (cat, tables) ->
        val isOpen = q.isNotEmpty() || cat in expanded
        val changed = tables.count { s.image.changed(it.address, it.length) }
        Row(
            Modifier.fillMaxWidth().clickable { rom.expanded.value = if (cat in expanded) expanded - cat else expanded + cat }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (isOpen) "▾ " else "▸ ", color = MaterialTheme.colorScheme.primary)
            Text(cat, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            Text(
                "${tables.size}" + if (changed > 0) " · $changed changed" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (changed > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
            )
        }
        if (isOpen) tables.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (s.image.changed(t.address, t.length)) Text("changed ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                Text(shape(t), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
        HorizontalDivider()
    }
}

private fun shape(t: RomTable) = when (t.kind) {
    TableKind.THREE_D -> "${t.sizeX}×${t.sizeY}"
    TableKind.TWO_D -> if (t.y == null) "value" else "${t.sizeY}"
    TableKind.ONE_D -> "value"
    TableKind.SWITCH -> "switch"
}

/** How the cells of a table are laid out on screen: columns along one axis, rows down the other. */
internal class Layout(val t: TableValues) {
    val table = t.table
    val colAxis: RomAxis? = when (table.kind) { TableKind.THREE_D -> table.x; TableKind.TWO_D -> table.y; else -> null }
    val rowAxis: RomAxis? = if (table.kind == TableKind.THREE_D) table.y else null
    val cols = when (table.kind) { TableKind.THREE_D -> table.sizeX; TableKind.TWO_D -> table.sizeY; else -> 1 }
    val rows = if (table.kind == TableKind.THREE_D) table.sizeY else 1
    fun cx(i: Int) = if (table.kind == TableKind.THREE_D) i % cols else 0
    fun cy(i: Int) = when (table.kind) { TableKind.THREE_D -> i / cols; TableKind.TWO_D -> i; else -> 0 }
}

/** A table, shown in place of the Diagnostics tab's cards until Back. */
@Composable
fun MapView(vm: LoggerEngine, s: RomController.State.Loaded, stored: RomTable, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val rom = vm.rom
    val version by rom.version.collectAsStateWithLifecycle()
    val units by rom.units.collectAsStateWithLifecycle()
    val graphOn by rom.graph.collectAsStateWithLifecycle()
    // The table as the definition has it, in the units chosen.
    val table = remember(stored, units) { stored.inUnits(units) }
    val values = remember(table, s) { TableValues(table, s.image) }
    val layout = remember(values) { Layout(values) }
    val graphable = GraphMath.graphable(table)
    val asGraph = graphOn && graphable
    var selected by remember(stored) { mutableStateOf(setOf<Int>()) }
    var anchor by remember(stored) { mutableStateOf<Int?>(null) }
    var pickUnits by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<String?>(null) } // "set" or "percent"

    BackHandler(onBack = onClose)
    // Following the engine on a map: the screen stays on, as on the Dashboard.
    val conn by vm.conn.collectAsStateWithLifecycle()
    val tracingName by rom.tracing.collectAsStateWithLifecycle()
    val awake = conn is ConnState.Connected || conn is ConnState.Waiting || tracingName != null
    val view = LocalView.current
    DisposableEffect(view, awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
    // Phone held sideways: the height is precious, so the axis line goes into About, the trace
    // controls join the title row, and the edit buttons stand in a column beside the map.
    val compact = isCompact()
    val axes = listOfNotNull(
        table.scaling.units.takeIf { it.isNotBlank() },
        layout.colAxis?.let { "across: ${it.name}" + unitsOf(it) },
        layout.rowAxis?.let { "down: ${it.name}" + unitsOf(it) },
    ).joinToString(" · ")
    val traceable = rom.traceable(table) && table.kind != TableKind.SWITCH
    val grid = @Composable { m: Modifier ->
        Box(m) {
            if (asGraph) MapGraph(vm, layout, version, selected,
                onTap = { i -> selected = if (selected == setOf(i)) emptySet() else setOf(i); anchor = i },
                onClear = { selected = emptySet() },
            ) else MapGrid(vm, layout, version, selected,
                onTap = { i -> selected = if (selected == setOf(i)) emptySet() else setOf(i); anchor = i },
                onLong = { i ->
                    val a = anchor ?: i
                    val c0 = minOf(layout.cx(a), layout.cx(i)); val c1 = maxOf(layout.cx(a), layout.cx(i))
                    val r0 = minOf(a / layout.cols, i / layout.cols); val r1 = maxOf(a / layout.cols, i / layout.cols)
                    selected = (r0..r1).flatMap { r -> (c0..c1).map { c -> r * layout.cols + c } }.toSet()
                },
            )
        }
    }
    if (compact) {
        Column(modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text(table.name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (traceable) TraceSwitches(vm, values, compact = true)
                if (graphable) TextButton(onClick = { rom.graph.value = !graphOn }) { Text(if (asGraph) "Table" else "Graph") }
                TextButton(onClick = { about = true }) { Text("About") }
            }
            if (table.kind == TableKind.SWITCH) {
                Text(axes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                SwitchEditor(values, version) { rom.edited() }
                return@Column
            }
            if (traceable) LiveLine(vm, values, compact = true)
            Row(Modifier.weight(1f).padding(top = 2.dp)) {
                grid(Modifier.weight(1f).fillMaxHeight())
                if (selected.isNotEmpty()) EditColumn(values, layout, selected, version,
                    onChange = { rom.edited() },
                    onAsk = { ask = it },
                    onClear = { selected = emptySet() },
                )
            }
        }
    } else {
        Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                Text(table.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (table.description.isNotBlank()) TextButton(onClick = { about = true }) { Text("About") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(axes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                if (stored.hasUnits) TextButton(onClick = { pickUnits = true }) { Text("Units") }
                if (graphable) TextButton(onClick = { rom.graph.value = !graphOn }) { Text(if (asGraph) "Table" else "Graph") }
            }
            if (table.kind == TableKind.SWITCH) {
                SwitchEditor(values, version) { rom.edited() }
                return@Column
            }
            if (traceable) {
                LiveLine(vm, values, compact = false)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TraceSwitches(vm, values, compact = false)
                }
            }
            Spacer(Modifier.height(6.dp))
            grid(Modifier.weight(1f))
            EditBar(values, layout, selected, version, asGraph,
                onChange = { rom.edited() },
                onAsk = { ask = it },
                onClear = { selected = emptySet() },
            )
        }
    }

    if (about) AlertDialog(
        onDismissRequest = { about = false },
        title = { Text(table.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (axes.isNotBlank()) Text(axes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                if (table.description.isNotBlank()) Text(table.description, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { about = false }) { Text("Close") } },
        dismissButton = if (stored.hasUnits) ({ TextButton(onClick = { about = false; pickUnits = true }) { Text("Units") } }) else null,
    )
    if (pickUnits) UnitsDialog(units, onChange = rom::setUnits, onClose = { pickUnits = false })
    ask?.let { kind ->
        NumberDialog(
            title = if (kind == "set") "Set ${selected.size} cell(s) to" else "Change ${selected.size} cell(s) by %",
            onDone = { v ->
                ask = null
                if (v != null) {
                    selected.forEach { i ->
                        val cx = layout.cx(i); val cy = layout.cy(i)
                        values.set(cx, cy, if (kind == "set") v else values.value(cx, cy) * (1 + v / 100))
                    }
                    rom.edited()
                }
            },
        )
    }
}

/** Which units maps are shown in, for all of them. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun UnitsDialog(units: UnitChoice, onChange: (UnitChoice) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Map units") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("For every map. Only what's shown changes: the ROM keeps the same numbers.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { onChange(UnitChoice.METRIC) }) { Text("Metric") }
                    OutlinedButton(onClick = { onChange(UnitChoice.IMPERIAL) }) { Text("Imperial") }
                }
                UnitKind.entries.forEach { kind ->
                    Text(kind.title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(units.units[kind] == null, onClick = { onChange(units.with(kind, null)) }, label = { Text("As defined") })
                        MapUnit.entries.filter { it.kind == kind }.forEach { u ->
                            FilterChip(units.units[kind] == u, onClick = { onChange(units.with(kind, u)) }, label = { Text(u.label) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

private fun unitsOf(a: RomAxis) = a.scaling.units.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()

/** The trace recorder's switch and Clear, in the row they're given. */
@Composable
private fun RowScope.TraceSwitches(vm: LoggerEngine, values: TableValues, compact: Boolean) {
    val rom = vm.rom
    val tracing by rom.tracing.collectAsStateWithLifecycle()
    val table = values.table
    Switch(
        checked = tracing == table.name,
        onCheckedChange = { on -> if (on) rom.startTrace(values) else rom.stopTrace() },
        modifier = if (compact) Modifier.scale(0.8f) else Modifier,
    )
    Text(if (compact) " Record trace " else " Record trace", style = MaterialTheme.typography.bodyMedium,
        modifier = if (compact) Modifier else Modifier.weight(1f))
    val tick by rom.traceTick.collectAsStateWithLifecycle()
    @Suppress("UNUSED_EXPRESSION") tick
    val any = rom.hits(table)?.any { it > 0 } == true
    TextButton(enabled = any, onClick = { rom.saveTraceImage(values) }) { Text(if (compact) "Save" else "Save image") }
    TextButton(onClick = { rom.clearTrace(table) }) { Text(if (compact) "Clear" else "Clear trace") }
}

/** Where the engine is now on the map, or what to log to see it. */
@Composable
private fun LiveLine(vm: LoggerEngine, values: TableValues, compact: Boolean) {
    val rom = vm.rom
    val now by vm.readings.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val selectedIds by vm.selected.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val protocol by vm.protocol.collectAsStateWithLifecycle()
    val table = values.table
    val live = rom.live(values, now)
    val connected = conn is ConnState.Connected
    val names = protocol?.params.orEmpty().associate { it.id to it.name }

    Column(Modifier.padding(top = if (compact) 0.dp else 6.dp)) {
        when {
            !connected -> Text("Connect to see where the engine is on this map.", style = MaterialTheme.typography.bodySmall,
                modifier = if (compact) Modifier.padding(start = 12.dp) else Modifier)
            live.missing.isNotEmpty() -> {
                // For each axis without a value: the next parameter this ECU gives that isn't ticked
                // yet (E32, then P200 if E32 is ticked but not answering), or else what it's waiting for.
                val toAdd = ArrayList<String>()
                val words = live.missing.map { first ->
                    val axis = listOf(table.x, table.y).firstOrNull { rom.candidates(it).firstOrNull() == first }
                    val usable = rom.candidates(axis).filter { supported?.contains(it) != false }.ifEmpty { listOf(first) }
                    val next = usable.firstOrNull { it !in selectedIds }
                    if (next != null) { toAdd += next; "log ${names[next] ?: next} ($next)" }
                    else "waiting for ${names[usable.first()] ?: usable.first()}"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "To follow the engine: " + words.joinToString("; ") + ".",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (toAdd.isNotEmpty()) TextButton(enabled = recording == null, onClick = { toAdd.forEach(vm::toggle) }) { Text("Log it") }
                }
            }
            else -> {
                val ecu = table.logParam?.let { now[it] }?.takeIf { !it.value.isNaN() }
                // In the map's unit where it's a temperature, pressure or speed.
                val ecuText = ecu?.let { r ->
                    val from = MapUnit.of(r.units); val to = MapUnit.of(table.scaling.units)
                    if (from != null && to != null && from.kind == to.kind) "${table.scaling.format(from.to(to, r.value))} ${to.label}" else "${r.text} ${r.units}"
                }
                Text(
                    "Now: ${live.text}" + (ecuText?.let { " · ECU's value $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (compact) Modifier.padding(start = 12.dp) else Modifier,
                )
            }
        }
    }
}

private val CELL_H = 30.dp

@Composable
private fun MapGrid(
    vm: LoggerEngine, layout: Layout, version: Int, selected: Set<Int>,
    onTap: (Int) -> Unit, onLong: (Int) -> Unit,
) {
    val t = layout.t
    val n = layout.cols * layout.rows
    val texts = remember(version, t) { Array(n) { t.text(layout.cx(it), layout.cy(it)) } }
    val changed = remember(version, t) { BooleanArray(n) { t.changed(layout.cx(it), layout.cy(it)) } }
    val colours = remember(version, t) {
        val (lo, hi) = t.range()
        Array(n) { i ->
            val v = t.value(layout.cx(i), layout.cy(i))
            heat(if (hi > lo) ((v - lo) / (hi - lo)).toFloat() else 0.5f)
        }
    }
    val colLabels = remember(version, t) { List(layout.cols) { i -> layout.colAxis?.let { t.axisText(it, i) } ?: if (layout.table.kind == TableKind.THREE_D) "" else "Value" } }
    val rowLabels = remember(version, t) { layout.rowAxis?.let { a -> List(layout.rows) { t.axisText(a, it) } } }
    val longest = (texts.toList() + colLabels).maxOfOrNull { it.length } ?: 4
    val cellW = maxOf(44.dp, (longest * 7.6 + 10).dp)
    val headW = rowLabels?.let { r -> maxOf(44.dp, ((r.maxOfOrNull { it.length } ?: 4) * 7.6 + 10).dp) } ?: 0.dp
    val h = rememberScrollState()
    val v = rememberScrollState()
    val headBg = MaterialTheme.colorScheme.secondaryContainer

    Column {
        Row {
            if (rowLabels != null) Box(Modifier.size(headW, CELL_H))
            Row(Modifier.horizontalScroll(h)) {
                colLabels.forEach { Label(it, cellW, headBg) }
            }
        }
        Row {
            if (rowLabels != null) Column(Modifier.verticalScroll(v)) { rowLabels.forEach { Label(it, headW, headBg) } }
            Box(Modifier.verticalScroll(v).horizontalScroll(h)) {
                Column {
                    for (r in 0 until layout.rows) Row {
                        for (c in 0 until layout.cols) {
                            val i = r * layout.cols + c
                            val bg = colours[i]
                            Box(
                                Modifier.size(cellW, CELL_H).background(bg)
                                    .border(if (i in selected) 2.dp else 0.5.dp, if (i in selected) Color.White else Color.Black.copy(alpha = 0.25f))
                                    .pointerInput(i) { detectTapGestures(onTap = { onTap(i) }, onLongPress = { onLong(i) }) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    texts[i],
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = if (changed[i]) FontWeight.Bold else FontWeight.Normal,
                                    color = if (bg.luminance() > 0.45f) Color.Black else Color.White,
                                    textAlign = TextAlign.Center,
                                    softWrap = false,
                                )
                                if (changed[i]) Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(Color.White).border(0.5.dp, Color.Black))
                            }
                        }
                    }
                }
                TraceOverlay(vm, layout, cellW)
            }
        }
    }
}

@Composable
private fun Label(text: String, width: Dp, bg: Color) {
    Box(Modifier.size(width, CELL_H).background(bg).border(0.5.dp, Color.Black.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
        Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, softWrap = false)
    }
}

/** The recorded trace (cells never visited are dimmed) and the live position (ringed dot). */
@Composable
private fun BoxScope.TraceOverlay(vm: LoggerEngine, layout: Layout, cellW: Dp) {
    val rom = vm.rom
    if (!rom.traceable(layout.table)) return
    val now by vm.readings.collectAsStateWithLifecycle()
    val tick by rom.traceTick.collectAsStateWithLifecycle()
    val conn by vm.conn.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val cw = with(density) { cellW.toPx() }
    val ch = with(density) { CELL_H.toPx() }
    val live = if (conn is ConnState.Connected) rom.live(layout.t, now) else null
    @Suppress("UNUSED_EXPRESSION") tick
    val hits = rom.hits(layout.table)?.takeIf { h -> h.any { it > 0 } }
    Canvas(Modifier.matchParentSize()) {
        if (hits != null) {
            val most = hits.max().toFloat()
            for (r in 0 until layout.rows) for (c in 0 until layout.cols) {
                val k = hits.getOrElse(r * layout.cols + c) { 0 }
                val tl = Offset(c * cw, r * ch)
                if (k == 0) {
                    drawRect(Color.Black.copy(alpha = 0.55f), tl, Size(cw, ch))
                } else {
                    // A thicker outline where the engine spent longer.
                    val w = 1.5f + 3.5f * (k / most)
                    drawRect(Color.White, tl + Offset(w / 2, w / 2), Size(cw - w, ch - w), style = Stroke(w))
                }
            }
        }
        val col = live?.col ?: return@Canvas
        if (layout.rowAxis != null && live.row == null) return@Canvas
        val row = live.row ?: 0.0
        val nc = Math.round(col).toInt(); val nr = Math.round(row).toInt()
        // Bold enough to see from the driver's seat: a thick bright cyan frame (a colour the heat
        // scale never uses) between black lines, reaching a little past the cell.
        val px = density.density
        val grow = 3 * px
        val tl = Offset(nc * cw - grow, nr * ch - grow)
        val sz = Size(cw + 2 * grow, ch + 2 * grow)
        drawRect(Color.Black, tl, sz, style = Stroke(9 * px))
        drawRect(LIVE, tl, sz, style = Stroke(5 * px))
        val centre = Offset(((col + 0.5) * cw).toFloat(), ((row + 0.5) * ch).toFloat())
        drawCircle(Color.Black, 7 * px, centre)
        drawCircle(LIVE, 5 * px, centre)
    }
}

/** The live cell's frame. */
private val LIVE = Color(0xFF00E5FF)

/** EcuFlash's colours: low values blue, through red, to yellow for the highest. */
internal fun heat(t: Float): Color {
    val low = Color(0xFF3A56E8); val mid = Color(0xFFD9483B); val high = Color(0xFFF6D743)
    return if (t < 0.5f) lerp(low, mid, t * 2) else lerp(mid, high, (t - 0.5f) * 2)
}

@Composable
private fun EditBar(
    values: TableValues, layout: Layout, selected: Set<Int>, version: Int, asGraph: Boolean,
    onChange: () -> Unit, onAsk: (String) -> Unit, onClear: () -> Unit,
) {
    val table = values.table
    if (selected.isEmpty()) {
        Text(
            if (asGraph) (if (table.kind == TableKind.THREE_D) "Drag to turn it, pinch to zoom, double-tap to reset. " else "") +
                "Tap a point to " + (if (table.scaling.writable) "change it." else "see its value.")
            else if (table.scaling.writable) "Tap a cell to change it; tap one corner then long-press the other to pick a block."
            else "This table can't be changed (the definition doesn't say how to store values).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 6.dp),
        )
        return
    }
    @Suppress("UNUSED_EXPRESSION") version
    val first = selected.min()
    val fine = table.scaling.fine ?: 1.0
    val coarse = table.scaling.coarse ?: (fine * 10)
    fun bumpAll(d: Double) {
        selected.forEach { values.bump(layout.cx(it), layout.cy(it), d) }
        onChange()
    }
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            if (selected.size == 1) "Selected: ${values.text(layout.cx(first), layout.cy(first))} ${table.scaling.units}"
            else "${selected.size} cells selected",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!table.scaling.writable) return@Column
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { bumpAll(-coarse) }) { Text("−${num(coarse)}") }
            OutlinedButton(onClick = { bumpAll(-fine) }) { Text("−${num(fine)}") }
            OutlinedButton(onClick = { bumpAll(fine) }) { Text("+${num(fine)}") }
            OutlinedButton(onClick = { bumpAll(coarse) }) { Text("+${num(coarse)}") }
            OutlinedButton(onClick = { onAsk("set") }) { Text("Set…") }
            OutlinedButton(onClick = { onAsk("percent") }) { Text("%…") }
            OutlinedButton(onClick = {
                selected.forEach { values.image.revert(table.cellAddress(layout.cx(it), layout.cy(it)), table.type.bytes) }
                onChange()
            }) { Text("Undo") }
            TextButton(onClick = onClear) { Text("Done") }
        }
    }
}

/** The edit buttons in a narrow column beside the map, for a phone held sideways. */
@Composable
private fun EditColumn(
    values: TableValues, layout: Layout, selected: Set<Int>, version: Int,
    onChange: () -> Unit, onAsk: (String) -> Unit, onClear: () -> Unit,
) {
    val table = values.table
    @Suppress("UNUSED_EXPRESSION") version
    val first = selected.min()
    val fine = table.scaling.fine ?: 1.0
    val coarse = table.scaling.coarse ?: (fine * 10)
    fun bumpAll(d: Double) {
        selected.forEach { values.bump(layout.cx(it), layout.cy(it), d) }
        onChange()
    }
    val pad = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
    val m = Modifier.fillMaxWidth().height(36.dp)
    Column(
        Modifier.width(124.dp).fillMaxHeight().padding(start = 6.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (selected.size == 1) values.text(layout.cx(first), layout.cy(first)) else "${selected.size} cells",
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
        if (!table.scaling.writable) {
            Text("Can't be changed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { bumpAll(coarse) }, contentPadding = pad, modifier = Modifier.weight(1f).height(36.dp)) { Text("+${num(coarse)}", maxLines = 1) }
                OutlinedButton(onClick = { bumpAll(fine) }, contentPadding = pad, modifier = Modifier.weight(1f).height(36.dp)) { Text("+${num(fine)}", maxLines = 1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { bumpAll(-coarse) }, contentPadding = pad, modifier = Modifier.weight(1f).height(36.dp)) { Text("−${num(coarse)}", maxLines = 1) }
                OutlinedButton(onClick = { bumpAll(-fine) }, contentPadding = pad, modifier = Modifier.weight(1f).height(36.dp)) { Text("−${num(fine)}", maxLines = 1) }
            }
            OutlinedButton(onClick = { onAsk("set") }, contentPadding = pad, modifier = m) { Text("Set…") }
            OutlinedButton(onClick = { onAsk("percent") }, contentPadding = pad, modifier = m) { Text("%…") }
            OutlinedButton(onClick = {
                selected.forEach { values.image.revert(table.cellAddress(layout.cx(it), layout.cy(it)), table.type.bytes) }
                onChange()
            }, contentPadding = pad, modifier = m) { Text("Undo") }
        }
        TextButton(onClick = onClear, contentPadding = pad, modifier = m) { Text("Done") }
    }
}

private fun num(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toBigDecimal().stripTrailingZeros().toPlainString()

@Composable
private fun NumberDialog(title: String, onDone: (Double?) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton(enabled = text.trim().toDoubleOrNull() != null, onClick = { onDone(text.trim().toDoubleOrNull()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchEditor(values: TableValues, version: Int, onChange: () -> Unit) {
    @Suppress("UNUSED_EXPRESSION") version
    val current = values.switchState()
    Column(Modifier.padding(top = 12.dp)) {
        if (current == null) Text("The ROM's bytes match none of these states.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        values.table.states.forEach { (name, _) ->
            Row(Modifier.fillMaxWidth().clickable { values.setSwitch(name); onChange() }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = name == current, onClick = { values.setSwitch(name); onChange() })
                Text(name)
            }
        }
        if (values.image.changed(values.table.address, values.table.length)) {
            TextButton(onClick = { values.image.revert(values.table.address, values.table.length); onChange() }) { Text("Undo") }
        }
        if (values.table.description.isNotBlank()) {
            Text(values.table.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
