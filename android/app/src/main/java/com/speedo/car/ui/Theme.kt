package com.speedo.car.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Neutral placeholder palette. The chosen UI option (A, B or C) will replace these tokens only.
 */
object Palette {
    val bg = Color(0xFF0E1116)
    val panel = Color(0xFF171C24)
    val panel2 = Color(0xFF202734)
    val line = Color(0xFF2A3240)
    val text = Color(0xFFF2F4F7)
    val muted = Color(0xFF9AA4B2)
    val accent = Color(0xFF4C8DFF)
    val good = Color(0xFF3BC47A)
    val warn = Color(0xFFF2B84B)
    val bad = Color(0xFFE5484D)
}

@Composable
fun SpeedoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            background = Palette.bg,
            surface = Palette.panel,
            onPrimary = Color.White,
            onBackground = Palette.text,
            onSurface = Palette.text,
        ),
        content = content,
    )
}
