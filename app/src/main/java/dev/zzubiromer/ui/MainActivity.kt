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
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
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

/** The ⋮ menu: the app's pages and, behind Skins, the colour skins. */
@Composable
private fun AppMenu(vm: LoggerEngine, tab: Int, onTab: (Int) -> Unit, night: Boolean) {
    var open by remember { mutableStateOf(false) }
    var skins by remember { mutableStateOf(false) }
    val current by vm.skin.collectAsStateWithLifecycle()
    val ink = if (night) Color(0xFFD9822B) else MaterialTheme.colorScheme.onSurface
    val colors = MenuDefaults.itemColors(textColor = ink, leadingIconColor = ink, trailingIconColor = ink)
    Box {
        IconButton(onClick = { skins = false; open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = if (night) Color(0xFF7A4A1E) else MaterialTheme.colorScheme.onSurface)
        }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = if (night) Color(0xFF0E0A06) else MenuDefaults.containerColor,
        ) {
            if (!skins) {
                Tab.entries.forEachIndexed { i, t ->
                    val on = i == tab
                    val mark = if (!on) Color.Transparent else if (night) Color(0xFF2A1A0C) else MaterialTheme.colorScheme.secondaryContainer
                    DropdownMenuItem(
                        text = { Text(t.title) },
                        leadingIcon = { Icon(t.icon, contentDescription = null) },
                        onClick = { onTab(i); open = false },
                        colors = colors,
                        modifier = Modifier.background(mark).semantics { selected = on },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Skins") },
                    leadingIcon = { Box(Modifier.size(24.dp).padding(3.dp).clip(CircleShape).background(current.swatch)) },
                    trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    onClick = { skins = true },
                    colors = colors,
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Skins") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Back") },
                    onClick = { skins = false },
                    colors = colors,
                )
                HorizontalDivider()
                Skin.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(s.label) },
                        leadingIcon = { RadioButton(selected = s == current, onClick = null) },
                        trailingIcon = { Box(Modifier.size(18.dp).clip(CircleShape).background(s.swatch)) },
                        onClick = { vm.setSkin(s); open = false },
                        colors = colors,
                    )
                }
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
private fun Screen(vm: LoggerEngine, tab: Int, m: Modifier, menu: @Composable () -> Unit = {}) = when (Tab.entries[tab]) {
    Tab.CONNECT -> ConnectScreen(vm, m)
    Tab.PARAMS -> ParametersScreen(vm, m)
    Tab.DASH -> DashboardScreen(vm, m, menu)
    Tab.DIAG -> DiagnosticsScreen(vm, m)
    Tab.PERF -> PerformanceScreen(vm, m)
}

/**
 * For a phone held sideways: no title bar to take up height. The dashboard has the menu in its own
 * top row, so its gauges get the whole width; the other pages have it in a narrow strip on the right.
 */
@Composable
private fun CompactFrame(vm: LoggerEngine, tab: Int, onTab: (Int) -> Unit, night: Boolean, barColor: Color) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    // An open ROM map gets the whole width; its Back button returns to the strip.
    val mapOpen by vm.rom.openTable.collectAsStateWithLifecycle()
    val romState by vm.rom.state.collectAsStateWithLifecycle()
    val onMap = Tab.entries[tab] == Tab.DIAG &&
        (romState as? RomController.State.Loaded)?.def?.tables?.any { it.name == mapOpen } == true
    val onDash = Tab.entries[tab] == Tab.DASH
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Row(
            Modifier.fillMaxSize().then(if (night) Modifier.background(Color.Black) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Screen(vm, tab, Modifier.weight(1f).fillMaxHeight()) {
                ConnDot(conn)
                AppMenu(vm, tab, onTab, night)
            }
            if (!onMap && !onDash) Column(
                Modifier.width(48.dp).fillMaxHeight().background(barColor),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppMenu(vm, tab, onTab, night)
                ConnDot(conn)
                Text("V${appVersion()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
            }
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
                        AppMenu(vm, tab, { tab = it }, night)
                    },
                )
                if (!night) SkinStripes(skin)
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        Screen(vm, tab, m)
    }
    }
}
