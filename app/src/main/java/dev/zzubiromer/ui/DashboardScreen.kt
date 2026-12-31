package dev.zzubiromer.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import android.os.SystemClock
import dev.zzubiromer.logger.Alarm
import dev.zzubiromer.logger.GaugeRange
import dev.zzubiromer.logger.MinMax
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zzubiromer.core.Conversion
import dev.zzubiromer.core.LoggerParam
import dev.zzubiromer.logger.Reading
import dev.zzubiromer.logger.Redline
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Colours a gauge is drawn with: from the skin by day, dim amber at night. */
internal data class GaugeColors(
    val text: Color,
    val subText: Color,
    val accent: Color,
    val track: Color,
    val warn: Color,
    val card: Color,
    val cardBorder: Color,
)

private val NIGHT = GaugeColors(
    text = Color(0xFFD9822B), subText = Color(0xFF7A4A1E), accent = Color(0xFFB86A22),
    track = Color(0xFF1A1410), warn = Color(0xFFFF3B30), card = Color(0xFF050505), cardBorder = Color(0xFF1C140C),
)

@Composable
private fun dayColors() = GaugeColors(
    text = MaterialTheme.colorScheme.onSurface,
    subText = MaterialTheme.colorScheme.onSurfaceVariant,
    accent = MaterialTheme.colorScheme.primary,
    track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    warn = Color(0xFFFF2A2A),
    card = MaterialTheme.colorScheme.surfaceContainerHighest,
    cardBorder = Color.Transparent,
)

/** [menu]: the app's menu, shown in the top row when the phone is sideways. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(vm: LoggerEngine, modifier: Modifier = Modifier, menu: @Composable () -> Unit = {}) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val protocol by vm.protocol.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val readings by vm.readings.collectAsStateWithLifecycle()
    val rate by vm.rate.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val fastActive by vm.fastPollActive.collectAsStateWithLifecycle()
    val kRate by vm.kRate.collectAsStateWithLifecycle()
    val dials by vm.dials.collectAsStateWithLifecycle()
    val night by vm.night.collectAsStateWithLifecycle()
    val redlines by vm.redlines.collectAsStateWithLifecycle()
    val units by vm.units.collectAsStateWithLifecycle()
    val scales by vm.scales.collectAsStateWithLifecycle()
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    val alarms by vm.alarms.collectAsStateWithLifecycle()
    val graph by vm.graph.collectAsStateWithLifecycle()
    val bigGauges by vm.bigGauges.collectAsStateWithLifecycle()

    // Keep the screen on while the dashboard is showing (e.g. in the car).
    KeepScreenOn(true)
    // Night mode: turn the screen brightness right down while the dashboard is open.
    val activity = LocalContext.current as? Activity
    DisposableEffect(night) {
        setBrightness(activity, if (night) NIGHT_BRIGHTNESS else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        onDispose { setBrightness(activity, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }

    val colors = if (night) NIGHT else dayColors()
    // A skin can give the dials a colour of their own.
    val dialColors = LocalSkin.current.dial?.takeIf { !night }?.let { colors.copy(accent = it) } ?: colors
    // The gauge whose settings are open, and whether they were opened to set an alarm.
    var editing by remember { mutableStateOf<Pair<LoggerParam, Boolean>?>(null) }
    // Reset changes nothing the screen observes when offline, so it redraws by this.
    var resets by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val shareLogs = rememberLauncherForActivityResult(PickLogs()) { shareFiles(context, it) }

    Column(
        modifier.fillMaxSize().then(if (night) Modifier.background(Color.Black) else Modifier)
    ) {
        val compact = isCompact()
        // A car's deck: Disconnect is an icon, and Share is left to the phone.
        val narrow = compact && LocalConfiguration.current.screenWidthDp < 760
        // Header: rate, recording, view and night switches. One slim row when there's little height.
        val status: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                Text(
                    when {
                        compact && conn is ConnState.Waiting -> "Car is off: log paused"
                        compact && conn !is ConnState.Connected -> "Not connected"
                        compact && kRate > 0 -> String.format(Locale.US, "CAN %.0f/s\nK-line %.0f/s", rate, kRate)
                        kRate > 0 -> String.format(Locale.US, "CAN %.1f/s · K-line %.1f/s", rate, kRate)
                        else -> String.format(Locale.US, "%.1f samples/s", rate) + if (fastActive) " · fast" else ""
                    },
                    style = if (narrow) MaterialTheme.typography.labelSmall else if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                    maxLines = if (compact) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.text,
                )
                recording?.let {
                    Text("● REC ${it.rows}${if (narrow) "" else " rows"}", color = colors.warn, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        val share: @Composable () -> Unit = {
            IconButton(onClick = { shareLogs.launch(arrayOf("*/*")) }) {
                Icon(Icons.Filled.Share, contentDescription = "Share logs", tint = colors.text)
            }
        }
        val record: @Composable () -> Unit = record@{
            val pad = if (compact) PaddingValues(horizontal = 14.dp) else ButtonDefaults.ContentPadding
            val nightButton = if (night) ButtonDefaults.buttonColors(containerColor = Color(0xFF3A2410), contentColor = colors.text) else ButtonDefaults.buttonColors()
            // Not connected: connect from here, with the cable chosen on the Connect tab.
            when (conn) {
                ConnState.Disconnected, is ConnState.Failed -> {
                    Button(enabled = protocol != null, onClick = { vm.connect() }, contentPadding = pad, colors = nightButton) {
                        Text(if (conn is ConnState.Failed) "Retry" else "Connect")
                    }
                    return@record
                }
                is ConnState.Connecting -> {
                    Button(enabled = false, onClick = {}, contentPadding = pad) { Text("Connecting…", maxLines = 1) }
                    return@record
                }
                else -> Unit
            }
            if (recording == null) {
                Button(
                    enabled = conn is ConnState.Connected,
                    onClick = { vm.startRecording() },
                    contentPadding = pad,
                    colors = nightButton,
                ) { Text("Record") }
            } else {
                Button(
                    onClick = { vm.stopRecording() },
                    contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.warn, contentColor = Color.White),
                ) { Text("Stop") }
            }
        }
        val switches: @Composable () -> Unit = {
            LabeledSwitch("Graph", graph, night) { vm.setGraph(it) }
            if (!graph) LabeledSwitch("Dials", dials, night) { vm.setDials(it) }
            LabeledSwitch("Night", night, night) { vm.setNight(it) }
        }
        val reset: @Composable (Modifier) -> Unit = { m ->
            TextButton(onClick = { vm.resetData(); resets++ }, modifier = m, contentPadding = PaddingValues(horizontal = if (compact) 6.dp else 12.dp)) {
                Text("Reset", color = colors.text, maxLines = 1)
            }
        }
        // Saves the recording, if there is one, and frees the cable. Kept away from Record.
        val disconnect: @Composable (Modifier) -> Unit = disconnect@{ m ->
            if (conn !is ConnState.Connected && conn !is ConnState.Waiting) return@disconnect
            if (narrow) {
                IconButton(onClick = { vm.disconnect() }, modifier = m) {
                    Icon(AppIcons.Power, contentDescription = "Disconnect", tint = colors.text)
                }
            } else {
                TextButton(onClick = { vm.disconnect() }, modifier = m, contentPadding = PaddingValues(horizontal = if (compact) 6.dp else 12.dp)) {
                    Text("Disconnect", color = colors.text, maxLines = 1)
                }
            }
        }
        if (compact) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                status(Modifier.weight(1f))
                switches()
                reset(Modifier)
                disconnect(Modifier)
                if (!narrow) share()
                record()
                menu()
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                status(Modifier.weight(1f))
                share()
                record()
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                switches()
                reset(Modifier.align(Alignment.CenterVertically))
                disconnect(Modifier.align(Alignment.CenterVertically))
            }
        }
        // Offline, every selected gauge is there to be arranged and set up.
        val online = conn is ConnState.Connected
        val byId = protocol?.params.orEmpty().associateBy { it.id }
        val shown = selected.filter { supported?.contains(it) ?: true }.mapNotNull { byId[it] }
        if (!online && !compact) {
            val w = conn as? ConnState.Waiting
            Text(
                when {
                    w != null -> "Car is off. ${w.message}"
                    conn is ConnState.Connecting -> "Connecting…"
                    graph -> "Not connected. Graphs show the end of the last session. Turn Graph off to set up the gauges."
                    else -> "Not connected. You can arrange and set up the gauges."
                },
                color = colors.subText, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        if (shown.isEmpty()) {
            Text("No parameters selected. Tick some under ⋮, Parameters.", modifier = Modifier.padding(24.dp), color = colors.text)
            return@Column
        }

        if (graph) {
            GraphView(vm, shown, night, colors.text, online, resets)
            return@Column
        }

        val cells = when {
            // Sideways, narrow enough for a whole gauge to fit the height.
            // Two bigger gauges fill the width, so the others go by halves of it.
            compact && shown.size > 1 && shown.any { it.id in bigGauges } -> HalvedCells(if (dials) 124.dp else 150.dp)
            compact -> WideCells(if (dials) COMPACT_DIAL else 150.dp)
            shown.size == 1 -> GridCells.Fixed(1)
            dials -> GridCells.Adaptive(minSize = GAUGE_MIN)
            else -> GridCells.Adaptive(minSize = 160.dp)
        }
        // A gauge is only made bigger where there's room for two side by side.
        val two = shown.size > 1 && (compact || LocalConfiguration.current.screenWidthDp.dp - 12.dp >= (if (dials) GAUGE_MIN else 160.dp) * 2)
        val isBig: (LoggerParam) -> Boolean = { two && it.id in bigGauges }
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight
        GaugeGrid(
            shown, cells,
            onTap = { if (it !is LoggerParam.Switch) vm.cycleUnits(it) },
            onEdit = { editing = it to false },
            onMove = vm::moveGauge,
            onDrop = vm::gaugesMoved,
            big = isBig,
            halves = compact,
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
        ) { p ->
            resets // read, so Reset redraws
            val big = isBig(p)
            val r = readings[p.id]
            // The reading's own units, which lag a moment behind a change of units.
            val conv = r?.conversion ?: p.conversions.getOrNull(units[p.id] ?: 0)
            val key = Redline.key(p.id, r?.units ?: conv?.units.orEmpty())
            val alarm = alarms[key]
            val on = alarm?.enabled == true
            // Nothing warns unless the user set it up.
            val warn = !on && (warnings[key] ?: (redlines[key] != null && alarm == null))
            val line = redlines[key].takeIf { warn }
            val over = when {
                r == null || p is LoggerParam.Switch -> false
                on -> vm.telemetry.alarmShowing(key, SystemClock.elapsedRealtime())
                !warn -> false
                else -> Redline.warn(p.name, r.value, line)
            }
            // An alarm that has gone off stays marked until Reset.
            val latched = p !is LoggerParam.Switch && vm.telemetry.latched(key)
            val zone = if (on) alarm!!.threshold to alarm.above else line?.let { it to true }
            val footer: @Composable () -> Unit = {
                GaugeFooter(vm.telemetry.range(key), conv, alarm, line, latched, colors, night, oneRow = big && dials, onEdit = { editing = p to (alarm == null) }) {
                    if (alarm == null) editing = p to true else vm.setAlarm(key, alarm.copy(enabled = it))
                }
            }
            if (p is LoggerParam.Switch) {
                // On/off switches are a green or red light in both views.
                SwitchLight(p, r, colors, night, square = dials, big = big)
            } else if (dials) {
                DialGauge(
                    p, r, conv,
                    scales[key] ?: GaugeRange.of(p.name, r?.units ?: conv?.units.orEmpty(), conv?.gaugeMin, conv?.gaugeMax, vm.telemetry.range(key)),
                    zone, over, latched, dialColors, night, room.takeIf { big }, footer,
                )
            } else {
                TileGauge(p, r, conv, scales[key] ?: definedScale(conv), over, latched, colors, big, footer)
            }
        }
        }
    }

    editing?.let { (p, forAlarm) ->
        val conv = p.conversions.getOrNull(units[p.id] ?: 0)
        if (p is LoggerParam.Switch) {
            SizeDialog(p, p.id in bigGauges, onSize = { vm.setBigGauge(p.id, it) }, onDismiss = { editing = null })
        } else if (conv == null) {
            editing = null
        } else {
            val key = Redline.key(p.id, conv.units)
            AlarmDialog(
                p, conv, scales[key],
                GaugeRange.of(p.name, conv.units, conv.gaugeMin, conv.gaugeMax, vm.telemetry.range(key)),
                alarms[key], redlines[key], vm.warningOn(key), forAlarm, p.id in bigGauges,
                onSize = { vm.setBigGauge(p.id, it) },
                onScale = { vm.setScale(key, it) },
                onWarning = { vm.setWarning(key, it) },
                onAlarm = { vm.setAlarm(key, it) },
                onRedline = { vm.setRedline(key, it) },
                onDismiss = { editing = null },
            )
        }
    }
}

/** A phone held sideways: plenty of width, little height. */
@Composable
internal fun isCompact(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp > it.screenHeightDp }

/**
 * Columns at least [min] wide, with [SPARE] of the width shared between them rather than making
 * room for one more: bigger gauges, not more of them.
 */
private data class WideCells(val min: Dp) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val n = ((availableSize - SPARE.roundToPx() + spacing) / (min.roundToPx() + spacing)).coerceAtLeast(1)
        val room = availableSize - spacing * (n - 1)
        return List(n) { room / n + if (it < room % n) 1 else 0 }
    }
}

/** An even number of columns (2, 4 or 6), so that a bigger gauge can have exactly half the width. */
private data class HalvedCells(val min: Dp) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val n = ((availableSize + spacing) / (min.roundToPx() + spacing) / 2 * 2).coerceIn(2, 6)
        val room = availableSize - spacing * (n - 1)
        return List(n) { room / n + if (it < room % n) 1 else 0 }
    }
}

private val SPARE = 88.dp
private val COMPACT_DIAL = 136.dp

private const val NIGHT_BRIGHTNESS = 0.08f

private fun setBrightness(activity: Activity?, value: Float) {
    val w = activity?.window ?: return
    val lp = w.attributes
    lp.screenBrightness = value
    w.attributes = lp
}

/** A label with an on/off switch; tapping either toggles it. Amber in night mode. */
@Composable
internal fun LabeledSwitch(label: String, on: Boolean, night: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(48.dp).toggleable(value = on, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (night) NIGHT.text else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(2.dp))
        Switch(
            checked = on,
            onCheckedChange = null, // the whole row toggles
            modifier = Modifier.scale(0.8f),
            colors = if (night) {
                SwitchDefaults.colors(
                    checkedThumbColor = NIGHT.text, checkedTrackColor = Color(0xFF3A2410),
                    checkedBorderColor = NIGHT.subText,
                    uncheckedThumbColor = NIGHT.subText, uncheckedTrackColor = Color.Black,
                    uncheckedBorderColor = NIGHT.subText,
                )
            } else {
                SwitchDefaults.colors()
            },
        )
    }
}

/** Pulses between 1 and 0.35 while [on], so a warning stands out even on a red skin. */
@Composable
private fun pulse(on: Boolean): Float {
    if (!on) return 1f
    val t = rememberInfiniteTransition(label = "redline")
    val a by t.animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(350, easing = LinearEasing), RepeatMode.Reverse),
        label = "redlineAlpha",
    )
    return a
}

// ---- dial ----------------------------------------------------------------------------

/** Colours of a gauge's card: flashing while past its limit, marked if its alarm has gone off. */
@Composable
private fun Modifier.gaugeCard(over: Boolean, latched: Boolean, alpha: Float, c: GaugeColors, round: Int): Modifier {
    val shape = RoundedCornerShape(round.dp)
    val bg = if (over) c.warn.copy(alpha = 0.18f * alpha + 0.08f) else if (latched) c.warn.copy(alpha = 0.20f) else c.card
    return padding(5.dp).fillMaxWidth().background(bg, shape)
        .border(if (over || latched) 2.dp else 1.dp, if (over) c.warn.copy(alpha = alpha) else if (latched) c.warn else c.cardBorder, shape)
}

@Composable
private fun DialGauge(
    p: LoggerParam,
    r: Reading?,
    conv: Conversion?,
    /** Lowest and highest value on the scale. */
    range: Pair<Double, Double>,
    /** The red zone: where it starts, and whether it runs up (true) or down from there. */
    zone: Pair<Double, Boolean>?,
    over: Boolean,
    latched: Boolean,
    c: GaugeColors,
    night: Boolean,
    /** For a gauge with the space of two: the height there is to show it in. */
    bigIn: Dp?,
    footer: @Composable () -> Unit,
) {
    val (min, max) = range
    val value = r?.value ?: Double.NaN
    val red = zone?.let { (v, up) ->
        val f = Redline.fraction(v, min, max)
        if (up) f to 1f else 0f to f
    }?.takeIf { it.second > it.first }
    val alpha = pulse(over)
    val valueColor = if (over) c.warn.copy(alpha = alpha) else if (r?.error != null) c.warn else c.text

    val compact = isCompact()
    val dial: @Composable (Modifier) -> Unit = { m ->
        BoxWithConstraints(m.aspectRatio(1f).padding(if (compact) 3.dp else 6.dp)) {
            val radius = maxWidth / 2
            DialFace(
                if (value.isNaN()) null else Redline.fraction(value, min, max),
                range, red, over, alpha, c, night, Modifier.fillMaxSize(),
            )
            // Value and units in the open gap at the bottom of the scale.
            val text = r?.text ?: "—"
            Column(
                Modifier.align(Alignment.Center).offset(y = radius * 0.68f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text,
                    color = valueColor,
                    fontSize = fixed(radius * if (text.length <= 5) 0.23f else 0.23f * 5 / text.length),
                    lineHeight = fixed(radius * 0.27f),
                    letterSpacing = 0.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false,
                )
                val unit = r?.units ?: conv?.units.orEmpty()
                Text(
                    unit, color = c.subText, fontSize = fixed(radius * if (unit.length <= 12) 0.125f else 0.095f),
                    lineHeight = fixed(radius * 0.14f), letterSpacing = 0.sp, maxLines = 1, softWrap = false,
                )
            }
        }
    }
    if (bigIn != null) {
        BoxWithConstraints(Modifier.gaugeCard(over, latched, alpha, c, 20)) {
            // As wide as the card, unless the name and footer would then be off the screen.
            val under = if (compact) 68.dp else 92.dp
            val size = minOf(maxWidth, maxOf(bigIn - under, maxWidth / 2))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                dial(Modifier.width(size))
                Text(
                    p.name,
                    color = c.text,
                    fontSize = fixed(if (compact) 13.dp else 17.dp),
                    lineHeight = fixed(if (compact) 16.dp else 21.dp),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Box(Modifier.padding(horizontal = if (compact) 8.dp else 12.dp)) { footer() }
            }
        }
        return
    }
    Column(Modifier.gaugeCard(over, latched, alpha, c, 20)) {
        dial(Modifier.fillMaxWidth())
        Text(
            p.name,
            color = c.text,
            fontSize = fixed(if (compact) 11.dp else 13.dp),
            lineHeight = fixed(if (compact) 12.dp else 15.dp),
            fontWeight = FontWeight.Medium,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else 8.dp),
        )
        Column(if (compact) Modifier.padding(horizontal = 6.dp) else Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)) { footer() }
    }
}

/** A text size that ignores the phone's font size setting: the dial's face has no room to grow. */
@Composable
private fun fixed(size: Dp) = with(LocalDensity.current) { size.toSp() }

// ---- lowest/highest and alarm, under every gauge -----------------------------------------

@Composable
private fun GaugeFooter(
    range: MinMax?,
    conv: Conversion?,
    alarm: Alarm?,
    /** The redline in use, if the user should know about it. */
    redline: Double?,
    /** The alarm has gone off since the last Reset. */
    latched: Boolean,
    c: GaugeColors,
    night: Boolean,
    /** Under a big dial there's the width for it all in one row. */
    oneRow: Boolean,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val fmt: (Double?) -> String = { v -> if (v == null) "—" else conv?.format(v) ?: fmtLimit(v) }
    val compact = isCompact()
    if (!oneRow) Row(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 4.dp)) {
        for ((label, v) in listOf("MIN" to range?.min, "MAX" to range?.max)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = c.subText, fontSize = 10.sp, lineHeight = 11.sp)
                // A long number is smaller rather than cut short, which would read as another number.
                Text(fmt(v), color = c.text, softWrap = false, fontSize = if (compact) (if (fmt(v).length > 6) 10.5.sp else 13.sp) else 15.sp, lineHeight = if (compact) 14.sp else 17.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
            }
        }
    }
    val on = alarm?.enabled == true
    val switch = @Composable {
        Switch(
            checked = on,
            onCheckedChange = onToggle,
            modifier = Modifier.scale(0.65f).then(if (compact) Modifier.height(34.dp).width(44.dp) else Modifier),
            colors = if (night) SwitchDefaults.colors(
                checkedThumbColor = NIGHT.text, checkedTrackColor = Color(0xFF3A2410), checkedBorderColor = NIGHT.subText,
                uncheckedThumbColor = NIGHT.subText, uncheckedTrackColor = Color.Black, uncheckedBorderColor = NIGHT.subText,
            ) else SwitchDefaults.colors(),
        )
    }
    val text: @Composable (Modifier) -> Unit = { m ->
        Text(
            if (!on && redline != null) "Redline ${fmt(redline)}" else if (alarm == null) "Set alarm" else (if (latched) "! " else "") + "${if (on) (if (compact) "" else "Alarm ") else "Off: "}${if (alarm.above) ">" else "<"} ${fmt(alarm.threshold)}",
            color = if (latched) c.warn else if (on) c.text else c.subText,
            fontWeight = if (latched) FontWeight.Bold else FontWeight.Normal,
            fontSize = if (compact) 11.sp else 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = m.clickable(onClick = onEdit).padding(vertical = if (compact) 8.dp else 14.dp),
        )
    }
    Row(Modifier.fillMaxWidth(), if (oneRow) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) {
        if (oneRow) for ((label, v) in listOf("MIN" to range?.min, "MAX" to range?.max)) {
            Text(label, color = c.subText, fontSize = 10.sp, maxLines = 1, softWrap = false)
            Text(
                fmt(v), color = c.text, fontSize = if (compact) 13.sp else 16.sp, fontFamily = FontFamily.Monospace,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp, end = if (compact) 10.dp else 12.dp),
            )
        }
        switch()
        text(Modifier.weight(1f, fill = !oneRow))
    }
}

private fun fmtLimit(v: Double): String = when {
    v == Math.floor(v) && kotlin.math.abs(v) < 1e7 -> v.toLong().toString()
    kotlin.math.abs(v) < 1 -> String.format(Locale.US, "%.3f", v).trimEnd('0')
    else -> String.format(Locale.US, "%.1f", v)
}

/** The scale in the definition, if it has one. */
private fun definedScale(conv: Conversion?): Pair<Double, Double>? {
    val min = conv?.gaugeMin ?: return null
    val max = conv.gaugeMax ?: return null
    return if (max > min) min to max else null
}

/** A number as it would be typed. */
private fun plain(v: Double) = if (v == Math.rint(v) && kotlin.math.abs(v) < 1e7) v.toLong().toString() else v.toString()

// ---- switch light ----------------------------------------------------------------------

/** Green circle = on, red = off, grey = no reading. The word is there too, so it isn't colour alone. */
@Composable
private fun SwitchLight(p: LoggerParam, r: Reading?, c: GaugeColors, night: Boolean, square: Boolean, big: Boolean) {
    val state = r?.takeIf { it.error == null && !it.value.isNaN() }?.let { it.value > 0 }
    val light = when (state) {
        true -> if (night) Color(0xFF1B7A35) else Color(0xFF22C04B)
        false -> if (night) Color(0xFF9C1C1C) else Color(0xFFE53030)
        null -> c.track
    }
    val word = when (state) { true -> "ON"; false -> "OFF"; null -> r?.text ?: "—" }
    val box = Modifier.padding(5.dp).fillMaxWidth()
        .then(if (square) Modifier.aspectRatio(if (big) 2f else 1f) else Modifier)
        .background(c.card, RoundedCornerShape(if (square) 20.dp else 16.dp))
        .border(1.dp, c.cardBorder, RoundedCornerShape(if (square) 20.dp else 16.dp))
        .padding(12.dp)
    val circle: @Composable (Int) -> Unit = { d ->
        Box(
            Modifier.size(d.dp).background(light, CircleShape).border(2.dp, c.text.copy(alpha = 0.25f), CircleShape),
        )
    }
    if (square) {
        Column(box, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            circle(if (big && !isCompact()) 104 else 84)
            Text(word, color = c.text, fontWeight = FontWeight.Bold)
            Text(
                p.name, color = c.text, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    } else {
        Column(box) {
            Text(p.name, style = MaterialTheme.typography.labelMedium, color = c.subText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                circle(if (big) 72 else 36)
                Spacer(Modifier.width(10.dp))
                Text(word, color = c.text, fontWeight = FontWeight.Bold, fontSize = if (big) 32.sp else 16.sp)
            }
        }
    }
}

// ---- tile ----------------------------------------------------------------------------

@Composable
private fun TileGauge(
    p: LoggerParam,
    r: Reading?,
    conv: Conversion?,
    scale: Pair<Double, Double>?,
    over: Boolean,
    latched: Boolean,
    c: GaugeColors,
    /** Twice the size, across the space of two. */
    big: Boolean,
    footer: @Composable () -> Unit,
) {
    val alpha = pulse(over)
    Column(Modifier.gaugeCard(over, latched, alpha, c, 16).padding(12.dp)) {
        Text(p.name, style = MaterialTheme.typography.labelMedium, color = c.subText, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        val unitText = r?.units ?: conv?.units.orEmpty()
        val unitsBelow = unitText.length > 8
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                r?.text ?: "—",
                fontSize = if (!big) 30.sp else if ((r?.text ?: "").length <= 6) 60.sp else 44.sp,
                lineHeight = if (big) 64.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                maxLines = 1,
                softWrap = false,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (over) c.warn else if (r?.error != null) c.warn else c.text,
            )
            Spacer(Modifier.width(4.dp))
            if (!unitsBelow) Text(unitText, maxLines = 1, softWrap = false, style = MaterialTheme.typography.bodySmall, color = c.subText, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (unitsBelow) {
            Text(unitText, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = c.subText)
        }
        if (r != null && scale != null && !r.value.isNaN()) {
            LinearProgressIndicator(
                progress = { Redline.fraction(r.value, scale.first, scale.second) },
                color = if (over) c.warn else c.accent,
                trackColor = c.track,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
        footer()
    }
}

// ---- alarm dialog ------------------------------------------------------------------------

/** The parameter's alarm and, while that's off, its redline. */
@Composable
private fun AlarmDialog(
    p: LoggerParam,
    conv: Conversion,
    /** The scale set by the user, and the one used otherwise. */
    scale: Pair<Double, Double>?,
    autoScale: Pair<Double, Double>,
    alarm: Alarm?,
    redline: Double?,
    warnNow: Boolean,
    /** Opened to set an alarm, so it starts switched on. */
    forAlarm: Boolean,
    big: Boolean,
    onSize: (Boolean) -> Unit,
    onScale: (Pair<Double, Double>?) -> Unit,
    onWarning: (Boolean) -> Unit,
    onAlarm: (Alarm) -> Unit,
    onRedline: (Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    val knock = p.name.contains("knock", ignoreCase = true)
    var bigger by remember { mutableStateOf(big) }
    var enabled by remember { mutableStateOf(alarm?.enabled ?: forAlarm) }
    var above by remember { mutableStateOf(alarm?.above ?: !knock) }
    var sound by remember { mutableStateOf(alarm?.sound ?: true) }
    var text by remember { mutableStateOf(alarm?.threshold?.let { t -> if (t == Math.rint(t) && kotlin.math.abs(t) < 1e7) t.toLong().toString() else t.toString() } ?: "") }
    val threshold = Alarm.parseThreshold(text)

    var minText by remember { mutableStateOf(scale?.let { plain(it.first) } ?: "") }
    var maxText by remember { mutableStateOf(scale?.let { plain(it.second) } ?: "") }
    val scaleAuto = minText.isBlank() && maxText.isBlank()
    val newScale = GaugeRange.parse(minText, maxText)
    val scaleOk = scaleAuto || newScale != null
    // A gauge that has no alarm can be saved without one, for instance to set only its scale.
    val alarmOk = !enabled || threshold != null || (alarm == null && text.isBlank())

    var warn by remember { mutableStateOf(warnNow) }
    var redTouched by remember { mutableStateOf(false) }
    var redText by remember { mutableStateOf(redline?.let(::plain) ?: "") }
    val red = Alarm.parseThreshold(redText)
    // A knock warning needs no redline; any other warning does.
    val redOk = enabled || !warn || if (redText.isBlank()) knock else red != null

    AlertDialog(
        onDismissRequest = onDismiss,
        // The skins' cards are see-through; a dialog over moving gauges mustn't be.
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        title = { Text(p.name, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DialogSwitch(BIGGER, bigger) { bigger = it }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                DialogSwitch("Alarm", enabled) { enabled = it }
                if (enabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for ((label, v) in listOf("Above" to true, "Below" to false)) {
                            Row(
                                Modifier.toggleable(above == v, role = Role.RadioButton) { above = v },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = above == v, onClick = { above = v })
                                Text(label)
                                Spacer(Modifier.width(16.dp))
                            }
                        }
                    }
                    NumberField("Threshold", text, conv.units, text.isNotEmpty() && threshold == null) { text = it }
                    DialogSwitch("Beep", sound) { sound = it }
                    if (sound) {
                        Text(
                            "Plays from the phone's speaker, at the media volume.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        "Flashes red${if (sound) " and beeps" else ""} while ${if (above) "above" else "below"} the threshold, " +
                            "and stays highlighted until Reset is pressed.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    DialogSwitch(if (knock) "Redline and knock warning" else "Redline warning", warn) { warn = it }
                    if (warn) {
                        Text(
                            "The gauge flashes red at this value or above, without a beep." +
                                (if (knock) " It also flashes when it goes negative; the redline can be left empty." else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        NumberField("Redline", redText, conv.units, !redOk) { redText = it; redTouched = true }
                    } else {
                        Text("Off: this gauge doesn't warn.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Dial scale", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Automatic: ${fmtLimit(autoScale.first)} to ${fmtLimit(autoScale.second)} ${conv.units}. " +
                        "Enter both ends to set your own.",
                    style = MaterialTheme.typography.bodySmall,
                )
                NumberField("Minimum", minText, conv.units, !scaleOk) { minText = it }
                NumberField("Maximum", maxText, conv.units, !scaleOk) { maxText = it }
                if (!scaleOk) Text(
                    if (minText.isBlank() || maxText.isBlank()) "Enter both, or clear both." else "Maximum must be more than minimum.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(enabled = !scaleAuto, onClick = { minText = ""; maxText = "" }) { Text("Automatic scale") }
            }
        },
        confirmButton = {
            TextButton(
                enabled = alarmOk && scaleOk && redOk,
                onClick = {
                    // Switched off, the last threshold is kept for next time.
                    val t = threshold ?: alarm?.threshold
                    val new = t?.let { Alarm(enabled, above, it, sound) }
                    if (new != null && new != alarm) onAlarm(new)
                    if (bigger != big) onSize(bigger)
                    if (newScale != scale) onScale(newScale)
                    if (redTouched) onRedline(red)
                    if (!enabled && (warn != warnNow || redTouched || new != null)) onWarning(warn)
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val BIGGER = "Increase gauge size"

/** A switch's only setting: how big it is. */
@Composable
private fun SizeDialog(p: LoggerParam, big: Boolean, onSize: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var bigger by remember { mutableStateOf(big) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        title = { Text(p.name, style = MaterialTheme.typography.titleLarge) },
        text = { DialogSwitch(BIGGER, bigger) { bigger = it } },
        confirmButton = { TextButton(onClick = { if (bigger != big) onSize(bigger); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A number, with a button for the sign: many phones' number keypads have no minus key. */
@Composable
private fun NumberField(label: String, value: String, units: String, error: Boolean, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { onChange(if (value.startsWith("-")) value.drop(1) else "-" + value.trimStart('+', ' ')) }) { Text("+/−") }
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            suffix = { Text(units, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            isError = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DialogSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = on, onCheckedChange = null)
    }
}