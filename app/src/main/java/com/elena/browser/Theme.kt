package com.elena.browser

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Graphite surfaces and one blue. The accent is the only colour in the chrome.
private val Dark = darkColorScheme(
    primary = Color(0xFF6AA8FF),
    onPrimary = Color(0xFF00245A),
    primaryContainer = Color(0xFF1C2A40),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = Color(0xFFA1A1A6),
    onSecondary = Color(0xFF141415),
    tertiaryContainer = Color(0xFF232325),
    onTertiaryContainer = Color(0xFFEDEDED),
    background = Color(0xFF141415),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF141415),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF232325),
    onSurfaceVariant = Color(0xFFA1A1A6),
    surfaceContainerLowest = Color(0xFF0F0F10),
    surfaceContainerLow = Color(0xFF161617),
    surfaceContainer = Color(0xFF19191B),
    surfaceContainerHigh = Color(0xFF232325),
    surfaceContainerHighest = Color(0xFF2A2A2D),
    outline = Color(0xFF55555A),
    outlineVariant = Color(0xFF2A2A2D),
    error = Color(0xFFF2766E),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1A66E0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EDFF),
    onPrimaryContainer = Color(0xFF002A66),
    secondary = Color(0xFF525252),
    tertiaryContainer = Color(0xFFECECEE),
    onTertiaryContainer = Color(0xFF171717),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF171717),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFF0F0F2),
    onSurfaceVariant = Color(0xFF525252),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F6F7),
    surfaceContainer = Color(0xFFF4F4F5),
    surfaceContainerHigh = Color(0xFFECECEE),
    surfaceContainerHighest = Color(0xFFE4E4E7),
    outline = Color(0xFF8A8A90),
    outlineVariant = Color(0xFFE4E4E7),
    error = Color(0xFFB3261E),
)

// Nested radii: controls 8 to 12, cards 12 to 16, sheets and dialogs 20.
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun ElenaTheme(content: @Composable () -> Unit) {
    val cs = if (isSystemInDarkTheme()) Dark else Light
    MaterialTheme(colorScheme = cs, shapes = AppShapes) {
        Surface(color = cs.background, contentColor = cs.onBackground, content = content)
    }
}
