package dev.soundboard.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Coral = Color(0xFFFF5A4E)
val Ink = Color(0xFF141414)
val Danger = Color(0xFFE5372B)

private val Light = lightColorScheme(
    primary = Coral, onPrimary = Color.White,
    secondaryContainer = Color(0xFFFFE1DD), onSecondaryContainer = Ink,
    background = Color(0xFFF6F5F2), onBackground = Ink,
    surface = Color(0xFFF6F5F2), onSurface = Ink,
    surfaceVariant = Color(0xFFECEAE5), onSurfaceVariant = Color(0xFF5B5B5B),
    surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, outline = Color(0xFFD5D2CC), outlineVariant = Color(0xFFE2E0DB),
    error = Danger,
)

private val Dark = darkColorScheme(
    primary = Coral, onPrimary = Color.White,
    secondaryContainer = Color(0xFF4A2421), onSecondaryContainer = Color(0xFFF2F2F0),
    background = Color(0xFF111214), onBackground = Color(0xFFF2F2F0),
    surface = Color(0xFF111214), onSurface = Color(0xFFF2F2F0),
    surfaceVariant = Color(0xFF26272C), onSurfaceVariant = Color(0xFFA4A4AA),
    surfaceContainerLow = Color(0xFF1B1C20), surfaceContainer = Color(0xFF1B1C20),
    surfaceContainerHigh = Color(0xFF232429), outline = Color(0xFF3A3B42), outlineVariant = Color(0xFF2D2E34),
    error = Color(0xFFFF6B60),
)

@Composable
fun SoundboardTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
