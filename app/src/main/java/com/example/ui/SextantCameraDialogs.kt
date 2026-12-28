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

// In-tree overlay notice shown after Shot A / Shot B so it stays upright when the phone flips 180°.
// Closes automatically once the target roll angle is detected, or anytime the user taps Close.
@Composable
internal fun AbaRollFlipPromptDialog(
    targetStep: AbaStep,
    liveRollDeg: Double,
    activeFixName: String,
    targetPoints: Int,
    isUiInverted: Boolean = false,
    onClose: () -> Unit
) {
    val isFlipTo180 = targetStep == AbaStep.SHOT_B
    val title = if (isFlipTo180) "Flip Phone 180° for Shot B" else "Right Phone Upright for Shot A'"
    val body = if (isFlipTo180) {
        if (targetPoints == 2) {
            "Rotate your phone upside-down (180° around the camera lens) to take Shot B and log the 2-point average to $activeFixName. This notice closes automatically when 180° is detected."
        } else {
            "Rotate your phone upside-down (180° around the camera lens) to take Shot B. This notice closes automatically when 180° is detected."
        }
    } else {
        "Rotate your phone back upright (0° around the camera lens) to take Shot A' and log the A–B–A average to $activeFixName. This notice closes automatically when upright is detected."
    }
    val errDeg = LifeboatAccuracyMath.rollErrorFromTargetDeg(liveRollDeg, targetStep.targetRollDeg)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onClose)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    rotationZ = if (isUiInverted) 180f else 0f
                }
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp)
                )
                .clickable(enabled = false) {}
                .testTag("aba_roll_prompt_card")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.ScreenRotation,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Roll: %+.0f° → %.0f°",
                                liveRollDeg,
                                targetStep.targetRollDeg
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = String.format(Locale.US, "%+.0f° to go", errDeg),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Button(
                    onClick = onClose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("aba_roll_prompt_dismiss")
                ) {
                    Text("Close")
                }
            }
        }
    }
}

// Friendly popup explaining how to wake up the phone compass with a figure-8 wave.
@Composable
internal fun CompassCalibrationDialog(
    liveState: LiveSextantUiState,
    onDismiss: () -> Unit,
    onResetAzimuthBias: () -> Unit,
    onOpenTargetAlign: () -> Unit
) {
    val acc = liveState.sensor.compassAccuracy
    val arBiasDeg = liveState.settings.azimuthBiasDeg
    val declinationDeg = liveState.sensor.magneticDeclinationDeg
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compass & Sky Calibration") },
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
                if (abs(arBiasDeg) > 0.5) {
                    TextButton(
                        onClick = onResetAzimuthBias,
                        modifier = Modifier.testTag("zero_ar_bias_button")
                    ) {
                        Text("Zero AR Bias (Back to Raw Compass)")
                    }
                }
                Text(
                    text = "1. Step away from cars, magnetic phone mounts, or steel railings and slowly wave your phone in a figure-8 pattern three times until status reads MED or HIGH.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "2. Point the crosshairs at the Moon, Sun (selecting LL or UL), or a known bright star and tap Align Target to zero out both altitude index error and remaining compass offset.",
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
