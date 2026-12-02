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

/** The three UI options from the design canvas, each with a day and a night variant. */
object Styles {
    val names = mapOf("A" to "Cockpit Mono", "B" to "Soft Panels", "C" to "Instrument")

    private val aNight = Colors(
        bg = Color(0xFF0A0A0A), panel = Color(0xFF151515), panel2 = Color(0xFF232323), line = Color(0xFF333333),
        text = Color(0xFFF5F5F5), muted = Color(0xFF9A9A9A), accent = Color(0xFFFF7A1A), onAccent = Color(0xFF111111),
        good = Color(0xFF4CD07D), warn = Color(0xFFFFB020), bad = Color(0xFFFF4D4D), dark = true,
    )
    private val aDay = Colors(
        bg = Color(0xFFEDEDED), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFE2E2E2), line = Color(0xFFCFCFCF),
        text = Color(0xFF111111), muted = Color(0xFF5E5E5E), accent = Color(0xFFE85F00), onAccent = Color.White,
        good = Color(0xFF14853F), warn = Color(0xFFB86E00), bad = Color(0xFFD32F2F), dark = false,
    )
    private val bNight = Colors(
        bg = Color(0xFF0E1320), panel = Color(0xFF18203A), panel2 = Color(0xFF232D4D), line = Color(0xFF2E3A60),
        text = Color(0xFFF1F4FF), muted = Color(0xFF9AA6C8), accent = Color(0xFF5B8CFF), onAccent = Color.White,
        good = Color(0xFF45C98A), warn = Color(0xFFF5B84C), bad = Color(0xFFF05A6A), dark = true,
    )
    private val bDay = Colors(
        bg = Color(0xFFEEF2FA), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFE1E8F7), line = Color(0xFFC9D3EA),
        text = Color(0xFF141B2E), muted = Color(0xFF5A6580), accent = Color(0xFF2F64E8), onAccent = Color.White,
        good = Color(0xFF178A55), warn = Color(0xFFB7791F), bad = Color(0xFFD0384A), dark = false,
    )
    private val cNight = Colors(
        bg = Color(0xFF0B1114), panel = Color(0xFF131C20), panel2 = Color(0xFF1C292F), line = Color(0xFF29393F),
        text = Color(0xFFEAF6F4), muted = Color(0xFF8FA6A3), accent = Color(0xFF2EC4B6), onAccent = Color(0xFF06201D),
        good = Color(0xFF3BC47A), warn = Color(0xFFF2B84B), bad = Color(0xFFE5484D), dark = true,
    )
    private val cDay = Colors(
        bg = Color(0xFFEAF1F0), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFDCE8E6), line = Color(0xFFC3D5D2),
        text = Color(0xFF0F1D1C), muted = Color(0xFF52676A), accent = Color(0xFF0E8F84), onAccent = Color.White,
        good = Color(0xFF15803D), warn = Color(0xFFB45309), bad = Color(0xFFC62828), dark = false,
    )

    fun of(style: String, night: Boolean): Colors = when (style) {
        "A" -> if (night) aNight else aDay
        "B" -> if (night) bNight else bDay
        else -> if (night) cNight else cDay
    }
}

/**
 * The current colours. Reading a token inside a composable subscribes to it, so switching style
 * or day/night recolours every screen at once.
 */
object Palette {
    var colors by mutableStateOf(Styles.of("C", night = true))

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
