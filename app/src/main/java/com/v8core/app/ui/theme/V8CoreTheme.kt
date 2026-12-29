package com.v8core.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ObsidianBg = Color(0xFF090B0E)
val ObsidianNav = Color(0xFF0E1116)
val ObsidianCard = Color(0xFF141820)
val ObsidianCardHigh = Color(0xFF1C212C)
val ObsidianBorder = Color(0xFF232A36)
val AccentBlue = Color(0xFF7CB2FF)
val AccentBlueDim = Color(0xFF1A2940)
val StatusGreen = Color(0xFF34D399)
val StatusAmber = Color(0xFFFBBF24)

private val V8DarkScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color(0xFF081426),
    primaryContainer = AccentBlueDim,
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF9AA8BC),
    onSecondary = Color(0xFF11161F),
    secondaryContainer = Color(0xFF1D232E),
    onSecondaryContainer = Color(0xFFDCE3EE),
    background = ObsidianBg,
    onBackground = Color(0xFFEAEEF5),
    surface = ObsidianBg,
    onSurface = Color(0xFFEAEEF5),
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = Color(0xFF8B97AA),
    surfaceContainerLowest = Color(0xFF07090B),
    surfaceContainerLow = ObsidianNav,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianCardHigh,
    surfaceContainerHighest = Color(0xFF242B38),
    outline = Color(0xFF343E4F),
    outlineVariant = ObsidianBorder,
    error = Color(0xFFF87171),
)

private val CompactTypography = Typography(
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace),
)

@Composable
fun V8CoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = V8DarkScheme,
        typography = CompactTypography,
        content = content,
    )
}
