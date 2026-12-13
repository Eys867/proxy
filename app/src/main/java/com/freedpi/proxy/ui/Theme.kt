package com.freedpi.proxy.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Dark Material 3 theme: the app is a tunnel tool, dark is the default. */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF6FCF87),
    onPrimary = Color(0xFF08240F),
    primaryContainer = Color(0xFF1E3B26),
    secondary = Color(0xFF6FB3F2),
    tertiary = Color(0xFFF2A65A),
    background = Color(0xFF101216),
    onBackground = Color(0xFFE6E8EB),
    surface = Color(0xFF1A1D22),
    onSurface = Color(0xFFE6E8EB),
    surfaceVariant = Color(0xFF262A31),
    onSurfaceVariant = Color(0xFFB3B9C2),
    error = Color(0xFFF27983),
)

@Composable
fun FreeDpiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
