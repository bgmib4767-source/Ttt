package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisDarkColorScheme = darkColorScheme(
    primary = VioletThinking,
    onPrimary = JarvisBackground,
    primaryContainer = JarvisSurfaceVariant,
    onPrimaryContainer = JarvisTextPrimary,
    secondary = AmberListening,
    onSecondary = JarvisBackground,
    secondaryContainer = JarvisSurfaceElevated,
    onSecondaryContainer = AmberListening,
    tertiary = PinkSpeaking,
    onTertiary = JarvisBackground,
    tertiaryContainer = JarvisSurfaceElevated,
    onTertiaryContainer = PinkSpeaking,
    background = JarvisBackground,
    onBackground = JarvisTextPrimary,
    surface = JarvisSurface,
    onSurface = JarvisTextPrimary,
    surfaceVariant = JarvisSurfaceElevated,
    onSurfaceVariant = JarvisTextSecondary,
    surfaceContainerLowest = JarvisBackground,
    surfaceContainerLow = JarvisSurface,
    surfaceContainer = JarvisSurfaceElevated,
    surfaceContainerHigh = JarvisSurfaceVariant,
    surfaceContainerHighest = JarvisOutlineSubtle,
    outline = JarvisOutline,
    outlineVariant = JarvisOutlineSubtle,
    error = StatusError,
    onError = JarvisBackground
)

val JarvisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisDarkColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
