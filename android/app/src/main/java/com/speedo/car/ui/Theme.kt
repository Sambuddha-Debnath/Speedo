package com.speedo.car.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** One set of colour tokens. Every screen draws only with these. */
data class Colors(
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val good: Color,
    val warn: Color,
    val bad: Color,
    val dark: Boolean,
)

/**
 * The final Speedo look from the design board: one calm palette for night and one for day, with
 * the accent colour chosen in Settings → Display and units.
 */
object Styles {
    /** Accent choices shown in Settings, in order. Old style keys A/B/C still map to one. */
    val names = linkedMapOf("blue" to "Blue", "teal" to "Teal", "orange" to "Orange", "purple" to "Purple", "green" to "Green")

    private val nightAccent = mapOf(
        "blue" to Color(0xFF4DA3FF), "teal" to Color(0xFF2EC4B6), "orange" to Color(0xFFFF8A3D),
        "purple" to Color(0xFFA78BFA), "green" to Color(0xFF3DDC84),
    )
    private val dayAccent = mapOf(
        "blue" to Color(0xFF0A66D8), "teal" to Color(0xFF0E8F84), "orange" to Color(0xFFE0621B),
        "purple" to Color(0xFF7C4DDB), "green" to Color(0xFF15803D),
    )

    fun key(style: String): String = when (style) {
        "A" -> "orange"
        "B" -> "blue"
        "C" -> "teal"
        in names -> style
        else -> "blue"
    }

    fun of(style: String, night: Boolean): Colors {
        val k = key(style)
        return if (night) {
            Colors(
                bg = Color(0xFF111416), panel = Color(0xFF1E2428), panel2 = Color(0xFF2A3237), line = Color(0xFF2A3237),
                text = Color(0xFFF2F4F5), muted = Color(0xFF9AA3A9), accent = nightAccent.getValue(k), onAccent = Color(0xFF0B1220),
                good = Color(0xFF3DDC84), warn = Color(0xFFFFB020), bad = Color(0xFFE53935), dark = true,
            )
        } else {
            Colors(
                bg = Color(0xFFF3F5F6), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFE1E6EA), line = Color(0xFFDDE2E5),
                text = Color(0xFF0E1113), muted = Color(0xFF5A646B), accent = dayAccent.getValue(k), onAccent = Color.White,
                good = Color(0xFF1B873F), warn = Color(0xFFB86E00), bad = Color(0xFFD32F2F), dark = false,
            )
        }
    }
}

/**
 * The current colours. Reading a token inside a composable subscribes to it, so switching style
 * or day/night recolours every screen at once.
 */
object Palette {
    var colors by mutableStateOf(Styles.of("blue", night = true))

    val bg get() = colors.bg
    val panel get() = colors.panel
    val panel2 get() = colors.panel2
    val line get() = colors.line
    val text get() = colors.text
    val muted get() = colors.muted
    val accent get() = colors.accent
    val onAccent get() = colors.onAccent
    val good get() = colors.good
    val warn get() = colors.warn
    val bad get() = colors.bad
}

@Composable
fun SpeedoTheme(content: @Composable () -> Unit) {
    val c = Palette.colors
    val scheme = if (c.dark) {
        darkColorScheme(primary = c.accent, background = c.bg, surface = c.panel, onPrimary = c.onAccent, onBackground = c.text, onSurface = c.text)
    } else {
        lightColorScheme(primary = c.accent, background = c.bg, surface = c.panel, onPrimary = c.onAccent, onBackground = c.text, onSurface = c.text)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
