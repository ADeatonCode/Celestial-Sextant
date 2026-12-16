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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.data.SextantSettings
import com.example.ui.components.DampingWaveformCanvas
import java.util.Locale

@Composable
fun CalibrateScreen(
    liveState: LiveSextantUiState,
    userEmail: String?,
    onUpdateDampingTau: (Double) -> Unit,
    onUpdateCalibration: ((SextantSettings) -> SextantSettings) -> Unit,
    onResetOpticalCalibration: () -> Unit,
    onSyncDrFromPhoneGps: () -> Unit,
    onOpenHelp: () -> Unit,
    onSignOut: () -> Unit
) {
    val settings = liveState.settings
    var drLatInput by remember(settings.drLatDeg) {
        mutableStateOf(String.format(Locale.US, "%.4f", settings.drLatDeg))
    }
    var drLonInput by remember(settings.drLonDeg) {
        mutableStateOf(String.format(Locale.US, "%.4f", settings.drLonDeg))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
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
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Instrument & Sensor Calibration",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Tune adaptive swell dampening, optical sky alignment (IE & compass bias), refraction, and DR position.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Sensor-Fusion & Velocity-Adaptive Dampening Card
            item {
                CalibrationCard(title = "9-DOF Fusion & Adaptive Dampening") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (liveState.sensor.hasRotationVector) "9-DOF: FUSED" else "ACCEL/GYRO",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "Compass: ${liveState.sensor.compassAccuracy.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (liveState.sensor.compassAccuracy.needsFigureEight) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                        Text(
                            text = String.format(Locale.US, "Lens: %.1f°", liveState.cameraVerticalFovDeg),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (liveState.sensor.compassAccuracy.needsFigureEight) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Magnetometer needs calibration: step away from metal and wave phone in a slow figure-8 motion.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    DampingWaveformCanvas(
                        rawHistory = liveState.sensor.rawHistory,
                        dampedHistory = liveState.sensor.dampedHistory
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Steady-Hold Damping (τ)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.2f s (live %.2f s)",
                                settings.dampingTauSec,
                                liveState.sensor.effectiveTauSec
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.dampingTauSec.toFloat(),
                        onValueChange = { onUpdateDampingTau(it.toDouble()) },
                        valueRange = 0.15f..3.5f,
                        modifier = Modifier.testTag("calibration_damping_slider")
                    )
                    Text(
                        text = "Adaptive mode tracks fast while panning so stars never lag, then automatically engages full τ damping when holding steady without shifting calibration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2. Optical Display Alignment (IE & Compass Bias)
            item {
                CalibrationCard(title = "Optical Display Alignment (IE & Compass)") {
                    Text(
                        text = "Tip: On the Sextant viewfinder, aim at the Moon, Sun (selecting LL or UL), or a bright star and tap Align to lock both offsets automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SliderRow(
                        label = "Altitude Index Error (IE)",
                        valueText = String.format(Locale.US, "%+.1f'", settings.indexErrorArcMin),
                        value = settings.indexErrorArcMin.toFloat().coerceIn(-180f, 180f),
                        range = -180f..180f,
                        onChange = { v -> onUpdateCalibration { it.copy(indexErrorArcMin = v.toDouble()) } }
                    )
                    SliderRow(
                        label = "Compass Azimuth Bias",
                        valueText = String.format(Locale.US, "%+.1f°", settings.azimuthBiasDeg),
                        value = settings.azimuthBiasDeg.toFloat().coerceIn(-180f, 180f),
                        range = -180f..180f,
                        onChange = { v -> onUpdateCalibration { it.copy(azimuthBiasDeg = v.toDouble()) } }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onResetOpticalCalibration,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibration_reset_optical_button")
                    ) {
                        Text("Reset Optical Offsets (IE 0.0' • Az 0.0°)")
                    }
                }
            }

            // 3. Almanac Standard & Night Vision
            item {
                CalibrationCard(title = "Almanac Standard & Bridge Lighting") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AlmanacStandard.entries.forEachIndexed { idx, std ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = AlmanacStandard.entries.size
                                ),
                                selected = settings.almanacStandard == std,
                                onClick = { onUpdateCalibration { it.copy(almanacStandard = std) } }
                            ) {
                                Text(if (std == AlmanacStandard.USNO) "USNO" else "IMCCE (France)")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Red Bridge Night-Vision Mode", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Preserves dark-adapted vision during star & twilight sights.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.nightVisionRed,
                            onCheckedChange = { enabled ->
                                onUpdateCalibration { it.copy(nightVisionRed = enabled) }
                            },
                            modifier = Modifier.testTag("calibration_night_vision_switch")
                        )
                    }
                }
            }

            // 4. Optical Corrections (Height of Eye, Artificial Horizon, Refraction)
            item {
                CalibrationCard(title = "Sight Reduction Corrections (Hs → Ho)") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Artificial / Bubble Horizon", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Uses phone gravity vector (Dip = 0'). Turn off if sighting sea horizon.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.artificialHorizon,
                            onCheckedChange = { enabled ->
                                onUpdateCalibration { it.copy(artificialHorizon = enabled) }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (!settings.artificialHorizon) {
                        SliderRow(
                            label = "Height of Eye",
                            valueText = String.format(Locale.US, "%.1f m", settings.heightOfEyeMeters),
                            value = settings.heightOfEyeMeters.toFloat(),
                            range = 0f..30f,
                            onChange = { v -> onUpdateCalibration { it.copy(heightOfEyeMeters = v.toDouble()) } }
                        )
                    }
                    SliderRow(
                        label = "Air Temp (Refraction)",
                        valueText = String.format(Locale.US, "%.0f °C", settings.temperatureCelsius),
                        value = settings.temperatureCelsius.toFloat(),
                        range = -10f..45f,
                        onChange = { v -> onUpdateCalibration { it.copy(temperatureCelsius = v.toDouble()) } }
                    )
                    SliderRow(
                        label = "Barometric Pressure",
                        valueText = String.format(Locale.US, "%.0f hPa", settings.pressureHpa),
                        value = settings.pressureHpa.toFloat(),
                        range = 950f..1050f,
                        onChange = { v -> onUpdateCalibration { it.copy(pressureHpa = v.toDouble()) } }
                    )
                }
            }

            // 4. Dead Reckoning (DR) Assumed Position
            item {
                CalibrationCard(title = "Dead Reckoning (DR) Position") {
                    Text(
                        text = "Initial assumed position for Marcq St-Hilaire LOP plotting: ${AlmanacEngine.formatLat(settings.drLatDeg)}, ${AlmanacEngine.formatLon(settings.drLonDeg)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = drLatInput,
                            onValueChange = { drLatInput = it },
                            label = { Text("DR Lat (+N/-S)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = drLonInput,
                            onValueChange = { drLonInput = it },
                            label = { Text("DR Lon (+E/-W)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val lat = drLatInput.toDoubleOrNull()?.coerceIn(-89.9, 89.9)
                                val lon = drLonInput.toDoubleOrNull()?.coerceIn(-180.0, 180.0)
                                if (lat != null && lon != null) {
                                    onUpdateCalibration { it.copy(drLatDeg = lat, drLonDeg = lon) }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apply DR")
                        }
                        FilledTonalButton(
                            onClick = onSyncDrFromPhoneGps,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.MyLocation, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Use GPS")
                        }
                    }
                }
            }

            // 5. Navigator Account & Cloud Sync
            item {
                CalibrationCard(title = "Navigator Cloud Account") {
                    Text(
                        text = "Signed in as ${userEmail ?: "Authenticated Navigator"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out")
                    }
                }
            }

            // 6. Illustrated Help & Field Manual
            item {
                CalibrationCard(title = "Field Manual & Help") {
                    Text(
                        text = "Learn every viewfinder symbol, sight reduction correction (Hs → Ho), Almanac coordinate, and Farley Running Fix diagram.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onOpenHelp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibrate_open_help_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.open_help_manual_button))
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun CalibrationCard(
    title: String,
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
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range
        )
    }
}
