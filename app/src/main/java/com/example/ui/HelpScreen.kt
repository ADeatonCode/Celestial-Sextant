package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.CelestialSphereDiagram
import com.example.ui.components.InterceptLopDiagram
import com.example.ui.components.RunningFixDiagram
import com.example.ui.components.SightCorrectionDiagram
import com.example.ui.components.ViewfinderHudDiagram

private enum class HelpChapter(val label: String, val tag: String) {
    ALL("All Topics", "all"),
    QUICK_START("Quick Start", "quick_start"),
    VIEWFINDER("Viewfinder HUD", "viewfinder"),
    CORRECTIONS("Hs → Ho Math", "corrections"),
    ALMANAC("Almanac", "almanac"),
    FIX("Fix & Running Fix", "fix"),
    CALIBRATION("Calibration & Glossary", "calibration")
}

@Composable
fun HelpScreen() {
    var selectedChapter by rememberSaveable { mutableStateOf(HelpChapter.ALL) }

    fun show(chapter: HelpChapter): Boolean =
        selectedChapter == HelpChapter.ALL || selectedChapter == chapter

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("help_manual_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Illustrated Hero Banner
            item(key = "hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(178.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                            RoundedCornerShape(20.dp)
                        )
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_help_guide_hero_1797405409862),
                        contentDescription = stringResource(R.string.help_hero_cd),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.42f to MaterialTheme.colorScheme.background.copy(alpha = 0.52f),
                                        1.0f to MaterialTheme.colorScheme.background.copy(alpha = 0.94f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "ILLUSTRATED FIELD MANUAL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.help_manual_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.help_manual_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Chapter Quick-Jump Chips
            item(key = "chapters") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(HelpChapter.entries, key = { it.tag }) { chapter ->
                        FilterChip(
                            selected = selectedChapter == chapter,
                            onClick = { selectedChapter = chapter },
                            label = { Text(chapter.label) },
                            modifier = Modifier.testTag("help_chip_${chapter.tag}")
                        )
                    }
                }
            }

            // Quick Start 4-Step Workflow
            if (show(HelpChapter.QUICK_START)) {
                item(key = "quick_start") {
                    HelpSectionCard(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Quick Start: From Sight to Celestial Fix",
                        subtitle = "Follow these four steps on deck to shoot a sight and plot your position."
                    ) {
                        StepRow(
                            step = "1",
                            title = "Calibrate Compass & Align Sky",
                            detail = "Wave your phone in a slow figure-8 away from metal. In the Sextant tab, aim at the Moon, Sun (use a proper solar filter!), or a bright star and tap Align to zero out lens pitch (IE) and compass bias."
                        )
                        StepRow(
                            step = "2",
                            title = "Select Body & Limb",
                            detail = "Choose any of the 64 bodies from the quick bar or the Almanac tab. For the Sun or Moon, pick LL (Lower Limb), CTR (Center), or UL (Upper Limb). Stars and planets always use center."
                        )
                        StepRow(
                            step = "3",
                            title = "Steady & Capture Sight",
                            detail = "Center the body inside the brass target ring until Jitter σ drops low and DAMP LOCK engages. Tap Shoot Sight (or Closest to auto-identify the body nearest your crosshair) for a 2.5-second swell-averaged reading."
                        )
                        StepRow(
                            step = "4",
                            title = "Solve Stationary or Running Fix",
                            detail = "Open Fix & Log to review your LOPs on the plotting sheet. Capture 2 or more bodies separated by 60°–120° in azimuth, choose Stationary or Running Fix (Course & Speed), and inspect your solved latitude/longitude."
                        )
                    }
                }
            }

            // Chapter 1: Optical Viewfinder & HUD
            if (show(HelpChapter.VIEWFINDER)) {
                item(key = "viewfinder") {
                    HelpSectionCard(
                        icon = Icons.Outlined.CameraAlt,
                        title = "1. Optical Viewfinder & HUD Controls",
                        subtitle = "What every readout, reticle mark, and deck button does on the Sextant screen."
                    ) {
                        ViewfinderHudDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        GuideBullet(
                            label = "UTC / UT Chronometer & USNO / IMCCE Toggle",
                            body = "Celestial navigation relies on exact Greenwich time (4 seconds of time = 1 nautical mile at the equator). Tap the top-left pill to switch between USNO (English / UTC) and IMCCE France (French / UT) conventions."
                        )
                        GuideBullet(
                            label = "AR Sky Overlay & Zoom (1× to 4×)",
                            body = "Toggle AR to project live sky markers for all 64 Almanac bodies onto the camera feed using your camera's measured optical Field of View (FOV). Use Zoom to inspect the Sun/Moon limb or faint stars more closely."
                        )
                        GuideBullet(
                            label = "Align (One-Tap Optical Calibration)",
                            body = "Centers a known body (or taps Nearest in the HUD) to automatically solve both Altitude Index Error (IE) and Compass Azimuth Bias so the AR overlay matches the real sky."
                        )
                        GuideBullet(
                            label = "Shoot Sight vs. Closest",
                            body = "Both run a 2.5-second swell-averaging burst and save a reduced sight to your active Fix Session. Shoot Sight logs your selected target; Closest automatically identifies whichever of the 64 bodies sits closest to your crosshair."
                        )
                        GuideBullet(
                            label = "Adaptive Damping (τ) & Micrometer Trim",
                            body = "While panning, the sensor switches to SLEW FAST so stars never lag. When you hold steady, DAMP LOCK smoothly engages your τ setting (0.15 s – 3.50 s) to calm boat roll. Use − / + Micrometer Trim for fine 0.1' drum adjustments."
                        )
                        GuideBullet(
                            label = "Red Bridge Night-Vision Mode",
                            body = "Tap the moon icon (or switch in Calibrate) to convert every screen and diagram to deep marine red, protecting your scotopic night vision during twilight star sights."
                        )
                    }
                }
            }

            // Chapter 2: Sight Reduction (Hs -> Ha -> Ho)
            if (show(HelpChapter.CORRECTIONS)) {
                item(key = "corrections") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Straighten,
                        title = "2. Sight Reduction: Converting Hs to Ho",
                        subtitle = "How raw sextant altitude is corrected for instrument error, horizon dip, atmosphere, and body size."
                    ) {
                        SightCorrectionDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        FormulaStrip(
                            title = "Correction Pipeline",
                            formula = "Ha = Hs + IE − Dip    •    Ho = Ha − R ± SD + HP"
                        )
                        GuideBullet(
                            label = "Index Error (IE)",
                            body = "Small mechanical or camera-mount pitch offset in arcminutes. Set automatically via Align or adjusted manually in Calibrate."
                        )
                        GuideBullet(
                            label = "Dip of the Sea Horizon",
                            body = "Because Earth curves away below your deck, the visible sea horizon lies slightly below true horizontal by 1.76' × √(height in meters). When Artificial / Bubble Horizon is ON, the phone measures from its internal gravity vector so Dip = 0.0'."
                        )
                        GuideBullet(
                            label = "Atmospheric Refraction (R)",
                            body = "Earth's atmosphere bends light downward, making bodies appear higher than they truly are—especially near the horizon. The engine applies Bennett's formula scaled for your Temperature (°C) and Barometric Pressure (hPa)."
                        )
                        GuideBullet(
                            label = "Semi-Diameter (SD) & Horizontal Parallax (HP)",
                            body = "For the Sun and Moon (~15'–16' radius), Lower Limb (LL) adds +SD and Upper Limb (UL) subtracts −SD to reach body center. Parallax corrects for observing from Earth's surface instead of Earth's center (up to ~61' for the Moon)."
                        )
                    }
                }
            }

            // Chapter 3: The 64-Body Nautical Almanac
            if (show(HelpChapter.ALMANAC)) {
                item(key = "almanac") {
                    HelpSectionCard(
                        icon = Icons.Outlined.MenuBook,
                        title = "3. The 64-Body Nautical Almanac",
                        subtitle = "All 57 official Selected Navigational Stars, Polaris, 4 planets, Sun, and Moon—computed offline on your device."
                    ) {
                        CelestialSphereDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        GuideBullet(
                            label = "GHA, SHA, LHA & Declination",
                            body = "Declination (Dec) is a body's celestial latitude north or south of the equator. Greenwich Hour Angle (GHA) is its longitude west of Greenwich. Stars list Sidereal Hour Angle (SHA) west of Aries (♈), so GHA★ = GHA♈ + SHA★. Combining GHA with your DR Longitude yields Local Hour Angle (LHA)."
                        )
                        GuideBullet(
                            label = "Full Official Catalog (64 Bodies)",
                            body = "Includes Sun, Moon, Venus, Mars, Jupiter, Saturn, Polaris (α UMi), and every official USNO / HMNAO / IMCCE star from #1 Alpheratz to #57 Markab with Bayer designations, magnitudes, annual proper motion, and rigorous IAU precession from J2000.0."
                        )
                        GuideBullet(
                            label = "Visible Filter & Quick Target Load",
                            body = "Use the Visible chip to list only bodies currently above your horizon (Hc > 0°), or search by English name, French name, Bayer letters (e.g. α CMa), or official star number (#18). Tap any body card to load it directly into the Sextant viewfinder."
                        )
                    }
                }
            }

            // Chapter 4 & 5: Marcq St-Hilaire LOP & Farley Running Fix
            if (show(HelpChapter.FIX)) {
                item(key = "lop_intercept") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Explore,
                        title = "4. Marcq St-Hilaire Intercept & Lines of Position",
                        subtitle = "Turning a single altitude sight into a Line of Position (LOP) on the plotting sheet."
                    ) {
                        InterceptLopDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        FormulaStrip(
                            title = "Intercept Rule (HoMoTo — Ho More Toward)",
                            formula = "a (nm) = (Ho − Hc) × 60    •    LOP lies at Zn ± 90°"
                        )
                        GuideBullet(
                            label = "Computed Altitude (Hc) & True Azimuth (Zn)",
                            body = "Using your Assumed / Dead Reckoning Position (AP/DR), the app solves the spherical navigation triangle to predict the exact altitude Hc and true compass bearing Zn you would see if you stood at AP."
                        )
                        GuideBullet(
                            label = "Toward vs. Away",
                            body = "If your measured Ho is greater than Hc, you are closer to the body than assumed—plot the intercept Toward (T) along Zn. If Ho < Hc, plot Away (A). One arcminute of altitude equals exactly 1 nautical mile."
                        )
                        GuideBullet(
                            label = "Best Star Geometry",
                            body = "A single LOP places you somewhere along a line. Crossing 2 LOPs near 90°—or 3+ LOPs spread evenly around the horizon (like a 3-star twilight round)—minimizes position error and forms a tight triangle."
                        )
                    }
                }

                item(key = "farley_fix") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Explore,
                        title = "5. Farley \"Teacup\" Stationary & Running Fix",
                        subtitle = "Solving multi-sight fixes while anchored or underway, plus managing unlimited cloud Fix Sessions."
                    ) {
                        RunningFixDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        FormulaStrip(
                            title = "Farley Least-Squares Running Fix",
                            formula = "p1 = Doffset / 60  •  p2 = (Roffset / 60) × cos(Zn − TC)"
                        )
                        GuideBullet(
                            label = "Unlimited Fix Sessions",
                            body = "In Fix & Log, tap New Fix to organize voyages, twilight rounds, or morning sun-run-sun fixes. Each session stores its own Assumed Position, Stationary/Running mode, True Course (TC), Speed (kn), and linked sights—all synced to your account."
                        )
                        GuideBullet(
                            label = "Stationary vs. Running Fix",
                            body = "Anchored or taking rapid star sights? Use Stationary (Roffset = 0). Taking sights hours apart while sailing (like a morning + noon sun fix)? Toggle Running Fix and enter True Course (TC) and Speed in knots—the solver automatically advances earlier LOPs to the latest sight time."
                        )
                        GuideBullet(
                            label = "Farley Worksheet & Auto-Iteration",
                            body = "Expand the Farley Worksheet card to inspect every intermediate value (A, B, C, D, E, G, LON_I, LAT_I, and dist). If your initial Assumed Position is more than 20 nm from the fix, the solver automatically re-iterates from the improved fix until dist < 20 nm."
                        )
                        GuideBullet(
                            label = "Manual Marine Sextant Logging (+ Log)",
                            body = "Using a traditional brass or plastic sextant? Tap + Log in Fix & Log to enter your measured Hs directly—the app reduces it using the exact same Almanac and Farley solver."
                        )
                    }
                }
            }

            // Chapter 6: Calibration Tips & Glossary
            if (show(HelpChapter.CALIBRATION)) {
                item(key = "calibration_tips") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Tune,
                        title = "6. Calibration Best Practices",
                        subtitle = "Getting the cleanest sensor readings from a smartphone at sea or ashore."
                    ) {
                        GuideBullet(
                            label = "Magnetometer Health",
                            body = "Phone compasses are sensitive to steel rails, boat engines, speakers, and magnetic phone cases. Hold the phone away from metal and trace a slow figure-8 whenever Compass reads Low or Unreliable."
                        )
                        GuideBullet(
                            label = "Artificial vs. Sea Horizon",
                            body = "Keep Artificial / Bubble Horizon ON when sighting with the camera reticle (the phone measures altitude relative to Earth's gravity, so Dip = 0'). Turn it OFF and enter Height of Eye only when logging manual sea-horizon sights from a real sextant."
                        )
                        GuideBullet(
                            label = "Choosing Damping τ",
                            body = "Ashore or in a calm anchorage, use 0.3–0.8 s for quick response. On a rolling deck in swell, raise τ to 1.5–3.0 s so wave motion averages smoothly around the true altitude."
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                                    RoundedCornerShape(12.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Sun Safety Warning & Solar Filter Guide",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "Never look directly at the Sun with naked eyes or standard sunglasses, and avoid aiming an unfiltered camera lens at a bright Sun. A proper solar filter protects both your vision and your phone sensor—and turns blinding glare into a crisp disk so you can accurately sight the Lower Limb (LL) or Upper Limb (UL).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                GuideBullet(
                                    label = "For Your Eyes (Observer)",
                                    body = "• ISO 12312-2 Certified Solar Eclipse Glasses or handheld solar viewers (inspect for scratches or pinholes before each use).\n• Shade 14 Welding Filter Glass (true Shade #14 arc-welding lens; lighter Shade 10–12 glass is too bright for direct solar viewing)."
                                )
                                GuideBullet(
                                    label = "For the Phone Camera Lens",
                                    body = "• Clip-on Smartphone Solar Filter (ND 100,000 / 16.5-stop, OD 5.0) or a small square of ISO 12312-2 solar filter film (such as Baader AstroSolar OD 5.0 or Thousand Oaks Polymer) taped smoothly over the rear lens.\n• A 2\" × 4.25\" Shade 14 Welding Filter Plate held flat against the camera lens also works well as a rugged marine filter (produces a sharp green-tinted solar disk)."
                                )
                                GuideBullet(
                                    label = "Where to Buy Certified Filters",
                                    body = "• Welding Supply & Hardware Stores: Local welding shops (Airgas, Linde), Home Depot, Lowe's, Harbor Freight, or Grainger carry Shade 14 replacement welding glass plates (usually $5–$12).\n• Astronomy & Camera Retailers: B&H Photo, Adorama, Agena Astro, High Point Scientific, Celestron, and Thousand Oaks Optical sell ISO 12312-2 eclipse glasses, clip-on phone solar lenses, and cut-to-fit solar film sheets.\n• Online Tip: Verify the product carries the ISO 12312-2 rating and comes from a vetted seller on the American Astronomical Society (AAS) Safe Solar Filter Suppliers list."
                                )
                            }
                        }
                    }
                }

                item(key = "glossary") {
                    HelpSectionCard(
                        icon = Icons.Outlined.MenuBook,
                        title = "Navigator's Quick Glossary",
                        subtitle = "Every abbreviation and symbol used across Celestial Sextant."
                    ) {
                        val glossary = listOf(
                            "Hs" to "Sextant Altitude — raw angle measured before corrections.",
                            "Ha" to "Apparent Altitude — Hs corrected for Index Error (IE) and Dip.",
                            "Ho" to "Observed Altitude — fully corrected true altitude (Refraction, SD, HP).",
                            "Hc" to "Computed Altitude — predicted altitude from your Assumed Position.",
                            "Zn" to "True Azimuth — compass bearing (000°–359.9° True) toward the body.",
                            "a (T / A)" to "Intercept — Ho − Hc in nautical miles (Toward or Away along Zn).",
                            "LOP" to "Line of Position — line perpendicular to Zn where your vessel lies.",
                            "DR / AP" to "Dead Reckoning / Assumed Position — starting Lat/Lon for reduction.",
                            "GHA / SHA" to "Greenwich / Sidereal Hour Angle — westward celestial longitude.",
                            "LHA / Dec" to "Local Hour Angle & Declination — body coordinates for your position.",
                            "IE / Dip" to "Index Error (instrument pitch offset) & Sea Horizon Dip angle.",
                            "LL / UL" to "Lower Limb / Upper Limb — bottom or top edge of Sun or Moon disk.",
                            "SD / HP" to "Semi-Diameter (body angular radius) & Horizontal Parallax.",
                            "TC / Roffset" to "True Course (°) & Running-Fix advance distance (Speed × Δt).",
                            "τ / σ" to "Damping time constant (seconds) & live altitude jitter (arcminutes)."
                        )
                        glossary.forEachIndexed { idx, (term, definition) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = term,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(86.dp)
                                )
                                Text(
                                    text = definition,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (idx < glossary.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                )
                            }
                        }
                    }
                }
            }

            // Safety Reminder Footer
            item(key = "safety_footer") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            RoundedCornerShape(14.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Training & Companion Notice: Celestial Sextant is an educational and sight-reduction aid. Always verify offshore navigation with certified marine sextants, official almanacs, and approved charts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HelpSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun StepRow(
    step: String,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GuideBullet(
    label: String,
    body: String
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun FormulaStrip(
    title: String,
    formula: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = formula,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold
        )
    }
}
