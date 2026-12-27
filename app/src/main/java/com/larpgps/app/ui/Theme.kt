package com.larpgps.app.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.larpgps.app.data.Palette
import com.larpgps.app.data.Settings
import com.larpgps.app.data.ThemeId
import com.larpgps.app.data.Themes

/** The palette in use. Snapshot state, so every composable and draw call follows a theme change. */
private var active by mutableStateOf(Themes.palette(ThemeId.AMETHYST, 0, true))

val Bg get() = Color(active.bg)
val Bg2 get() = Color(active.bg2)
val Elevated get() = Color(active.surface)
val Accent get() = Color(active.accent)
val AccentDeep get() = Color(active.accentDeep)
val AccentLight get() = Color(active.accentLight)
val OnAccent get() = Color(active.onAccent)
val Ink get() = Color(active.ink)
val Muted get() = Color(active.muted)
val Line get() = Color(active.line)
val Success get() = if (active.light) Color(0xFF047857) else Color(0xFF34D399)
val Warning get() = if (active.light) Color(0xFF92600A) else Color(0xFFFBBF24)
val Danger get() = if (active.light) Color(0xFFB91C1C) else Color(0xFFF87171)

/** User-tunable appearance values. [accent] is the glow intensity. */
@Immutable
data class Look(
    val accent: Float = 1f, val glass: Float = 0.8f, val reducedMotion: Boolean = false, val haptics: Boolean = true,
    val animation: Float = 1f, val compact: Boolean = false, val palette: Palette = Themes.palette(ThemeId.AMETHYST, 0, true),
    /** Flat rendering for older or low-memory phones. */
    val lite: Boolean = false,
) {
    val background get() = Color(palette.bg)
    /** 0 means no motion at all. */
    val motion get() = if (reducedMotion) 0f else animation.coerceIn(0f, 1f)
    /** Glass stays at least 70% opaque so text is readable over bright maps without blur. */
    val panelAlpha get() = 1f - 0.3f * glass.coerceIn(0f, 1f)
}

val LocalLook = staticCompositionLocalOf { Look() }

fun Settings.look(lite: Boolean = false) = Look(accent, glass, reducedMotion, haptics, animation, compact, palette, lite)

private fun style(size: Int, weight: FontWeight, height: Int, spacing: Float = 0f) =
    TextStyle(fontSize = size.sp, fontWeight = weight, lineHeight = height.sp, letterSpacing = spacing.sp)

private val LarpType = Typography(
    headlineMedium = style(24, FontWeight.SemiBold, 30, -0.3f),
    titleLarge = style(20, FontWeight.SemiBold, 26, -0.2f),
    titleMedium = style(16, FontWeight.Medium, 22),
    titleSmall = style(14, FontWeight.Medium, 20),
    bodyLarge = style(15, FontWeight.Normal, 22),
    bodyMedium = style(14, FontWeight.Normal, 20),
    bodySmall = style(12, FontWeight.Normal, 17),
    labelLarge = style(14, FontWeight.SemiBold, 18),
    labelMedium = style(12, FontWeight.Medium, 16),
    labelSmall = style(11, FontWeight.Medium, 14, 0.2f),
)

/** Tabular digits keep live numbers from jittering. */
val Numeric = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun LarpTheme(look: Look, content: @Composable () -> Unit) {
    if (active != look.palette) active = look.palette
    val base = if (look.palette.light) lightColorScheme() else darkColorScheme()
    val scheme = base.copy(
        primary = Accent, onPrimary = OnAccent, secondary = AccentLight, background = look.background,
        onBackground = Ink, surface = Elevated, onSurface = Ink, surfaceVariant = Bg2, onSurfaceVariant = Muted,
        surfaceContainer = Elevated, surfaceContainerLow = Bg2, surfaceContainerHigh = Elevated, surfaceContainerHighest = Elevated,
        outline = Line, outlineVariant = Line, error = Danger,
    )
    // MaterialTheme alone leaves unstyled text black; make the theme ink the default.
    CompositionLocalProvider(LocalLook provides look, LocalContentColor provides Ink) { MaterialTheme(colorScheme = scheme, typography = LarpType, content = content) }
}
