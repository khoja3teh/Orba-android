package com.orba.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val WarmBackground = Color(0xFFFAF9F6)
val SurfaceCard = Color(0xFFFFFFFF)
val SoftGrayCard = Color(0xFFF2F1EC)
val PrimaryDark = Color(0xFF141414)
val AccentCoral = Color(0xFFFF5A36)
val SoftCoralBg = Color(0xFFFEECE7)
val TextMuted = Color(0xFF6B6B6B)
val PurpleCardStart = Color(0xFF47378C)
val PurpleCardEnd = Color(0xFF936BF5)
val GoldDeckColor = Color(0xFFF3D999)

private val OrbaColorScheme = lightColorScheme(
    primary = PrimaryDark,
    onPrimary = Color.White,
    secondary = AccentCoral,
    onSecondary = Color.White,
    background = WarmBackground,
    onBackground = PrimaryDark,
    surface = SurfaceCard,
    onSurface = PrimaryDark,
    surfaceVariant = SoftGrayCard,
    onSurfaceVariant = TextMuted
)

@Composable
fun OrbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OrbaColorScheme,
        content = content
    )
}
