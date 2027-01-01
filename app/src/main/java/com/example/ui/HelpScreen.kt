package com.example.ui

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.CelestialSphereDiagram
import com.example.ui.components.InterceptLopDiagram
import com.example.ui.components.RunningFixDiagram
import com.example.ui.components.SightCorrectionDiagram
import com.example.ui.components.ViewfinderHudDiagram

// Tabs at the top of the Help screen so you can jump straight to one topic.
private enum class HelpChapter(val label: String, val tag: String) {
    ALL("All Topics", "all"),
    QUICK_START("Quick Start", "quick_start"),
    VIEWFINDER("Viewfinder HUD", "viewfinder"),
    ALIGN("Sky Alignment", "align"),
    CORRECTIONS("Ha → Ho Math", "corrections"),
    ALMANAC("Almanac", "almanac"),
    FIX("Fix & Running Fix", "fix"),
    CALIBRATION("Calibration & Glossary", "calibration")
}

// The illustrated instruction book inside the app with pictures, steps, Sun safety tips, and a word list.
@Composable
fun HelpScreen(onBack: (() -> Unit)? = null) {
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
            if (onBack != null) {
                item(key = "back_bar") {
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("help_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Back")
                    }
                }
            }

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
                    AsyncDrawableImage(
                        resId = R.drawable.img_help_guide_hero_1797405409862,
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

            // Row of topic buttons so you can read everything or just one chapter.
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
                            title = "Calibrate Compass & Open Align Tab",
                            detail = "Wave your phone in a slow figure-8 away from metal. Open the Align tab at the bottom, tap AR OFF if any label blocks the star, and run a 3-Body, 2-Body, or 1-Body alignment (use a certified solar filter for the Sun!)."
                        )
                        StepRow(
                            step = "2",
                            title = "Select Body & Limb (Search or Sky Map)",
                            detail = "In the Sextant tab, pick from the bright quick bar, tap Search for all 64 CN bodies, or tap the sparkle icon to open the Sky Map with constellations—tapping any star and hitting Lock Target loads it straight onto your sight. For the Sun or Moon, pick LL, CTR, or UL."
                        )
                        StepRow(
                            step = "3",
                            title = "Center, Steady & Shoot",
                            detail = "Bring the body into the aiming reticle — optical tracking locks on automatically with no toggle needed. Tap Shoot and the app handles the rest (stillness gating, bias-cancelling A–B–A bracket or 3× rolling average, and saving immediately)."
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
                            body = "Celestial navigation relies on exact Greenwich time (4 seconds of time = 1 nautical mile at the equator). Tap the top-left pill to switch between USNO (UTC) and IMCCE (UT) conventions."
                        )
                        GuideBullet(
                            label = "AR / AR OFF Toggle, Compass Drift & 1-Tap Snap AR",
                            body = "Toggle AR to project star-finder markers and name pills for all 64 Almanac bodies onto the camera feed. Because phone compasses typically drift ±5°–15° near metal, boats, or cases—wider than the gap between neighboring stars—raw AR alone cannot reliably identify a single star. To line labels up quickly, lock one bright object you recognize (Moon, Sun, Jupiter, Sirius, or a constellation star from the Sky Map), center it in the reticle, and tap Snap AR on the target readout or inside the compass dialog. Tap AR OFF anytime for a bare crosshair."
                        )
                        GuideBullet(
                            label = "Pinch & Quick Zoom (1× to Max)",
                            body = "Pinch anywhere on the viewfinder, tap the floating 1× / 2× / 4× / 8× presets, or drag the zoom slider to magnify faint stars and Sun/Moon limbs up to your camera's hardware zoom limit."
                        )
                        GuideBullet(
                            label = "Automatic Optical Lock",
                            body = "Optical star tracking runs automatically on both the Sextant and Align tabs—there is no lock toggle to flip. Bring any bright star or planet inside the reticle and tap Shoot; a crisp square wraps around the aiming circle with edge ticks showing tracked drift (nothing is drawn over the star itself), and the app seamlessly falls back to damped IMU sensors if no bright point is visible."
                        )
                        GuideBullet(
                            label = "3-Point A–B–A (Standard) & 2-Point A–B (Alternate)",
                            body = "A–B–A 3pt (0° → 180° → 0°) is the standard mode; tap the chip beside Shoot to switch to A–B 2pt (alternate, 0° → 180°) or Auto 3× (upright only). After Shot A finishes, a compact non-blocking banner guides you to flip the phone 180° (with a Hide button) so the star and Shoot button remain visible; it auto-dismisses briefly after the flip is detected. Roll tolerance scales automatically with star altitude (±20° at the horizon up to ±40° near zenith) while still rejecting sideways tilts. When held upside-down, the HUD, AR labels, and banner rotate right-side up automatically."
                        )
                        GuideBullet(
                            label = "Burst Capture, Stillness Gate & Sea-State Presets",
                            body = "Each reading phase runs a stillness-gated burst (default Calm / Ashore: 3 × 1 s bursts of 18 samples; Moderate Swell: 2 × 4 s; Rough / Offshore: 1 × 8 s) synchronized to monotonic sensor timestamps. Samples exceeding your accel/gyro thresholds are discarded; if handheld shake rejects a Shot B retry, tap Use Swell right on the A–B–A strip to relax the gate without losing Shot A. Center the body inside the tight inner 5% reticle circle. Camera2 locks focus to infinity, disables OIS when supported (flagging OIS ON! if locked), and offers AE / AE LCK (Auto-Exposure Lock) to freeze brightness for filtered Sun sights."
                        )
                        GuideBullet(
                            label = "Automatic 3-Reading Average (Both Modes)",
                            body = "Whether you use A–B–A 180° flip mode or Auto 3× upright mode, tapping Shoot once automatically collects 3 consecutive reticle readings (using Optical Lock frames whenever a bright object is centered, or damped sensors as a fallback), averages all 3 readings with spread and standard deviation, and saves the result—no manual 3-click sequence required."
                        )
                        GuideBullet(
                            label = "Brightest Quick Bar, Sky Map & All 64 CN Search",
                            body = "The quick strip shows the brightest objects strictly above your horizon (Hc > 0°). Tap the Search icon beside Closest to browse all 64 official Nautical Almanac bodies, or tap the sparkle icon to open the interactive Sky Map with 38 constellations (pinch to zoom, toggle lines/names/↑ Look) and lock any star directly for your sight."
                        )
                        GuideBullet(
                            label = "Shoot vs. Closest & Manual Entry",
                            body = "Shoot logs your selected target using calculated true azimuth (Zn) — never raw magnetometer heading. Closest checks all 64 CN bodies inside the aiming ring (scaled with zoom). If no body sits inside the ring, you can tap Use <Nearest>, Fix AR, or still shoot and identify the object afterward by search or manual GHA/Dec entry."
                        )
                        GuideBullet(
                            label = "CAL Status Badge",
                            body = "Displays your saved Index Error (IE), N/E horizon tilt, and AR compass shift. It turns red with CHECK AR (>10° shift) or TAP TO FIX (>120' IE) if a calibration looks off; tap it to jump straight to the Align tab."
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

            // Chapter 2: Dedicated Sky Alignment Tab
            if (show(HelpChapter.ALIGN)) {
                item(key = "sky_alignment") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Explore,
                        title = "2. Sky Alignment (Dedicated Align Tab)",
                        subtitle = "Choose 3-Body, 2-Body, or 1-Body alignment, toggle AR off for unobstructed centering, and verify sky geometry."
                    ) {
                        GuideBullet(
                            label = "3-Body Align (Full Horizon Tilt Plane)",
                            body = "Sight three well-spaced bodies (~90°–120° apart in azimuth) shown on the mini 360° spread compass. Solves constant Index Error (IE), North/East horizon tilt, and AR compass bias, and checks all three GPS-free pairwise sky separations (S1↔S2, S1↔S3, S2↔S3). If stars are clustered too closely horizontally, it safely falls back to mean IE."
                        )
                        GuideBullet(
                            label = "2-Body Align (Verify Tilt or 1D Chord)",
                            body = "Great for daytime Sun + Moon pairs or quick twilight checks. Always verifies the true S1↔S2 sky separation. Choose Verify Tilt + Trim IE to check your saved 3-body plane (warns if spread >15'), or Fresh 1D Chord Tilt to fit a tilt axis when the two bodies are separated by at least 45° in azimuth."
                        )
                        GuideBullet(
                            label = "1-Body Align (Daytime Sun & Quick Trim)",
                            body = "Ideal when only the Sun is visible or for a quick mid-session check. Keep Tilt (Trim IE) adjusts only uniform IE while preserving your saved N/E tilt plane. Fresh IE (Zero Tilt) resets tilt to 0' and applies a single-target IE."
                        )
                        GuideBullet(
                            label = "AR / AR OFF Toggle & Top-15 Visible Targets",
                            body = "Use the top-right AR pill inside the Align tab whenever labels or markers distract from centering the real star or limb. Pick any of the 15 brightest objects currently above your horizon (or tap Nearest), and zoom in for crisp placement."
                        )
                        GuideBullet(
                            label = "Zero AR, Clear, Reset & Large-Shift Alerts",
                            body = "Zero AR clears only the horizontal compass shift back to 0.0° while keeping your saved IE and N/E tilt plane. Clear discards unfinished 1/3 or 2/3 points. Reset wipes IE, tilt, and AR shift back to 0. If an alignment computes |AR| > 12° or |IE| > 120', the banner warns you immediately (LARGE AR SHIFT / CHECK TARGET) so you can re-shoot cleanly."
                        )
                    }
                }
            }

            // Chapter 2: Sight Reduction (Hs -> Ha -> Ho)
            if (show(HelpChapter.CORRECTIONS)) {
                item(key = "corrections") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Straighten,
                        title = "3. Sight Reduction: Converting Ha to Ho",
                        subtitle = "How calibrated apparent altitude (with built-in gravity artificial horizon) is corrected for atmosphere, parallax, and body size."
                    ) {
                        SightCorrectionDiagram()
                        Spacer(modifier = Modifier.height(6.dp))
                        FormulaStrip(
                            title = "Sight Reduction Equations (Decimal Degrees)",
                            formula = "Ha = Hs_calibrated   (Built-in Artificial Horizon: Dip = 0')\n" +
                                "Ro = −0.0167 / tan(Ha + 7.31 / (Ha + 4.4))\n" +
                                "f = 0.28 × P_local / (T_°C + 273)   •   R = Ro × f\n" +
                                "PA = HP × cos(Ha) × (1 − sin²(Lat) / 298.25)\n" +
                                "SD_Moon = 0.2724 × HP × (1 + sin(Ha) / 230)\n" +
                                "Ho = Ha + R + PA + SD × sign_limb"
                        )
                        GuideBullet(
                            label = "Built-in Artificial Horizon (Dip = 0') & Calibration",
                            body = "Because a smartphone camera measures elevation directly from Earth's gravity vector rather than a split-mirror sea horizon, it operates inherently as an artificial/bubble horizon (Dip = 0'). Once optically aligned on a known body, instrument error is zeroed so your reading is apparent altitude Ha directly."
                        )
                        GuideBullet(
                            label = "Atmospheric Refraction (Ro, f, and R) & Observer Elevation",
                            body = "Standard refraction Ro (at 10 °C, 1010 mb) is always negative: Ro = −0.0167 / tan(Ha + 7.31 / (Ha + 4.4)). Non-standard conditions scale Ro by f = 0.28 × P_local / (T_°C + 273), where P_local adjusts sea-level pressure for your physical Observer Elevation above sea level (ASL). Final refraction R = Ro × f is always negative."
                        )
                        GuideBullet(
                            label = "Parallax-in-Altitude (PA) with Earth Oblateness",
                            body = "Corrects for observing from Earth's surface rather than its center using PA = HP × cos(Ha) × (1 − sin²(Lat) / 298.25). Significant for the Moon (HP ~54'–61'), small for Venus and the Sun (HP ≈ 0.0024°), and zero for stars."
                        )
                        GuideBullet(
                            label = "Semi-Diameter (SD) & Limb Sign",
                            body = "For the Moon, SD is derived directly from hourly HP with altitude augmentation: SD = 0.2724 × HP × (1 + sin(Ha) / 230). Lower Limb (LL) uses sign_limb = +1, Upper Limb (UL) uses sign_limb = −1, and Center (CTR) uses 0, giving Ho = Ha + R + PA + SD × sign_limb."
                        )
                    }
                }
            }

            // Chapter 3: The 64-Body Nautical Almanac
            if (show(HelpChapter.ALMANAC)) {
                item(key = "almanac") {
                    HelpSectionCard(
                        icon = Icons.Outlined.MenuBook,
                        title = "4. The 64-Body Nautical Almanac",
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
                            label = "Visible Filter, Sky Map & Quick Target Load",
                            body = "Use the Visible chip to list only bodies currently above your horizon (Hc > 0°), search by English name, French name, Bayer letters (e.g. α CMa), or official star number (#18), or switch to the Sky Map section to explore all 38 constellations visually. Tap any body card—or Lock Target on the Sky Map—to load it directly into the Sextant viewfinder."
                        )
                    }
                }
            }

            // Chapter 4 & 5: Marcq St-Hilaire LOP & Farley Running Fix
            if (show(HelpChapter.FIX)) {
                item(key = "lop_intercept") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Explore,
                        title = "5. Marcq St-Hilaire Intercept & Lines of Position",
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
                        title = "6. Farley \"Teacup\" Stationary & Running Fix",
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
                            label = "Confidence Badges & A–B–A Diagnostics",
                            body = "Every saved sight displays a quality badge: HIGH (Green: quiet A–B–A, σ < 3', |drift_AA| < 5', consistent Δflip), MEDIUM (Amber: completed A–B–A with σ 3'–10', moderate drift 5'–10', or Δflip shift), or LOW / RE-SHOOT (Red: failed stillness gate, |drift_AA| > 10', exceeded time window, or single-shot fallback). Cards log θA, θB, θA', Δflip, drift_AA, σ, quiet count, and t_mid (UTC) alongside Ho."
                        )
                        GuideBullet(
                            label = "3-Body Simultaneous Bias Solve (ΔLat, ΔLon, Δb)",
                            body = "When 3 or more sights are captured within 180 seconds across wide azimuths, Fix & Log runs a 3×3 linearized least-squares solve for (ΔLat, ΔLon, Δb) where Δb absorbs any constant residual elevation bias left after the 180° flip."
                        )
                        GuideBullet(
                            label = "Manual Sight Logging (+ Log)",
                            body = "Want to enter a pre-reduced apparent altitude Ha manually? Tap + Log in Fix & Log to enter Ha directly—the app reduces it using the exact same Almanac and Farley solver with Dip = 0'."
                        )
                    }
                }
            }

            // Chapter 6: Calibration Tips & Glossary
            if (show(HelpChapter.CALIBRATION)) {
                item(key = "calibration_tips") {
                    HelpSectionCard(
                        icon = Icons.Outlined.Tune,
                        title = "7. Calibration Best Practices",
                        subtitle = "Getting the cleanest sensor readings from a smartphone at sea or ashore."
                    ) {
                        GuideBullet(
                            label = "Magnetometer Health",
                            body = "Phone compasses are sensitive to steel rails, boat engines, speakers, and magnetic phone cases. Hold the phone away from metal and trace a slow figure-8 whenever Compass reads Low or Unreliable."
                        )
                        GuideBullet(
                            label = "Built-in Artificial Horizon",
                            body = "The phone automatically uses Earth's gravity vector as an artificial horizon (Dip = 0'). Enter your physical Observer Elevation (ASL), temperature, and sea-level pressure in Calibrate so atmospheric refraction R = Ro × f stays accurate ashore or at altitude."
                        )
                        GuideBullet(
                            label = "Choosing Damping τ",
                            body = "Ashore or in a calm anchorage, use 0.3–0.8 s for quick response. On a rolling deck in swell, raise τ to 1.5–3.0 s so wave motion averages smoothly around the true altitude."
                        )
                        GuideBullet(
                            label = "Lifeboat A–B–A Settings, Sea-State Presets & Backyard Benchmark",
                            body = "In Calibrate → Lifeboat A–B–A & Stillness Gate, toggle A–B–A mode, pick a Sea-State preset (Calm / Ashore, Moderate Swell, or Rough / Offshore), and tune the bracket window (20–180 s), burst sample count (10–30), accel threshold, and gyro threshold. Tap Open Benchmark & Diagnostics to run a 60s flat-surface static drift test, a terrestrial A–B–A flip test, and inspect full SensorManager & Camera2 capability readouts (OIS, AF infinity, AE lock, intrinsics, timestamp source)."
                        )
                        GuideBullet(
                            label = "Always-on diagnostics",
                            body = "The sextant quietly records a compact sensor, camera, GPS, and sight log for each app session so accuracy problems can be traced to hardware or software. Nothing extra is switched on. To share a session, open Calibrate and tap Export diagnostics. Logs stay on the phone until you export them."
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
                            "Ha" to "Apparent Altitude — calibrated camera altitude above the gravity artificial horizon (Dip = 0').",
                            "Ho" to "Observed Altitude — fully corrected true altitude (Refraction, PA, and SD).",
                            "Hc" to "Computed Altitude — predicted altitude from your Assumed Position.",
                            "Zn" to "True Azimuth — compass bearing (000°–359.9° True) toward the body.",
                            "a (T / A)" to "Intercept — Ho − Hc in nautical miles (Toward or Away along Zn).",
                            "LOP" to "Line of Position — line perpendicular to Zn where your vessel lies.",
                            "DR / AP" to "Dead Reckoning / Assumed Position — starting Lat/Lon for reduction.",
                            "GHA / SHA" to "Greenwich / Sidereal Hour Angle — westward celestial longitude.",
                            "LHA / Dec" to "Local Hour Angle & Declination — body coordinates for your position.",
                            "IE" to "Index Error — pitch offset removed automatically when aligning on a known body.",
                            "N / E Tilt" to "North / East horizon tilt plane (arcminutes) solved by 3-Body alignment.",
                            "AR Shift" to "Horizontal compass bias (°) applied to AR labels only; cleared via Zero AR.",
                            "Snap AR" to "1-tap shortcut that shifts AR labels onto the currently centered target without changing altitude calibration.",
                            "Sky Map" to "Interactive dome chart of 38 constellations and all 64 CN bodies; tap a star and press Lock Target to sight it.",
                            "Auto 3×" to "Single-click upright capture that automatically takes 3 consecutive reticle readings and saves their average.",
                            "A–B–A 3pt" to "Standard 3-phase bracket (0° → 180° → 0°) with non-blocking flip banner, altitude-aware roll tolerance (±20°–40°), and drift check.",
                            "A–B 2pt" to "Alternate 2-phase flip bracket (0° → 180°), each auto-averaging 3 readings, logged immediately to the selected Fix.",
                            "Δflip / drift" to "Δflip = (θA − θB)/2 (sensor flip bias); drift_AA = θA' − θA (drift check across the bracket).",
                            "Δb" to "Constant residual elevation bias solved simultaneously with (ΔLat, ΔLon) from 3+ sights in ≤180 s.",
                            "AE / AE LCK" to "Auto-Exposure Lock on the Sextant screen—freezes camera brightness and ISO for filtered Sun sights across flips.",
                            "LL / UL" to "Lower Limb / Upper Limb — bottom or top edge of Sun or Moon disk.",
                            "SD / HP" to "Semi-Diameter (body angular radius) & Horizontal Parallax.",
                            "TC / Roffset" to "True Course (°) & Running-Fix advance distance (Speed × Δt).",
                            "τ / σ" to "Damping time constant (seconds) & burst/live altitude jitter (arcminutes)."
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

// Reusable card with a little icon square, title, and subtitle for each Help chapter.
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

// Draws one numbered step (circle number + short title + explanation).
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

// Draws a bold tip heading with a plain explanation underneath.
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

// Highlighted box that shows math formulas cleanly.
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
