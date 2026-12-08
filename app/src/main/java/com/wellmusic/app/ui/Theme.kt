package com.wellmusic.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF0B0E14)
val SurfaceCard = Color(0xFF151A24)
val SurfaceElevated = Color(0xFF1E2534)
val AccentCyan = Color(0xFF38BDF8)
val AccentViolet = Color(0xFF818CF8)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val WellColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = BgObsidian,
    secondary = AccentViolet,
    onSecondary = BgObsidian,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
)

@Composable
fun WellMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WellColorScheme,
        content = content,
    )
}
