package com.codepilot.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Deep Cosmic theme: near-black violet background, restrained purple primary
 * and cyan secondary. The user-selected accent recolours the primary only.
 */
object Cosmic {
    val Background = Color(0xFF0B0714)
    val Surface = Color(0xFF171029)
    val SurfaceHigh = Color(0xFF211640)
    val Outline = Color(0xFF35265E)
    val OnBackground = Color(0xFFECE7FF)
    val OnSurfaceMuted = Color(0xFFB9AFD9)
    val Cyan = Color(0xFF22D3EE)
    val Violet = Color(0xFF8B5CF6)
    val Rose = Color(0xFFFB7185)
    val Emerald = Color(0xFF34D399)
    val Error = Color(0xFFF87171)

    fun accentFor(name: String): Color = when (name) {
        "cyan" -> Cyan
        "rose" -> Rose
        "emerald" -> Emerald
        else -> Violet
    }
}

@Composable
fun CodePilotTheme(accent: String = "violet", content: @Composable () -> Unit) {
    // Deep Cosmic is a deliberately dark-first design (editor contrast and
    // low-light coding). Colour-scheme light/dark switching is out of scope
    // for Phase 1; the accent choice above is the supported customisation.
    val colors = darkColorScheme(
        primary = Cosmic.accentFor(accent),
        onPrimary = Color.White,
        secondary = Cosmic.Cyan,
        onSecondary = Color(0xFF06222A),
        background = Cosmic.Background,
        onBackground = Cosmic.OnBackground,
        surface = Cosmic.Surface,
        onSurface = Cosmic.OnBackground,
        surfaceVariant = Cosmic.SurfaceHigh,
        onSurfaceVariant = Cosmic.OnSurfaceMuted,
        outline = Cosmic.Outline,
        error = Cosmic.Error,
        onError = Color.White
    )
    MaterialTheme(colorScheme = colors, content = content)
}
