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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Concise, step-by-step quick guide dedicated to how to operate the app:
 * taking sights (A–B–A standard, A–B alternate, Auto 3×), flipping 180°,
 * logging into a fix, computing a position, and quick troubleshooting.
 */
@Composable
fun QuickGuideScreen(
    onOpenSextant: () -> Unit,
    onOpenAlign: () -> Unit,
    onOpenFixes: () -> Unit,
    onOpenFullManual: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("quick_guide_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "How to Take Sights & Fixes",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Quick field checklist for operating Celestial Sextant. For celestial navigation math and diagrams, open the full Field Manual below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Quick jump buttons
            item(key = "quick_jumps") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onOpenSextant,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guide_open_sextant_button")
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sextant", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(
                        onClick = onOpenAlign,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guide_open_align_button")
                    ) {
                        Icon(Icons.Outlined.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Align", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(
                        onClick = onOpenFixes,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("guide_open_fixes_button")
                    ) {
                        Icon(Icons.Outlined.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fixes", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Card 1: Before You Shoot
            item(key = "setup") {
                GuideSectionCard(
                    title = "1. Before You Shoot",
                    icon = Icons.Outlined.CheckCircle,
                    accent = MaterialTheme.colorScheme.secondary
                ) {
                    GuideBullet("Allow Camera & GPS so star labels scale correctly and your assumed position is pre-filled. (No GPS? Enter Dead Reckoning Lat/Lon in Calibrate.)")
                    GuideBullet("Check the top MAG pill. If it reads LOW or CAL, wave the phone in a slow figure-8 three times away from metal or magnets.")
                    GuideBullet("Optional: open the Align tab and center 1–3 known stars, the Moon, or a filtered Sun to remove compass shift and pitch index error.")
                    GuideBullet("Open Fixes first and select (or create) the Fix session where you want new sights logged.")
                }
            }

            // Card 2: Capture Modes
            item(key = "modes") {
                GuideSectionCard(
                    title = "2. Choose a Capture Mode",
                    icon = Icons.Outlined.ScreenRotation,
                    accent = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = "Tap the mode chip next to Shoot on the Sextant tab to cycle:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ModeRow(
                        badge = "A–B–A 3pt",
                        tag = "STANDARD",
                        description = "Takes Shot A (0°), flips 180° for Shot B, then returns to 0° for Shot A'. Cancels sensor bias and checks drift for HIGH confidence."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ModeRow(
                        badge = "A–B 2pt",
                        tag = "ALTERNATE",
                        description = "Takes Shot A (0°) and flips 180° for Shot B, then logs right away. Faster, but capped at MEDIUM confidence (no A' drift check)."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ModeRow(
                        badge = "Auto 3×",
                        tag = "QUICK",
                        description = "Takes 3 steady reticle readings upright with no 180° flip. Best for quick checks or sighting practice."
                    )
                }
            }

            // Card 3: Taking a Sight Step by Step
            item(key = "take_sight") {
                GuideSectionCard(
                    title = "3. Taking a Sight",
                    icon = Icons.Outlined.CameraAlt,
                    accent = MaterialTheme.colorScheme.primary
                ) {
                    NumberedStep(
                        num = 1,
                        title = "Pick your target",
                        detail = "Tap a body chip at the bottom (or tap Closest). For the Sun or Moon, pick the limb: LL (lower edge), UL (upper edge), or CTR."
                    )
                    NumberedStep(
                        num = 2,
                        title = "Zoom in & center inside the 5% ring",
                        detail = "Pinch or tap 2× / 4× / 8×. Place the star or limb inside the tiny inner center circle. Optical Lock runs automatically and turns the box green when locked."
                    )
                    NumberedStep(
                        num = 3,
                        title = "Hold steady & tap Shoot (Shot A, 0°)",
                        detail = "Brace your elbows and keep the phone portrait level. When you tap Shoot, the app automatically takes 3 still reticle readings and averages them."
                    )
                    NumberedStep(
                        num = 4,
                        title = "Flip 180° upside-down for Shot B",
                        detail = "After Shot A, a flip prompt appears and closes automatically once 180° is detected (or tap Close). Labels and buttons turn right-side up while the sky stays locked. Re-center the same body and tap Shoot. (A–B 2pt logs the sight to your active fix here.)"
                    )
                    NumberedStep(
                        num = 5,
                        title = "Right the phone for Shot A' (A–B–A only)",
                        detail = "Rotate back upright (0°) — the prompt closes automatically when level. Re-center the body and tap Shoot to save the reduced sight to your active fix."
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Sun safety: never aim at the Sun without a certified solar filter over the lens, and tap AE to lock exposure across flips.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Card 4: Computing a Fix Step by Step
            item(key = "compute_fix") {
                GuideSectionCard(
                    title = "4. Computing a Fix",
                    icon = Icons.Outlined.Explore,
                    accent = MaterialTheme.colorScheme.secondary
                ) {
                    NumberedStep(
                        num = 1,
                        title = "Create or pick a Fix session",
                        detail = "On the Fixes tab, tap New Fix to keep each round of sights separate. Choose Stationary (anchored/land) or Running Fix (enter True Course & Speed in knots if moving)."
                    )
                    NumberedStep(
                        num = 2,
                        title = "Log 2 or more bodies spread apart",
                        detail = "Aim for azimuths separated by 60°–120° (for example, one East/SE and one West/SW). Every completed sight logs into your selected fix automatically."
                    )
                    NumberedStep(
                        num = 3,
                        title = "Review badges & toggle sights",
                        detail = "Check each sight's HIGH / MEDIUM / LOW badge, θA / θB / Δflip, and mode (A–B–A 3-PT vs A–B 2-PT). Use the checkbox on any sight to include or exclude it."
                    )
                    NumberedStep(
                        num = 4,
                        title = "Read your position & plotting sheet",
                        detail = "View your solved Latitude / Longitude, RMS residual (nm), and Line of Position plot. For the best accuracy, shoot 3+ bodies within 3 minutes to solve out any remaining constant bias."
                    )
                    GuideBullet("Have a pre-reduced Ha from another sextant? Tap + Log in Fixes to enter it manually.")
                }
            }

            // Card 5: Troubleshooting & Quick Tips
            item(key = "tips") {
                GuideSectionCard(
                    title = "5. Quick Tips & Troubleshooting",
                    icon = Icons.Outlined.Lightbulb,
                    accent = MaterialTheme.colorScheme.primary
                ) {
                    GuideBullet("AR labels don't match the real stars? Wave in a figure-8 (MAG badge), then run Align on 1–3 bright known bodies.")
                    GuideBullet("Sight rejected as too shaky? Rest your elbows against your chest or a railing, wait for the green STILL status, and tap Shoot smoothly.")
                    GuideBullet("Got a MEDIUM or LOW badge? Keep Shot A → B → A' under 60 seconds, use A–B–A 3pt mode, and keep the star inside the inner 5% ring.")
                    GuideBullet("Observing at night? Tap the Moon icon in the top-right bar of Sextant to switch to Night-Vision Red mode.")
                }
            }

            // Full manual shortcut
            item(key = "full_manual") {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            RoundedCornerShape(16.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Want the Diagrams & Sight-Reduction Math?",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Open the illustrated Field Manual for HUD symbol diagrams, Ha → Ho corrections, Almanac coordinates, and Farley Running Fix visuals.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onOpenFullManual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("guide_open_full_manual_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Illustrated Field Manual")
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun GuideSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun NumberedStep(
    num: Int,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
        ) {
            Text(
                text = num.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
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
private fun GuideBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.secondary
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ModeRow(
    badge: String,
    tag: String,
    description: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                text = tag,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
