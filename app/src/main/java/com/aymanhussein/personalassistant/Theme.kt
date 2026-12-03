package com.aymanhussein.personalassistant

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Background = Color(0xFF313338)
    val Surface = Color(0xFF2B2D31)
    val SurfaceDeep = Color(0xFF1E1F22)
    val Accent = Color(0xFF5865F2)
    val Text = Color(0xFFDBDEE1)
    val TextSecondary = Color(0xFF949BA4)
    val Danger = Color(0xFFF23F43)
}

private val Scheme = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Color.White,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.Surface,
    error = Palette.Danger
)

/** Dark only, on purpose. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
