package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// The normal dark navy, brass gold, and teal color theme.
private val MarineBridgeColorScheme = darkColorScheme(
    primary = BrassGold,
    onPrimary = BrassOnPrimary,
    primaryContainer = BrassContainer,
    onPrimaryContainer = BrassGoldBright,
    secondary = HorizonTeal,
    onSecondary = HorizonTealOn,
    secondaryContainer = HorizonTealContainer,
    onSecondaryContainer = HorizonTeal,
    tertiary = BrassGoldBright,
    onTertiary = BrassOnPrimary,
    background = AbyssalNavy,
    onBackground = SextantIvory,
    surface = PelagicSlate,
    onSurface = SextantIvory,
    surfaceVariant = BridgeSurface,
    onSurfaceVariant = MaritimeMist,
    surfaceContainerLow = PelagicSlate,
    surfaceContainer = BridgeSurface,
    surfaceContainerHigh = BridgeSurfaceElevated,
    outline = BridgeOutline,
    outlineVariant = BridgeSurfaceElevated,
    error = SignalCoral,
    onError = BrassOnPrimary,
    errorContainer = SignalCoralContainer,
    onErrorContainer = SignalCoral
)

// The all-red night-vision color theme for stargazing in the dark.
private val NightVisionRedColorScheme = darkColorScheme(
    primary = NightRedPrimary,
    onPrimary = NightRedOnPrimary,
    primaryContainer = NightRedContainer,
    onPrimaryContainer = NightRedText,
    secondary = NightRedSecondary,
    onSecondary = NightRedOnPrimary,
    secondaryContainer = NightRedContainer,
    onSecondaryContainer = NightRedText,
    tertiary = NightRedText,
    onTertiary = NightRedOnPrimary,
    background = NightRedBackground,
    onBackground = NightRedText,
    surface = NightRedSurface,
    onSurface = NightRedText,
    surfaceVariant = NightRedSurfaceElevated,
    onSurfaceVariant = NightRedMuted,
    surfaceContainerLow = NightRedSurface,
    surfaceContainer = NightRedSurfaceElevated,
    surfaceContainerHigh = NightRedContainer,
    outline = NightRedOutline,
    outlineVariant = NightRedContainer,
    error = NightRedPrimary,
    onError = NightRedOnPrimary,
    errorContainer = NightRedContainer,
    onErrorContainer = NightRedText
)

// Controls how round the corners are on cards, buttons, and popups.
val SextantShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

// Wraps the whole app so every screen automatically switches between normal colors and red night mode.
@Composable
fun CelestialSextantTheme(
    nightVisionRed: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (nightVisionRed) NightVisionRedColorScheme else MarineBridgeColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = SextantShapes,
        content = content
    )
}
