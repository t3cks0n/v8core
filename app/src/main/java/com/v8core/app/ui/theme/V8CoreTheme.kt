package com.v8core.app.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val ObsidianDarkScheme = darkColorScheme(
    primary = Color(0xFF4FD8EB),
    onPrimary = Color(0xFF00363E),
    primaryContainer = Color(0xFF004F5A),
    onPrimaryContainer = Color(0xFF99F0FF),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF003733),
    secondaryContainer = Color(0xFF1F4E4A),
    onSecondaryContainer = Color(0xFFB2DFDB),
    tertiary = Color(0xFF82B1FF),
    onTertiary = Color(0xFF002F6C),
    background = Color(0xFF0B0E11),
    onBackground = Color(0xFFE2E6EB),
    surface = Color(0xFF0B0E11),
    onSurface = Color(0xFFE2E6EB),
    surfaceVariant = Color(0xFF1A2026),
    onSurfaceVariant = Color(0xFF9BA5B1),
    outline = Color(0xFF39434E),
    outlineVariant = Color(0xFF232B33),
    surfaceContainerLowest = Color(0xFF070A0C),
    surfaceContainerLow = Color(0xFF11161B),
    surfaceContainer = Color(0xFF161C22),
    surfaceContainerHigh = Color(0xFF1D242C),
    surfaceContainerHighest = Color(0xFF262F39),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4A0007)
)

@Composable
fun V8CoreTheme(
    useDynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else {
        ObsidianDarkScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
