package dev.zzubiromer.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.mutableFloatStateOf
import dev.zzubiromer.R
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The logging notification (with its Disconnect button) needs this on Android 13+.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val engine = applicationContext.engine
        setContent {
            val skin by engine.skin.collectAsStateWithLifecycle()
            ZZubiRomerTheme(skin) { App(engine) }
        }
    }
}

private enum class Tab(val title: String, val icon: ImageVector) {
    CONNECT("Connect", Icons.Filled.Settings),
    PARAMS("Parameters", Icons.Filled.CheckCircle),
    DASH("Dashboard", AppIcons.Dial),
    DIAG("Diagnostics", Icons.Filled.Build),
    PERF("Performance", AppIcons.Helmet),
}

/** ⋮ menu in the title bar for choosing the colour skin. */
@Composable
private fun SkinMenu(vm: LoggerEngine) {
    var open by remember { mutableStateOf(false) }
    val current by vm.skin.collectAsStateWithLifecycle()
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Skin") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Skin",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Skin.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label) },
                    leadingIcon = {
                        RadioButton(selected = s == current, onClick = null)
                    },
                    trailingIcon = {
                        Box(
                            Modifier.size(18.dp).clip(RoundedCornerShape(9.dp))
                                .background(s.swatch)
                        )
                    },
                    onClick = { vm.setSkin(s); open = false },
                )
            }
        }
    }
}

/** The installed version, e.g. "1.4.4". */
@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
}

@Composable
private fun Screen(vm: LoggerEngine, tab: Int, m: Modifier) = when (Tab.entries[tab]) {
    Tab.CONNECT -> ConnectScreen(vm, m)
    Tab.PARAMS -> ParametersScreen(vm, m)
    Tab.DASH -> DashboardScreen(vm, m)
    Tab.DIAG -> DiagnosticsScreen(vm, m)
    Tab.PERF -> PerformanceScreen(vm, m)
}

/** For a phone held sideways: the tabs go down the left, and there's no title bar to take up height. */
@Composable
private fun CompactFrame(vm: LoggerEngine, tab: Int, onTab: (Int) -> Unit, night: Boolean, barColor: Color) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    // An open ROM map gets the whole width; its Back button returns to the tabs.
    val mapOpen by vm.rom.openTable.collectAsStateWithLifecycle()
    val romState by vm.rom.state.collectAsStateWithLifecycle()
    val hideTabs = Tab.entries[tab] == Tab.DIAG &&
        (romState as? RomController.State.Loaded)?.def?.tables?.any { it.name == mapOpen } == true
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Row(
            Modifier.fillMaxSize().then(if (night) Modifier.background(Color.Black) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            if (!hideTabs) Column(
                Modifier.width(88.dp).fillMaxHeight().background(barColor).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { ConnDot(conn) }
                    Box(Modifier.size(40.dp)) { SkinMenu(vm) }
                }
                Text("V${appVersion()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                val labelScale = remember { mutableFloatStateOf(1f) }
                Tab.entries.forEachIndexed { i, t ->
                    val on = tab == i
                    val color = when {
                        night -> if (on) Color(0xFFD9822B) else Color(0xFF5A3A1A)
                        on -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val pill = if (!on) Color.Transparent else if (night) Color(0xFF2A1A0C) else MaterialTheme.colorScheme.secondaryContainer
                    Column(
                        Modifier.fillMaxWidth().selectable(on, role = Role.Tab) { onTab(i) }.padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.clip(RoundedCornerShape(16.dp)).background(pill).padding(horizontal = 18.dp, vertical = 4.dp)) {
                            Icon(t.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                        }
                        FitText(t.title, 12.dp, color, labelScale)
                    }
                }
            }
            Screen(vm, tab, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: LoggerEngine) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val conn by vm.conn.collectAsStateWithLifecycle()
    val skin = LocalSkin.current
    val nightMode by vm.night.collectAsStateWithLifecycle()
    // Night mode darkens everything around the dashboard too.
    val night = nightMode && Tab.entries[tab] == Tab.DASH
    val barColor = if (night) Color.Black else skin.bar
    // The phone's own clock and icons must show up on the skin's bar.
    val window = (LocalContext.current as? Activity)?.window
    val paleBar = !night && skin.scheme.background.luminance() > 0.5f
    SideEffect {
        window?.let {
            val bars = WindowCompat.getInsetsController(it, it.decorView)
            bars.isAppearanceLightStatusBars = paleBar
            bars.isAppearanceLightNavigationBars = paleBar
        }
    }
    SkinBackground(skin) {
    if (isCompact()) {
        CompactFrame(vm, tab, { tab = it }, night, barColor)
        return@SkinBackground
    }
    Scaffold(
        containerColor = if (night) Color.Black else Color.Transparent,
        // Text on the skin's background must use the skin's text colour, not the default black.
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            // The gradient runs from the top of the screen to the stripes, behind the status bar too.
            val sky = skin.top?.takeIf { !night }
            Column(if (sky != null) Modifier.background(Brush.verticalGradient(sky)) else Modifier) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (sky != null) Color.Transparent else barColor,
                        actionIconContentColor = if (night) Color(0xFF7A4A1E) else MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Image(
                                painter = painterResource(if (night) R.drawable.logo_night else skin.logo),
                                contentDescription = "ZZubiRomer",
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                // Fill the space left of the version, status and menu, shrinking if needed.
                                modifier = Modifier.weight(1f, fill = false).heightIn(max = 40.dp),
                            )
                            Text(
                                "V${appVersion()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (night) Color(0xFF7A4A1E) else MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 6.dp, end = 8.dp),
                            )
                        }
                    },
                    actions = {
                        ConnBadge(conn)
                        SkinMenu(vm)
                    },
                )
                if (!night) SkinStripes(skin)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = barColor) {
                val labelScale = remember { mutableFloatStateOf(1f) }
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = null) },
                        // Five tabs: a long name shrinks to fit rather than being cut off.
                        label = { FitText(t.title, 11.dp, scale = labelScale) },
                        colors = if (night) {
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFFD9822B), selectedTextColor = Color(0xFFD9822B),
                                indicatorColor = Color(0xFF2A1A0C),
                                unselectedIconColor = Color(0xFF5A3A1A), unselectedTextColor = Color(0xFF5A3A1A),
                            )
                        } else {
                            NavigationBarItemDefaults.colors()
                        },
                    )
                }
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        Screen(vm, tab, m)
    }
    }
}

/**
 * One line of text that shrinks (to 60 % at most) until it fits its space, instead of being cut off.
 * Texts sharing a [scale] shrink together, so a row of labels stays the same size.
 */
@Composable
private fun FitText(
    text: String, size: androidx.compose.ui.unit.Dp, color: Color = Color.Unspecified,
    scale: androidx.compose.runtime.MutableFloatState = remember { mutableFloatStateOf(1f) },
) {
    var fits by remember(text, size) { mutableStateOf(false) }
    val s = scale.floatValue
    Text(
        text, color = color, maxLines = 1, softWrap = false,
        fontSize = with(LocalDensity.current) { (size * s).toSp() },
        modifier = Modifier.drawWithContent { if (fits) drawContent() },
        onTextLayout = { r ->
            if (r.didOverflowWidth && scale.floatValue > 0.6f) { scale.floatValue = minOf(scale.floatValue, s * 0.92f); fits = false } else fits = true
        },
    )
}