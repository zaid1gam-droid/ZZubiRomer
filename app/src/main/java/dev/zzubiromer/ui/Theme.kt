package dev.zzubiromer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.zzubiromer.R

/**
 * A skin: colours for the controls, plus the background, title bar and racing stripes
 * that give each one its character.
 */
enum class Skin(
    val label: String,
    val scheme: ColorScheme,
    /** Background gradient, top to bottom. */
    val background: List<Color>,
    /** Title bar and bottom bar colour. */
    val bar: Color,
    /** Stripes drawn under the title bar, top to bottom: colour to height in dp. */
    val stripes: List<Pair<Color, Int>>,
    /** Draw a carbon-fibre weave over the background. */
    val carbon: Boolean = false,
    /** Colour shown in the skin menu. */
    val swatch: Color,
    /** The logo in this skin's colours, with a see-through background. */
    val logo: Int,
    /** Title bar's colours from the top of the screen down, if not plain [bar]. */
    val top: List<Color>? = null,
    /** Colour of the dials' arc and hub, if not the main colour. */
    val dial: Color? = null,
) {
    /** Light blue sky with blue lettering. */
    DEFAULT(
        "Default",
        scheme = lightColorScheme(
            primary = Color(0xFF3456F2), onPrimary = Color.White,
            primaryContainer = Color(0xFF77A6F9), onPrimaryContainer = Color(0xFF071A4D),
            secondary = Color(0xFF1C2433), onSecondary = Color.White,
            secondaryContainer = Color(0xFFB4C8EC), onSecondaryContainer = Color(0xFF0B1A3A),
            tertiary = Color(0xFF3456F2),
            background = Color(0xFFD3DEEA), onBackground = Color(0xFF10203A),
            surface = Color(0xFFD3DEEA), onSurface = Color(0xFF10203A),
            surfaceVariant = Color(0xFFC5D3E6), onSurfaceVariant = Color(0xFF34445E),
            surfaceContainerHighest = Color(0xE6F2F6FB), surfaceContainerHigh = Color(0xE6F2F6FB),
            surfaceContainer = Color(0xFFE3EBF4), surfaceContainerLow = Color(0xFFE3EBF4),
            outline = Color(0xFF5A6B85), outlineVariant = Color(0xFF9FB0C8),
        ),
        background = listOf(Color(0xFFBDCCDE), Color(0xFFDDE6EF)),
        bar = Color(0xFFBDCCDE),
        stripes = listOf(Color(0xFF3456F2) to 3, Color(0xFF77A6F9) to 2),
        swatch = Color(0xFF77A6F9),
        logo = R.drawable.logo_default,
        // A pale sky behind the title bar.
        top = listOf(0xFFBDCCDE, 0xFFC5D1E2, 0xFFCAD7E5, 0xFFD0DCE7, 0xFFD9E0EB, 0xFFDEE6EE, 0xFFE6EAF2).map { Color(it) },
    ),

    /** Deep navy night sky with silver. */
    SUBARU(
        "Subaru",
        scheme = darkColorScheme(
            primary = Color(0xFF8FB3EF), onPrimary = Color(0xFF08224D),
            primaryContainer = Color(0xFF1D3F7A), onPrimaryContainer = Color(0xFFD6E3FF),
            secondary = Color(0xFFC5CCD6), onSecondary = Color(0xFF20262F),
            secondaryContainer = Color(0xFF2E3B55), onSecondaryContainer = Color(0xFFDDE3EC),
            tertiary = Color(0xFFC5CCD6),
            background = Color(0xFF061430), surface = Color(0xFF061430),
            surfaceVariant = Color(0xFF1B2B4A),
            onBackground = Color(0xFFF0F3F8), onSurface = Color(0xFFF0F3F8), onSurfaceVariant = Color(0xFFC9D2E0),
            surfaceContainerHighest = Color(0xB3172C57), surfaceContainerHigh = Color(0xB3172C57),
            surfaceContainer = Color(0xFF0E1F42), surfaceContainerLow = Color(0xFF0E1F42),
            outline = Color(0xFF8E9BB3),
        ),
        background = listOf(Color(0xFF0B2350), Color(0xFF030B1C)),
        bar = Color(0xFF071634),
        stripes = listOf(Color(0xFFC5CCD6) to 2, Color(0xFF071634) to 2, Color(0xFF8FB3EF) to 2),
        swatch = Color(0xFF1D3F7A),
        logo = R.drawable.logo_subaru,
    ),

    /** WR Blue with gold, like the classic gold wheels. */
    WRX(
        "Subaru WRX",
        scheme = darkColorScheme(
            primary = Color(0xFFF2B705), onPrimary = Color(0xFF2A1F00),
            primaryContainer = Color(0xFF5C4600), onPrimaryContainer = Color(0xFFFFE08A),
            secondary = Color(0xFF8CB4FF), onSecondary = Color(0xFF002D6E),
            secondaryContainer = Color(0xFF6B5200), onSecondaryContainer = Color(0xFFFFE08A),
            tertiary = Color(0xFFF2B705),
            background = Color(0xFF0E2A66), surface = Color(0xFF0E2A66),
            surfaceVariant = Color(0xFF1C3D80),
            onBackground = Color(0xFFF0F3F8), onSurface = Color(0xFFF0F3F8), onSurfaceVariant = Color(0xFFC9D2E0),
            surfaceContainerHighest = Color(0xB30B2257), surfaceContainerHigh = Color(0xB30B2257),
            surfaceContainer = Color(0xFF12306E), surfaceContainerLow = Color(0xFF12306E),
            outline = Color(0xFFA9BCE6),
        ),
        background = listOf(Color(0xFF2457B8), Color(0xFF0A1C45)),
        bar = Color(0xFF12306E),
        stripes = listOf(Color(0xFFF2B705) to 4, Color(0xFF12306E) to 2, Color(0xFFF2B705) to 1),
        swatch = Color(0xFF2457B8),
        logo = R.drawable.logo_wrx,
    ),

    /** Carbon fibre with STI cherry red. */
    STI(
        "Subaru WRX STI",
        scheme = darkColorScheme(
            primary = Color(0xFFE4002B), onPrimary = Color.White,
            primaryContainer = Color(0xFF8E0019), onPrimaryContainer = Color(0xFFFFDADA),
            secondary = Color(0xFFD0D0D6), onSecondary = Color(0xFF1B1B1F),
            secondaryContainer = Color(0xFF5A0012), onSecondaryContainer = Color(0xFFFFDADA),
            tertiary = Color(0xFFFF5A6E),
            background = Color(0xFF0B0B0D), surface = Color(0xFF0B0B0D),
            surfaceVariant = Color(0xFF26262B),
            onBackground = Color(0xFFF0F3F8), onSurface = Color(0xFFF0F3F8), onSurfaceVariant = Color(0xFFC9D2E0),
            surfaceContainerHighest = Color(0xCC17171A), surfaceContainerHigh = Color(0xCC17171A),
            surfaceContainer = Color(0xFF141416), surfaceContainerLow = Color(0xFF141416),
            outline = Color(0xFF9A9AA2),
        ),
        background = listOf(Color(0xFF1B1B1E), Color(0xFF050506)),
        bar = Color(0xFF0A0A0B),
        stripes = listOf(Color(0xFFE4002B) to 3, Color(0xFFF2F2F2) to 1, Color(0xFFE4002B) to 3),
        carbon = true,
        swatch = Color(0xFFE4002B),
        logo = R.drawable.logo_sti,
        dial = Color(0xFFFF7A00),
    ),
}

val LocalSkin = staticCompositionLocalOf { Skin.DEFAULT }

@Composable
fun ZZubiRomerTheme(skin: Skin, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSkin provides skin) {
        MaterialTheme(colorScheme = skin.scheme, content = content)
    }
}

/** The skin's background: gradient, plus a carbon-fibre weave for STI. */
@Composable
fun SkinBackground(skin: Skin, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.background))
            .then(if (skin.carbon) Modifier.carbonWeave() else Modifier)
    ) { content() }
}

/** The coloured stripes under the title bar. */
@Composable
fun SkinStripes(skin: Skin) {
    Column(Modifier.fillMaxWidth()) {
        skin.stripes.forEach { (c, h) -> Box(Modifier.fillMaxWidth().height(h.dp).background(c)) }
    }
}

/** A subtle 2x2 twill weave, like carbon fibre. */
private fun Modifier.carbonWeave(): Modifier = drawBehind {
    val cell = 6.dp.toPx()
    val light = Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x05FFFFFF)))
    val dark = Brush.linearGradient(listOf(Color(0x10000000), Color(0x30000000)))
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = 0f
        var col = 0
        while (x < size.width) {
            val lit = ((col + row) / 2) % 2 == 0
            drawRect(
                brush = if (lit) light else dark,
                topLeft = Offset(x, y),
                size = Size(cell - 1f, cell - 1f),
            )
            x += cell
            col++
        }
        y += cell
        row++
    }
}
