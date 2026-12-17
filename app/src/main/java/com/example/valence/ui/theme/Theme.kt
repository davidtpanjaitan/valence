package com.example.valence.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Taken from the app icon: near-black space, a lavender-white V, and a blue-to-violet orbit.
private val Colors = darkColorScheme(
    primary = Color(0xFFAB9BFF),
    onPrimary = Color(0xFF150A3D),
    primaryContainer = Color(0xFF241A52),
    onPrimaryContainer = Color(0xFFE2DBFF),
    secondary = Color(0xFF7DB4FF),
    onSecondary = Color(0xFF04204A),
    secondaryContainer = Color(0xFF33237A),
    onSecondaryContainer = Color(0xFFEDE8FF),
    tertiary = Color(0xFFD79BFF),
    onTertiary = Color(0xFF34075A),
    tertiaryContainer = Color(0xFF3B1A5C),
    onTertiaryContainer = Color(0xFFF3DEFF),
    background = Color(0xFF05030D),
    onBackground = Color(0xFFF0EEFC),
    surface = Color(0xFF05030D),
    onSurface = Color(0xFFF0EEFC),
    surfaceVariant = Color(0xFF1C1830),
    onSurfaceVariant = Color(0xFFA7A2C2),
    surfaceContainerLowest = Color(0xFF030208),
    surfaceContainerLow = Color(0xFF0E0B1B),
    surfaceContainer = Color(0xFF110E20),
    surfaceContainerHigh = Color(0xFF1A162D),
    surfaceContainerHighest = Color(0xFF25203D),
    outline = Color(0xFF716B91),
    outlineVariant = Color(0xFF2A2542),
)

private val Type = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontSize = 72.sp, lineHeight = 76.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp, letterSpacing = 0.sp),
    )
}

/** Valence is always dark, whatever the phone's setting. */
@Composable
fun ValenceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
