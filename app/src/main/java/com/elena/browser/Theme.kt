package com.elena.browser

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFF6AA8FF),
    onPrimary = Color(0xFF00245A),
    primaryContainer = Color(0xFF123A78),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = Color(0xFF9DB7E0),
    background = Color(0xFF0D1520),
    onBackground = Color(0xFFE8EEF7),
    surface = Color(0xFF111B2A),
    onSurface = Color(0xFFE8EEF7),
    surfaceVariant = Color(0xFF1B2A40),
    onSurfaceVariant = Color(0xFFB9C7DB),
    surfaceContainer = Color(0xFF16233A),
    surfaceContainerHigh = Color(0xFF1B2A40),
    outline = Color(0xFF3A4C68),
    error = Color(0xFFFF8A80),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1A66E0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6FF),
    onPrimaryContainer = Color(0xFF002A66),
    secondary = Color(0xFF4A6285),
    background = Color(0xFFF7F9FD),
    onBackground = Color(0xFF111A28),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111A28),
    surfaceVariant = Color(0xFFE8EEF8),
    onSurfaceVariant = Color(0xFF45526A),
    surfaceContainer = Color(0xFFEEF2F9),
    surfaceContainerHigh = Color(0xFFE8EEF8),
    outline = Color(0xFFB4C0D4),
    error = Color(0xFFB3261E),
)

@Composable
fun ElenaTheme(content: @Composable () -> Unit) {
    val cs = if (isSystemInDarkTheme()) Dark else Light
    MaterialTheme(colorScheme = cs) {
        Surface(color = cs.background, contentColor = cs.onBackground, content = content)
    }
}
