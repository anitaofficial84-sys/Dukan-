package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DukanLightColors = lightColorScheme(
    primary = TealBluePrimary,
    onPrimary = Color.White,
    primaryContainer = PaleBlueContainer,
    onPrimaryContainer = OnPaleBlueContainer,
    secondary = AccentOrange,
    onSecondary = Color.White,
    secondaryContainer = AccentOrangeContainer,
    onSecondaryContainer = OnAccentOrangeContainer,
    tertiary = SlateTealTertiary,
    onTertiary = Color.White,
    tertiaryContainer = SlateTealContainer,
    onTertiaryContainer = OnSlateTealContainer,
    background = CanvasBackground,
    onBackground = InkPrimary,
    surface = SurfaceWhite,
    onSurface = InkPrimary,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = SurfaceWhite,
    surfaceContainerLow = Color(0xFFFCFDFF),
    surfaceContainer = SurfaceMuted,
    surfaceContainerHigh = SurfaceHigh,
    outline = OutlineStrong,
    outlineVariant = OutlineSubtle,
    error = CrimsonError,
    onError = Color.White,
    errorContainer = CrimsonContainer,
    onErrorContainer = OnCrimsonContainer
)

private val DukanDarkColors = darkColorScheme(
    primary = DarkTealBlue,
    onPrimary = Color(0xFF062C3D),
    primaryContainer = DarkTealContainer,
    onPrimaryContainer = DarkTealBlue,
    secondary = DarkOrange,
    onSecondary = Color(0xFF471806),
    secondaryContainer = DarkOrangeContainer,
    onSecondaryContainer = DarkOrange,
    tertiary = Color(0xFF7EC5E3),
    onTertiary = Color(0xFF082E3E),
    tertiaryContainer = Color(0xFF153E52),
    onTertiaryContainer = Color(0xFFCDEAF6),
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLowest = Color(0xFF0A0E13),
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceHigh,
    surfaceContainerHigh = Color(0xFF273444),
    outline = Color(0xFF435266),
    outlineVariant = DarkOutline,
    error = Color(0xFFF28B8B),
    onError = Color(0xFF4C0F0F),
    errorContainer = Color(0xFF661D1D),
    onErrorContainer = Color(0xFFFDDCDC)
)

val DukanShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DukanTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DukanLightColors,
        typography = DukanTypography,
        shapes = DukanShapes,
        content = content
    )
}
