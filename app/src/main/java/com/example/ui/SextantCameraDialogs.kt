package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sensors.AbaStep
import com.example.sensors.LifeboatAccuracyMath
import java.util.Locale
import kotlin.math.abs

// Small floating bar after Shot A or Shot B that tells you which way to turn the phone.
// It never dims the screen, so you can always see your star and tap Shoot.
@Composable
internal fun AbaRollFlipPromptDialog(
    targetStep: AbaStep,
    liveRollDeg: Double,
    liveAltitudeDeg: Double,
    activeFixName: String,
    targetPoints: Int,
    isUiInverted: Boolean = false,
    onClose: () -> Unit
) {
    val isFlipTo180 = targetStep == AbaStep.SHOT_B
    val effTolerance = LifeboatAccuracyMath.effectiveRollToleranceDeg(liveAltitudeDeg)
    val errDeg = LifeboatAccuracyMath.rollErrorFromTargetDeg(liveRollDeg, targetStep.targetRollDeg)
    val aligned = abs(errDeg) <= effTolerance
    val title = when {
        aligned && isFlipTo180 -> "180° Ready — Tap Shoot B"
        aligned -> "Upright Ready — Tap Shoot A'"
        isFlipTo180 -> "Flip 180° for Shot B"
        else -> "Return Upright for Shot A'"
    }
    val subtitle = when {
        aligned -> "Center your target in the ring and tap Shoot."
        isFlipTo180 && targetPoints == 2 -> "Turn phone upside-down around the lens (logs to $activeFixName)."
        isFlipTo180 -> "Turn phone upside-down around the lens (within ±${effTolerance.toInt()}°)."
        else -> "Turn phone back upright (0° around lens) to finish $activeFixName."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = if (isUiInverted) Alignment.BottomCenter else Alignment.TopCenter
    ) {
        Surface(
            color = if (aligned) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            },
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (isUiInverted) 0.dp else 108.dp, bottom = if (isUiInverted) 160.dp else 0.dp)
                .graphicsLayer {
                    rotationZ = if (isUiInverted) 180f else 0f
                }
                .border(
                    width = 1.5.dp,
                    color = if (aligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp)
                )
                .testTag("aba_roll_prompt_card")
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ScreenRotation,
                    contentDescription = null,
                    tint = if (aligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (aligned) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (aligned) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Roll %+.0f° → %.0f° (±%.0f°) • %+.0f° to go",
                            liveRollDeg,
                            targetStep.targetRollDeg,
                            effTolerance,
                            errDeg
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (aligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                }
                TextButton(
                    onClick = onClose,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("aba_roll_prompt_dismiss")
                ) {
                    Text("Hide")
                }
            }
        }
    }
}

// Helpful popup that explains why phone compasses wander, how to wave in a figure-8,
// and gives you a one-tap button to line AR star labels up on your chosen star.
@Composable
internal fun CompassCalibrationDialog(
    liveState: LiveSextantUiState,
    onDismiss: () -> Unit,
    onResetAzimuthBias: () -> Unit,
    onSnapArToTarget: () -> Unit,
    onOpenTargetAlign: () -> Unit
) {
    val acc = liveState.sensor.compassAccuracy
    val arBiasDeg = liveState.settings.azimuthBiasDeg
    val declinationDeg = liveState.sensor.magneticDeclinationDeg
    val targetName = liveState.selectedBody.displayName(liveState.settings.almanacStandard)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compass & AR Alignment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Magnetic Sensor Status: ${acc.name}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (acc.needsFigureEight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Mag Declination: %+.1f° (%s)",
                        declinationDeg,
                        if (declinationDeg >= 0.0) "E" else "W"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "AR Compass Bias: %+.1f°%s",
                        arBiasDeg,
                        if (abs(arBiasDeg) > 10.0) " (large — try Zero AR Bias)" else ""
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (abs(arBiasDeg) > 10.0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = "Phone compasses typically drift ±5°–15° near metal, cars, boats, or cases—wider than spacing between neighboring stars. Use a bright landmark you recognize (Moon, Sun, Jupiter, Sirius, or a constellation star from Sky Map) to line up AR.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!liveState.autoSelectClosest) {
                    Button(
                        onClick = {
                            onSnapArToTarget()
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("compass_snap_ar_button")
                    ) {
                        Text("Center on $targetName → Snap AR Here")
                    }
                }
                if (abs(arBiasDeg) > 0.5) {
                    TextButton(
                        onClick = onResetAzimuthBias,
                        modifier = Modifier.testTag("zero_ar_bias_button")
                    ) {
                        Text("Zero AR Bias (Back to Raw Compass)")
                    }
                }
                Text(
                    text = "Tip: Move away from magnets/steel and wave in a figure-8 until status reads MED or HIGH. For full altitude + tilt calibration, use Align on Target.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(onClick = onOpenTargetAlign) {
                Text("Align on Target")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

// Small label + number readout inside the top camera telemetry bar.
@Composable
internal fun HudMetric(label: String, value: String, highlight: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = highlight
        )
    }
}

// Quick tap button for choosing a shake-smoothing strength (Calm / Deck / Swell).
@Composable
internal fun DampingPresetChip(
    label: String,
    tauSec: Double,
    currentTau: Double,
    onSelect: (Double) -> Unit
) {
    val active = abs(currentTau - tauSec) < 0.25
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .border(
                width = 1.dp,
                color = if (active) MaterialTheme.colorScheme.secondary else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onSelect(tauSec) }
            .padding(horizontal = 9.dp, vertical = 6.dp)
            .testTag("damping_preset_${label.lowercase()}")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
