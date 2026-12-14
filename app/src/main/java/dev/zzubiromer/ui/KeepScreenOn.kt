package dev.zzubiromer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

private var wanting = 0

/**
 * Keeps the screen on while [on]. During a swipe two pages are there at once, and the one leaving
 * mustn't turn it off for the one that stays.
 */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        if (on) { wanting++; view.keepScreenOn = true }
        onDispose { if (on && --wanting == 0) view.keepScreenOn = false }
    }
}