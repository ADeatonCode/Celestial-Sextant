package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Colors used for the normal dark "ship bridge" look so the screen isn't too bright outdoors at night.
val AbyssalNavy = Color(0xFF071019)
val PelagicSlate = Color(0xFF0E1B2A)
val BridgeSurface = Color(0xFF132436)
val BridgeSurfaceElevated = Color(0xFF1B3148)
val BridgeOutline = Color(0xFF2B4764)

val BrassGold = Color(0xFFF2B84B)
val BrassGoldBright = Color(0xFFFFD178)
val BrassOnPrimary = Color(0xFF231600)
val BrassContainer = Color(0xFF3E2D0A)

val HorizonTeal = Color(0xFF3CD1C2)
val HorizonTealOn = Color(0xFF002420)
val HorizonTealContainer = Color(0xFF0A3835)

val SextantIvory = Color(0xFFF3EFE6)
val MaritimeMist = Color(0xFFA7B8C9)
val SignalCoral = Color(0xFFFF6B5B)
val SignalCoralContainer = Color(0xFF471612)

// Deep red colors for night-vision mode. Red light helps your eyes stay adjusted to the dark sky!
val NightRedBackground = Color(0xFF0A0202)
val NightRedSurface = Color(0xFF160404)
val NightRedSurfaceElevated = Color(0xFF240707)
val NightRedPrimary = Color(0xFFFF3B30)
val NightRedSecondary = Color(0xFFD92B20)
val NightRedOnPrimary = Color(0xFF2B0000)
val NightRedContainer = Color(0xFF3A0A0A)
val NightRedText = Color(0xFFFF6E66)
val NightRedMuted = Color(0xFFB33B34)
val NightRedOutline = Color(0xFF521310)

// Distinct Line-of-Position (LOP) Plotting Sheet Palette (High contrast on dark marine bridge)
val LopChartPalette: List<Color> = listOf(
    Color(0xFFF5C451), // Brass Gold
    Color(0xFF38BDF8), // Sky Cyan
    Color(0xFFFB7185), // Signal Rose
    Color(0xFF34D399), // Emerald Mint
    Color(0xFFC084FC), // Soft Orchid
    Color(0xFFFB923C), // Warm Tangerine
    Color(0xFFA3E635), // Chartreuse Lime
    Color(0xFF818CF8)  // Starlight Indigo
)

// Red-spectrum distinct luminance variants for Night-Vision Red mode
val NightVisionLopPalette: List<Color> = listOf(
    Color(0xFFFF5247),
    Color(0xFFFF8A65),
    Color(0xFFE53935),
    Color(0xFFFFAB91),
    Color(0xFFD84315),
    Color(0xFFFF7043),
    Color(0xFFC62828),
    Color(0xFFFF9E80)
)

// Picks a bright, easy-to-tell-apart color for each star/planet line on the plotting chart.
// Loops back to the start if there are more than 8 sights.
fun lopColorForIndex(index: Int, nightVisionRed: Boolean): Color {
    val palette = if (nightVisionRed) NightVisionLopPalette else LopChartPalette
    val safeIdx = ((index % palette.size) + palette.size) % palette.size
    return palette[safeIdx]
}

