package com.pocketfiles.explorer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.pocketfiles.explorer.data.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF1E5F74),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE7F0),
    onPrimaryContainer = Color(0xFF062E3B),
    secondary = Color(0xFFD97736),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE0CC),
    onSecondaryContainer = Color(0xFF3E1D07),
    background = Color(0xFFF7F9FA),
    onBackground = Color(0xFF171C1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171C1E),
    surfaceVariant = Color(0xFFE7EEF1),
    onSurfaceVariant = Color(0xFF424E54),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7EC8DF),
    onPrimary = Color(0xFF003544),
    primaryContainer = Color(0xFF114B5F),
    onPrimaryContainer = Color(0xFFCDE7F0),
    secondary = Color(0xFFF4A261),
    onSecondary = Color(0xFF4A2200),
    secondaryContainer = Color(0xFF6B3408),
    onSecondaryContainer = Color(0xFFFFE0CC),
    background = Color(0xFF101416),
    onBackground = Color(0xFFE1E6E9),
    surface = Color(0xFF171C1F),
    onSurface = Color(0xFFE1E6E9),
    surfaceVariant = Color(0xFF232B30),
    onSurfaceVariant = Color(0xFFB5C2C8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

@Composable
fun PocketFilesTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        content = content
    )
}
