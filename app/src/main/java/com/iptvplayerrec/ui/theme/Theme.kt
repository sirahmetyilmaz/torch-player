package com.iptvplayerrec.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9AD9FF),
    onPrimary = Color(0xFF00344C),
    primaryContainer = Color(0xFF174A67),
    onPrimaryContainer = Color(0xFFC9E8FF),
    secondary = Color(0xFFB7CBD9),
    onSecondary = Color(0xFF21333E),
    background = Color(0xFF0A0F14),
    onBackground = Color(0xFFE5EDF3),
    surface = Color(0xFF10171E),
    onSurface = Color(0xFFE5EDF3),
    surfaceVariant = Color(0xFF1B2730),
    onSurfaceVariant = Color(0xFFB8C6D0),
    outline = Color(0xFF8295A1),
    error = Color(0xFFFFB4AB),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF126A9A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9E8FF),
    onPrimaryContainer = Color(0xFF00344C),
    secondary = Color(0xFF4E6472),
    background = Color(0xFFF7FAFC),
    onBackground = Color(0xFF151C21),
    surface = Color.White,
    onSurface = Color(0xFF151C21),
    surfaceVariant = Color(0xFFE0E9EF),
    onSurfaceVariant = Color(0xFF3E4D56),
)

private val AppTypography = androidx.compose.material3.Typography().run {
    copy(
        headlineSmall = headlineSmall.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleLarge = titleLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleMedium = titleMedium.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        labelLarge = labelLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)),
    )
}

private val AppShapes = androidx.compose.material3.Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
)

@Composable
fun IptvPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
