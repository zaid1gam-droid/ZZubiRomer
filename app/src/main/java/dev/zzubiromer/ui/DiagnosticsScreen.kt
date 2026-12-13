package dev.zzubiromer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.logger.DtcStatus
import dev.zzubiromer.logger.LearningResult
import java.util.Locale

@Composable
fun DiagnosticsScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val codes by vm.codes.collectAsStateWithLifecycle()
    val learning by vm.learning.collectAsStateWithLifecycle()
    val ecuDefName by vm.ecuDefName.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val connected = conn is ConnState.Connected

    // A ROM table that's open fills the tab, with the tabs still below it.
    val romState by vm.rom.state.collectAsStateWithLifecycle()
    val openName by vm.rom.openTable.collectAsStateWithLifecycle()
    val rom = romState as? RomController.State.Loaded
    val openTable = rom?.def?.tables?.firstOrNull { it.name == openName }
    // Made before the map takes over, so Back returns to the same place in the list.
    val scroll = rememberScrollState()
    val flashOpen by vm.flashOpen.collectAsStateWithLifecycle()
    val flashing by vm.flash.running.collectAsStateWithLifecycle()
    val readRomOpen by vm.readRomOpen.collectAsStateWithLifecycle()
    if (readRomOpen) {
        ReadRomScreen(vm, onClose = { vm.readRomOpen.value = false }, modifier = modifier)
        return
    }
    if (flashOpen || flashing) {
        FlashScreen(vm, onClose = { vm.flashOpen.value = false }, modifier = modifier)
        return
    }
    if (rom != null && openTable != null) {
        MapView(vm, rom, openTable, onClose = { vm.rom.openTable.value = null }, modifier = modifier)
        return
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importEcuDefinition(uri)
    }

    Column(
        modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!connected) {
            Text(
                "Connect to the ECU first (Connect page). Reading codes and learned values works " +
                    "with the ignition on; the engine can be running or off.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        SectionCard("Trouble codes") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = connected && codes !is Job2.Busy, onClick = { vm.readTroubleCodes() }) { Text("Read codes") }
                OutlinedButton(enabled = connected && codes !is Job2.Busy, onClick = { confirmClear = true }) {
                    Text("Clear codes…")
                }
            }
            Spacer(Modifier.height(8.dp))
            when (val c = codes) {
                Job2.Idle -> Text("Press Read codes to check the ECU.", style = MaterialTheme.typography.bodySmall)
                is Job2.Busy -> {
                    Text(c.step)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                is Job2.Failed -> Text(c.message, color = MaterialTheme.colorScheme.error)
                is Job2.Done -> {
                    SaveButton(saved["codes"]) { vm.saveCodes() }
                    CodeList(c.value)
                }
            }
        }

        SectionCard("Learning values") {
            Text("ECU definition: $ecuDefName", style = MaterialTheme.typography.bodySmall)
            Text(
                "Used for the A/F airflow ranges and the knock-learning table. Import a different " +
                    "ecu_defs.xml if your ROM isn't in the built-in one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { vm.useBuiltInEcuDefinition() }) { Text("Default") }
                OutlinedButton(onClick = { picker.launch(arrayOf("text/xml", "application/xml", "*/*")) }) {
                    Text("Import ecu_defs.xml")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(enabled = connected && learning !is Job2.Busy, onClick = { vm.readLearning() }) {
                Text("Read learning values")
            }
            Spacer(Modifier.height(8.dp))
            when (val l = learning) {
                Job2.Idle -> Unit
                is Job2.Busy -> {
                    Text(l.step)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                is Job2.Failed -> Text(l.message, color = MaterialTheme.colorScheme.error)
                is Job2.Done -> {
                    // Above the tables, so it needn't be scrolled to.
                    SaveButton(saved["learning"]) { vm.saveLearning() }
                    LearningView(l.value)
                }
            }
        }

        RomCard(vm)
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear codes and reset the ECU?") },
            text = {
                Text(
                    "This sends RomRaider's ECU reset. It clears all stored trouble codes AND resets " +
                        "the ECU's learned values (IAM, knock learning, A/F learning, idle). The car may " +
                        "run differently until it relearns.\n\nDo it with the ignition ON and the engine OFF, " +
                        "then turn the ignition off for 10 seconds afterwards."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearTroubleCodes() }) { Text("Reset ECU") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SaveButton(result: String?, onSave: () -> Unit) {
    OutlinedButton(onClick = onSave, modifier = Modifier.padding(top = 4.dp)) { Text("Save") }
    if (result != null) Text(
        result,
        style = MaterialTheme.typography.bodySmall,
        color = if (result.startsWith("Could not")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun CodeList(codes: List<DtcStatus>) {
    if (codes.isEmpty()) {
        Text("No trouble codes set.", color = MaterialTheme.colorScheme.primary)
        return
    }
    Text("${codes.size} code(s) set", style = MaterialTheme.typography.titleSmall)
    codes.forEach { c ->
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Text(c.dtc.name, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c.current) AssistChip(onClick = {}, label = { Text("Current") })
            if (c.stored) AssistChip(onClick = {}, label = { Text("Stored") })
        }
    }
}

@Composable
private fun LearningView(r: LearningResult) {
    r.notes.forEach {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.height(4.dp))
    }

    if (r.vehicleInfo.isNotEmpty()) {
        Text("Vehicle information", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        r.vehicleInfo.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(k, modifier = Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall)
                Text(v, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (r.afRows.isNotEmpty()) {
        Text("A/F learning (airflow ranges, g/s)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
        // RomRaider colours A/F learning: positive (adding fuel) blue, negative (removing) red.
        Grid(
            header = listOf("Bank") + r.afHeaders,
            rows = r.afRows.map { row ->
                row.mapIndexed { i, text ->
                    val v = if (i == 0) null else text.substringBefore(' ').toDoubleOrNull()
                    Cell(text, if (v == null || v == 0.0) null else if (v < 0) NEGATIVE else POSITIVE)
                }
            },
        )
    }

    if (r.flkc.isNotEmpty()) {
        Text(
            "Fine learning knock correction (° of correction) – rows RPM, columns load (g/rev)",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        // Negative = timing pulled by knock: red, as in RomRaider.
        Grid(
            header = listOf("RPM") + r.flkcLoad,
            rows = r.flkc.mapIndexed { i, row ->
                listOf(Cell(r.flkcRpm.getOrElse(i) { "" }, null)) +
                    row.map { v ->
                        val text = String.format(Locale.US, "%.2f", v + 0.0).let { if (it == "-0.00") "0.00" else it }
                        Cell(text, if (text.startsWith("-")) NEGATIVE else null)
                    }
            },
        )
    }
}

private class Cell(val text: String, val color: Color?)

private val NEGATIVE = Color(0xFFE53935)
private val POSITIVE = Color(0xFF1E88E5)

/** Ranges like "0.00 - 5.59" go on two lines, so narrow columns stay tidy. */
private fun twoLines(s: String) = s.replace(" - ", " -\n")

private fun cellStyle(size: Float) = TextStyle(
    fontSize = size.sp, lineHeight = (size + 2).sp, letterSpacing = 0.sp,
    fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
)

/**
 * A table that fills the available width: the text gets smaller (down to [SMALLEST]) until every
 * column fits. Only if that isn't enough do the columns scroll sideways, and then the first one
 * (the row headings) stays in place.
 */
@Composable
private fun Grid(header: List<String>, rows: List<List<Cell>>) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        val room = maxWidth
        val (size, widths) = remember(header, rows, room, density) {
            val columns = header.indices.map { c -> (listOf(header[c]) + rows.mapNotNull { it.getOrNull(c)?.text }).distinct() }
            fun fit(size: Float) = columns.map { texts ->
                val style = cellStyle(size).copy(fontWeight = FontWeight.Bold)
                with(density) { texts.maxOf { measurer.measure(twoLines(it), style).size.width }.toDp() } + CELL_PAD * 2 + 1.dp
            }
            var s = LARGEST
            var w = fit(s)
            while (s > SMALLEST && w.fold(0.dp) { a, b -> a + b } > room) { s -= 0.5f; w = fit(s) }
            val spare = room - w.fold(0.dp) { a, b -> a + b }
            s to if (spare > 0.dp) w.map { it + spare / w.size } else w
        }
        val scroll = rememberScrollState()
        val headBg = MaterialTheme.colorScheme.secondaryContainer
        Column {
            GridRow(header.map { Cell(it, null) }, widths, size, scroll, List(header.size) { headBg }, allBold = true)
            rows.forEachIndexed { r, row ->
                val stripe = if (r % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) else Color.Transparent
                GridRow(row, widths, size, scroll, row.indices.map { if (it == 0) headBg else stripe }, allBold = false)
            }
        }
    }
}

private const val LARGEST = 11f
private const val SMALLEST = 8f
private val CELL_PAD = 2.dp

/** One row: the first cell is fixed, the rest scroll together with the other rows. */
@Composable
private fun GridRow(cells: List<Cell>, widths: List<Dp>, size: Float, scroll: ScrollState, backgrounds: List<Color>, allBold: Boolean) {
    val cell: @Composable (Int) -> Unit = { i ->
        val c = cells[i]
        GridCell(c.text, widths[i], size, bold = allBold || i == 0, background = backgrounds[i], color = c.color)
    }
    Row(Modifier.height(IntrinsicSize.Min)) {
        if (cells.isNotEmpty()) cell(0)
        Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(scroll)) { for (i in 1 until cells.size) cell(i) }
    }
}

@Composable
private fun GridCell(text: String, width: Dp, size: Float, bold: Boolean, background: Color, color: Color?) {
    Box(
        Modifier.width(width).fillMaxHeight().background(background).padding(horizontal = CELL_PAD, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            twoLines(text),
            style = cellStyle(size),
            fontWeight = if (bold || color != null) FontWeight.Bold else FontWeight.Normal,
            color = color ?: MaterialTheme.colorScheme.onSurface,
            softWrap = false,
        )
    }
}