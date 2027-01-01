package com.orba.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.orba.app.model.AppAppearance

val HubBlue = Color(0xFF2F5BFF)
val AccentCoral = Color(0xFFFF5A36)
val SoftCoralBg = Color(0xFFFEECE7)
val PurpleCardStart = Color(0xFF47378C)
val PurpleCardEnd = Color(0xFF936BF5)
val GoldDeckColor = Color(0xFFF3D999)
val HighlightYellow = Color(0xFFFFE58A)
val DangerRed = Color(0xFFE53935)

@Immutable
data class OrbaPalette(
    val isDark: Boolean,
    val bg: Color,
    val card: Color,
    val ink: Color,
    val text: Color,
    val mute: Color,
    val line: Color,
    val chip: Color,
    val switchOff: Color,
    val accent: Color,
    val accentSoft: Color,
    val navBg: Color
)

val LightOrbaPalette = OrbaPalette(
    isDark = false,
    bg = Color(0xFFFFFFFF),
    card = Color(0xFFF5F5F6),
    ink = Color(0xFF111111),
    text = Color(0xFF1D1D1F),
    mute = Color(0xFF8A8A8E),
    line = Color(0xFFEBEBED),
    chip = Color(0xFFEFEFF1),
    switchOff = Color(0xFFD5D5D9),
    accent = HubBlue,
    accentSoft = Color(0x1A2F5BFF),
    navBg = Color(0xFFF5F5F6)
)

val DarkOrbaPalette = OrbaPalette(
    isDark = true,
    bg = Color(0xFF0B0B0C),
    card = Color(0xFF19191B),
    ink = Color(0xFFF2F2F2),
    text = Color(0xFFE2E2E4),
    mute = Color(0xFF8D8D93),
    line = Color(0xFF26262A),
    chip = Color(0xFF232327),
    switchOff = Color(0xFF3A3A3F),
    accent = HubBlue,
    accentSoft = Color(0x282F5BFF),
    navBg = Color(0xFF161618)
)

val LocalOrbaColors = staticCompositionLocalOf { LightOrbaPalette }

@Composable
fun OrbaTheme(
    appearance: AppAppearance = AppAppearance.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (appearance) {
        AppAppearance.LIGHT -> false
        AppAppearance.DARK -> true
        AppAppearance.SYSTEM -> systemDark
    }
    val palette = if (useDark) DarkOrbaPalette else LightOrbaPalette

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.ink,
            onPrimary = palette.bg,
            secondary = palette.accent,
            onSecondary = Color.White,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.card,
            onSurface = palette.text,
            surfaceVariant = palette.chip,
            onSurfaceVariant = palette.mute
        )
    } else {
        lightColorScheme(
            primary = palette.ink,
            onPrimary = Color.White,
            secondary = palette.accent,
            onSecondary = Color.White,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.card,
            onSurface = palette.text,
            surfaceVariant = palette.chip,
            onSurfaceVariant = palette.mute
        )
    }

    CompositionLocalProvider(LocalOrbaColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
