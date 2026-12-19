package dev.zzubiromer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.logger.CarProfile
import dev.zzubiromer.logger.DynoCalc
import dev.zzubiromer.logger.DynoCompare
import dev.zzubiromer.logger.PerfUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceScreen(vm: LoggerEngine, modifier: Modifier = Modifier) {
    val perf = vm.perf
    val conn by vm.conn.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val live by perf.live.collectAsStateWithLifecycle()
    val slip by perf.slip.collectAsStateWithLifecycle()
    val dyno by perf.dyno.collectAsStateWithLifecycle()
    val note by perf.note.collectAsStateWithLifecycle()
    val saved by perf.saved.collectAsStateWithLifecycle()
    val dynoProblem by perf.dynoProblem.collectAsStateWithLifecycle()
    val cars by perf.cars.collectAsStateWithLifecycle()
    val carName by perf.carName.collectAsStateWithLifecycle()
    val gear by perf.gear.collectAsStateWithLifecycle()
    val metric by perf.metric.collectAsStateWithLifecycle()
    val sae by perf.sae.collectAsStateWithLifecycle()
    val afrSource by perf.afrSource.collectAsStateWithLifecycle()
    val pluginsOn by vm.external.enabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Open: the picker starts in the performance folder, and the file picked opens in its own app.
    val openSaved = rememberLauncherForActivityResult(PickPerformance()) { uri -> uri?.let { viewFile(context, it) } }
    val compareRuns by perf.compare.collectAsStateWithLifecycle()
    val compareAvg by perf.compareAverage.collectAsStateWithLifecycle()
    val pickRuns = rememberLauncherForActivityResult(PickDynoRuns()) { perf.addCompare(it) }
    val online = conn is ConnState.Connected
    val protocol by vm.protocol.collectAsStateWithLifecycle()
    // Not connected: say so under the card's heading, with a button to connect from here.
    val connectFirst: @Composable () -> Unit = {
        if (!online) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            Text("Connect first.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            when (conn) {
                is ConnState.Connecting -> Button(enabled = false, onClick = {}) { Text("Connecting…") }
                is ConnState.Waiting -> Unit
                else -> Button(enabled = protocol != null, onClick = { vm.connect() }) { Text(if (conn is ConnState.Failed) "Retry" else "Connect") }
            }
        }
    }
    var editing by remember { mutableStateOf<CarProfile?>(null) }
    var creating by remember { mutableStateOf(false) }
    val car = cars.firstOrNull { it.name == carName } ?: cars.first()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Use on a track or closed road only, and let a passenger handle the phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        note?.let { (ok, text) ->
            Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        }

        // While a run is armed: the readings that matter, large.
        if (live.mode != PerfMode.NONE) {
            SectionCard(if (live.mode == PerfMode.TIMER) "Timer armed" else "Road dyno armed", action = {
                Button(onClick = { perf.cancel() }) { Text(if (live.mode == PerfMode.DYNO) "Stop" else "Cancel") }
            }) {
                Text(live.status, style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Big(if (live.kmh.isNaN()) "—" else "%.0f".format(Locale.US, live.kmh), "km/h")
                    if (live.mode == PerfMode.TIMER) {
                        Big("%.2f".format(Locale.US, live.elapsed), "s")
                        Big("%.0f".format(Locale.US, live.distance), "m")
                    } else {
                        Big(if (live.rpm.isNaN()) "—" else "%.0f".format(Locale.US, live.rpm), "rpm")
                    }
                }
                Text(
                    "Only the values the run needs are read while it's armed, so they come as fast as possible.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        SectionCard("Car") {
            var open by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { open = true }) {
                    Text(car.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${car.massKg.toInt()} kg with driver · ${car.tyre} · ${car.gears.size} gears · final ${car.finalDrive}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        cars.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { perf.selectCar(c.name); open = false }) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { open = true }, enabled = cars.size > 1) { Text("Change") }
                OutlinedButton(onClick = { editing = car; creating = false }) { Text("Edit") }
                OutlinedButton(onClick = { editing = car.copy(name = car.name + " copy"); creating = true }) { Text("New") }
            }
            Text(
                "The dyno needs the car's weight, tyres and gearing. Car profiles are also kept in your saved profiles.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
            )
        }

        SectionCard("0-100 km/h · 0-60 mph · quarter mile", action = {
            Button(enabled = online && live.mode == PerfMode.NONE, onClick = { perf.armTimer(supported) }) { Text("Arm") }
        }) {
            connectFirst()
            Text(
                "Arm, stop the car, then launch. Timing starts as the car moves and ends at the quarter mile, or when " +
                    "the car slows down. Speed comes from the ECU. The strip times use a 1 ft rollout, as at a drag strip.",
                style = MaterialTheme.typography.bodySmall,
            )
            slip?.let { r ->
                Spacer(Modifier.height(8.dp))
                val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, r, carName) {
                    value = withContext(Dispatchers.Default) { PerfSheets.slip(context, r, car.name).asImageBitmap() }
                }
                picture?.let { Image(it, "Time slip", Modifier.fillMaxWidth(0.75f).align(Alignment.CenterHorizontally), contentScale = ContentScale.FillWidth) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    val done = r in saved
                    OutlinedButton(enabled = !done, onClick = { perf.saveSlip { } }) { Text(if (done) "Saved" else "Save") }
                    Button(onClick = { perf.saveSlip { uri -> uri?.let { shareFiles(context, listOf(it)) } } }) { Text("Share") }
                    OutlinedButton(onClick = { openSaved.launch(arrayOf("*/*")) }) { Text("Open") }
                }
            }
        }

        SectionCard("Road dyno", action = {
            Button(enabled = online && live.mode == PerfMode.NONE, onClick = { perf.armDyno(supported, pluginsOn) }) { Text("Arm") }
        }) {
            connectFirst()
            Text(
                "Arm, pick a gear (3rd or 4th is best), slow to about 2500 rpm, then hold full throttle to near the " +
                    "limiter and lift. Use a flat road with no wind; a run each way and averaging them helps. Full throttle " +
                    "is judged by the accelerator pedal.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Gear", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(gear == 0, onClick = { perf.setGear(0) }, label = { Text("Auto") })
                car.gears.indices.forEach { i -> FilterChip(gear == i + 1, onClick = { perf.setGear(i + 1) }, label = { Text("${i + 1}") }) }
            }
            // Wideband plugins turned on (and the one chosen, even if it's since been turned off).
            val widebands = PerfController.widebands().filter { it.plugin in pluginsOn || it.id == afrSource }
            if (widebands.isNotEmpty()) {
                Text("A/F ratio from", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(widebands.none { it.id == afrSource }, onClick = { perf.setAfrSource("") }, label = { Text("ECU front sensor") })
                    widebands.forEach { w -> FilterChip(afrSource == w.id, onClick = { perf.setAfrSource(w.id) }, label = { Text(w.name) }) }
                }
                Text(
                    "The ECU's front sensor can't read richer than about 11.1, so under boost a wideband shows the real mixture.",
                    style = MaterialTheme.typography.bodySmall,
                )
                widebands.firstOrNull { it.id == afrSource && it.plugin !in pluginsOn }?.let {
                    Text("Its plugin is turned off: turn it on under Plugins on the Connect page.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("kW and Nm (off: hp and lb-ft)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(metric, { perf.setMetric(it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SAE correction", style = MaterialTheme.typography.bodyMedium)
                    Text("To standard air, using intake temperature and air pressure.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(sae, { perf.setSae(it) })
            }
            dynoProblem?.let { msg ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Last pull: $msg", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Text("The Log on the Connect page says why the pull ended. Save its readings to see it, or to send them.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { perf.saveReadings() }, modifier = Modifier.padding(top = 4.dp)) { Text("Save readings") }
            }
            dyno?.let { r ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                val p = if (metric) "%.1f kW".format(Locale.US, r.peakKw) else "%.1f whp".format(Locale.US, DynoCalc.hp(r.peakKw))
                val t = if (metric) "%.0f Nm".format(Locale.US, r.peakNm) else "%.0f lb-ft".format(Locale.US, DynoCalc.lbft(r.peakNm))
                Text("$p @ ${r.peakKwRpm.toInt()} rpm   ·   $t @ ${r.peakNmRpm.toInt()} rpm", fontWeight = FontWeight.Bold)
                val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, r, metric) {
                    value = withContext(Dispatchers.Default) { PerfSheets.dyno(context, r, metric).asImageBitmap() }
                }
                picture?.let { Image(it, "Dyno sheet", Modifier.fillMaxWidth().padding(top = 6.dp), contentScale = ContentScale.FillWidth) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    val done = (r to metric) in saved
                    OutlinedButton(enabled = !done, onClick = { perf.saveDyno { } }) { Text(if (done) "Saved" else "Save") }
                    Button(onClick = { perf.saveDyno { uri -> uri?.let { shareFiles(context, listOf(it)) } } }) { Text("Share") }
                    OutlinedButton(onClick = { openSaved.launch(arrayOf("*/*")) }) { Text("Open") }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Compare pulls", fontWeight = FontWeight.Bold)
                    Text("Up to ${DynoCompare.MAX} saved pulls on one chart: before and after a change, or a run each way.", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(enabled = compareRuns.size < DynoCompare.MAX, onClick = { pickRuns.launch(arrayOf("*/*")) }, modifier = Modifier.padding(start = 8.dp)) {
                    Text(if (compareRuns.isEmpty()) "Compare…" else "Add pull…")
                }
            }
            if (compareRuns.isEmpty()) {
                Text("Pick the zzubiromerDyno_….csv files saved with each sheet.", style = MaterialTheme.typography.bodySmall)
            } else {
                val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, compareRuns, compareAvg, metric) {
                    value = withContext(Dispatchers.Default) { PerfSheets.compare(context, compareRuns, perf.compareAverageRun(), metric).asImageBitmap() }
                }
                picture?.let { Image(it, "Compare sheet", Modifier.fillMaxWidth().padding(top = 6.dp), contentScale = ContentScale.FillWidth) }
                compareRuns.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label + (if (r === compareRuns.first()) "  (base)" else ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { perf.removeCompare(r) }) { Text("Remove") }
                    }
                }
                if (compareRuns.size >= 2 && DynoCompare.average(compareRuns) == null) {
                    Text("These pulls share too little rpm to average.", style = MaterialTheme.typography.bodySmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (compareRuns.size >= 2) FilterChip(compareAvg, onClick = { perf.setCompareAverage(!compareAvg) }, label = { Text("Average") })
                    val done = Triple(compareRuns, perf.compareAverageRun() != null, metric) in saved
                    OutlinedButton(enabled = !done, onClick = { perf.saveCompare { } }) { Text(if (done) "Saved" else "Save picture") }
                    Button(onClick = { perf.saveCompare { uri -> uri?.let { shareFiles(context, listOf(it)) } } }) { Text("Share") }
                    TextButton(onClick = { perf.clearCompare() }) { Text("Close") }
                }
            }
            Text(
                "An estimate from rpm, gearing and the car profile, so weight, tyres and gearing matter. It isn't a chassis dyno.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pictures and readings are saved in Download/ZZubiRomer/performance.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { openSaved.launch(arrayOf("*/*")) }, modifier = Modifier.padding(start = 8.dp)) { Text("Open") }
        }
    }

    editing?.let { c ->
        CarDialog(
            c, creating, canDelete = !creating && cars.size > 1, names = cars.map { it.name },
            onSave = { perf.saveCar(it, if (creating) null else c.name); editing = null },
            onDelete = { perf.deleteCar(c.name); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun Big(value: String, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text(unit, style = MaterialTheme.typography.bodySmall)
    }
}

/** Editing a car profile. Numbers accept a decimal comma. */
@Composable
private fun CarDialog(
    car: CarProfile, creating: Boolean, canDelete: Boolean, names: List<String>,
    onSave: (CarProfile) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
) {
    fun n(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else v.toString()
    var name by remember { mutableStateOf(car.name) }
    var mass by remember { mutableStateOf(n(car.massKg)) }
    var tyre by remember { mutableStateOf(car.tyre) }
    var gears by remember { mutableStateOf(car.gears.joinToString(", ") { n(it) }) }
    var final by remember { mutableStateOf(n(car.finalDrive)) }
    var cd by remember { mutableStateOf(n(car.cd)) }
    var area by remember { mutableStateOf(n(car.areaM2)) }
    var crr by remember { mutableStateOf(n(car.rollingResistance)) }
    var loss by remember { mutableStateOf(n(car.lossPercent)) }
    var speed by remember { mutableStateOf(n(car.speedCorrection)) }
    fun d(s: String) = s.trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN
    val built = CarProfile(
        name.trim(), d(mass), tyre.trim(),
        gears.split(Regex("[\\s;/]+|,(?=\\s)|,(?=\\d+\\.)")).mapNotNull { it.trim().replace(',', '.').toDoubleOrNull() },
        d(final), d(cd), d(area), d(crr), d(loss), d(speed),
    )
    val problems = buildList {
        if (built.name.isEmpty() || built.name.contains(';')) add("Give the car a name")
        if (creating && names.any { it.equals(built.name, true) }) add("There's already a car with that name")
        addAll(built.problems())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        title = { Text(if (creating) "New car" else "Edit car") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable fun field(label: String, value: String, hint: String, number: Boolean = true, set: (String) -> Unit) =
                    OutlinedTextField(
                        value, set, label = { Text(label) }, supportingText = { Text(hint) }, singleLine = true,
                        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
                        modifier = Modifier.fillMaxWidth(),
                    )
                field("Name", name, "", number = false) { name = it }
                field("Weight with driver and fuel (kg)", mass, "The kerb weight plus people and fuel") { mass = it }
                field("Tyre size", tyre, "As on the tyre, e.g. 245/40R18", number = false) { tyre = it }
                field("Gear ratios", gears, "1st to top, separated by spaces, e.g. 3.636 2.375 1.761", number = false) { gears = it }
                field("Final drive", final, "e.g. 3.900") { final = it }
                field("Drag coefficient (Cd)", cd, "About 0.30 to 0.40 for most cars") { cd = it }
                field("Frontal area (m²)", area, "About 2.0 to 2.4 for a small car") { area = it }
                field("Rolling resistance", crr, "About 0.012 to 0.015 on tarmac") { crr = it }
                field("Drivetrain loss (%)", loss, "For the engine estimate: about 15 for 2WD, 20 to 25 for AWD") { loss = it }
                field("Speed correction (%)", speed, "If the ECU's speed reads low, a positive number") { speed = it }
                Text(
                    "Figures that are only estimates make the dyno an estimate too: weight and gearing matter most.",
                    style = MaterialTheme.typography.bodySmall,
                )
                problems.firstOrNull()?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = problems.isEmpty(), onClick = { onSave(built) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Suppress("unused") private val keepUnits = PerfUnits
