package com.recthor.torchplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand palette: a deep night background with a violet/indigo accent. */
object TorchColors {
    val Violet = Color(0xFFA99BFF)
    val VioletDeep = Color(0xFF6C5CE7)
    val Pink = Color(0xFFFF7EB6)
    val LiveRed = Color(0xFFFF4D5E)
    val Gold = Color(0xFFFFC857)
    val Night = Color(0xFF09090F)
    val NightRaised = Color(0xFF11111B)
}

// The app is always dark: a cinematic look on phones and the only sensible choice on a TV.
private val CinematicColors = darkColorScheme(
    primary = TorchColors.Violet,
    onPrimary = Color(0xFF1B0F5C),
    primaryContainer = Color(0xFF3A2D8C),
    onPrimaryContainer = Color(0xFFE7E1FF),
    secondary = Color(0xFFC9C3EC),
    onSecondary = Color(0xFF2A2547),
    secondaryContainer = Color(0xFF2E2A48),
    onSecondaryContainer = Color(0xFFE6E0FF),
    tertiary = TorchColors.Pink,
    onTertiary = Color(0xFF4A0828),
    tertiaryContainer = Color(0xFF6B1F44),
    onTertiaryContainer = Color(0xFFFFD8E8),
    background = TorchColors.Night,
    onBackground = Color(0xFFEDEBF7),
    surface = TorchColors.NightRaised,
    onSurface = Color(0xFFEDEBF7),
    surfaceVariant = Color(0xFF1D1C2B),
    onSurfaceVariant = Color(0xFFB9B5D0),
    surfaceTint = TorchColors.Violet,
    surfaceContainerLowest = Color(0xFF07070C),
    surfaceContainerLow = Color(0xFF12121C),
    surfaceContainer = Color(0xFF171624),
    surfaceContainerHigh = Color(0xFF1F1E2E),
    surfaceContainerHighest = Color(0xFF292839),
    surfaceBright = Color(0xFF302F42),
    surfaceDim = TorchColors.Night,
    inverseSurface = Color(0xFFEDEBF7),
    inverseOnSurface = Color(0xFF1B1A26),
    inversePrimary = TorchColors.VioletDeep,
    outline = Color(0xFF8A86A3),
    outlineVariant = Color(0xFF34324A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black,
)

private val AppTypography = Typography().run {
    copy(
        displaySmall = displaySmall.merge(TextStyle(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)),
        headlineMedium = headlineMedium.merge(TextStyle(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp)),
        headlineSmall = headlineSmall.merge(TextStyle(fontWeight = FontWeight.Bold)),
        titleLarge = titleLarge.merge(TextStyle(fontWeight = FontWeight.Bold)),
        titleMedium = titleMedium.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleSmall = titleSmall.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        labelLarge = labelLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)),
        labelMedium = labelMedium.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        labelSmall = labelSmall.merge(TextStyle(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TorchPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinematicColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
