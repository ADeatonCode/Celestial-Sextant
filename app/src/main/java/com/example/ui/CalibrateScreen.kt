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
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiOff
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
import com.example.BuildConfig
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.data.SextantSettings
import com.example.sensors.SeaStateProfile
import com.example.ui.components.DampingWaveformCanvas
import java.util.Locale

// Settings and tune-up screen where you calm down shaky readings, fix compass offsets,
// set weather/elevation for air-bending math, pick night mode, and sign out.
@Composable
fun CalibrateScreen(
    liveState: LiveSextantUiState,
    userEmail: String?,
    onUpdateDampingTau: (Double) -> Unit,
    onUpdateCalibration: ((SextantSettings) -> SextantSettings) -> Unit,
    onResetOpticalCalibration: () -> Unit,
    onSyncDrFromPhoneGps: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenDebugBenchmark: () -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    isOfflineMode: Boolean = false,
    pendingOfflineCounts: Pair<Int, Int> = 0 to 0,
    onSyncOfflineToCloud: () -> Unit = {},
    onExitOfflineToSignIn: () -> Unit = {},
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

            // Card 1: Shake-smoothing slider and live wiggle graph.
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

            // Card 2: Manual sliders for fine-tuning lens tilt (IE) and compass offset.
            item {
                CalibrationCard(title = "Optical Display Alignment (IE & Compass)") {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Tip: Open the Align tab at the bottom for 3-Body, 2-Body, or 1-Body alignment. Saved tilt: N%+.1f' E%+.1f'.",
                            settings.tiltNorthArcMin,
                            settings.tiltEastArcMin
                        ),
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
                        Text("Reset Optical Offsets (IE 0.0' • Tilt 0.0' • AR 0.0°)")
                    }
                }
            }

            // Card 2b: Lifeboat-Grade A–B / A–B–A Roll-Flip & Stillness Gate settings.
            item {
                CalibrationCard(title = "Lifeboat A–B / A–B–A & Stillness Gate") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("180° Roll-Flip Protocol (A–B / A–B–A)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Uses 2-point (A → B) or 3-point (A → B → A') flips with 3× averaging per phase, then logs into the selected Fix.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.abaCaptureEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateCalibration { it.copy(abaCaptureEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("calibration_aba_switch")
                        )
                    }
                    if (settings.abaCaptureEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val options = listOf(3 to "A–B–A (Std)", 2 to "A–B (Alt)")
                            options.forEachIndexed { idx, (pts, label) ->
                                SegmentedButton(
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                                    selected = settings.abaFlipPoints == pts,
                                    onClick = { onUpdateCalibration { it.copy(abaFlipPoints = pts) } },
                                    modifier = Modifier.testTag("calibration_aba_points_$pts")
                                ) {
                                    Text(label, maxLines = 1)
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Sea-State Profile",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibration_sea_state_selector")
                    ) {
                        SeaStateProfile.entries.forEachIndexed { idx, profile ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = SeaStateProfile.entries.size
                                ),
                                selected = settings.seaStateProfile == profile,
                                onClick = {
                                    onUpdateCalibration { cur ->
                                        cur.copy(
                                            seaStateProfile = profile,
                                            burstSampleCount = profile.burstSampleCount,
                                            burstDurationMs = profile.burstDurationMs,
                                            stillnessAccelThresholdMps2 = profile.accelThresholdMps2,
                                            stillnessGyroThresholdRadPerSec = profile.gyroThresholdRadPerSec,
                                            abaWindowSec = maxOf(cur.abaWindowSec, profile.minAbaWindowSec)
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("calibration_sea_state_${profile.code.lowercase()}")
                            ) {
                                Text(profile.shortLabel, maxLines = 1)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = settings.seaStateProfile.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SliderRow(
                        label = "A–B–A Bracket Window",
                        valueText = "${settings.abaWindowSec} s",
                        value = settings.abaWindowSec.toFloat(),
                        range = 20f..180f,
                        onChange = { v -> onUpdateCalibration { it.copy(abaWindowSec = v.toInt()) } },
                        testTag = "calibration_aba_window_slider"
                    )
                    SliderRow(
                        label = "Burst Samples per Shot",
                        valueText = "${settings.burstSampleCount}",
                        value = settings.burstSampleCount.toFloat(),
                        range = 10f..30f,
                        onChange = { v -> onUpdateCalibration { it.copy(burstSampleCount = v.toInt()) } },
                        testTag = "calibration_burst_samples_slider"
                    )
                    SliderRow(
                        label = "Burst Averaging Window",
                        valueText = String.format(Locale.US, "%.1f s", settings.burstDurationMs / 1000.0),
                        value = (settings.burstDurationMs / 1000.0).toFloat(),
                        range = 1f..10f,
                        onChange = { v ->
                            val ms = (v * 1000f).toLong().coerceIn(1000L, 10000L)
                            onUpdateCalibration { it.copy(burstDurationMs = ms) }
                        },
                        testTag = "calibration_burst_duration_slider"
                    )
                    SliderRow(
                        label = "Accel Stillness Gate (| |a|−g |)",
                        valueText = String.format(Locale.US, "%.2f m/s²", settings.stillnessAccelThresholdMps2),
                        value = settings.stillnessAccelThresholdMps2.toFloat().coerceIn(0.02f, 1.50f),
                        range = 0.02f..1.50f,
                        onChange = { v -> onUpdateCalibration { it.copy(stillnessAccelThresholdMps2 = v.toDouble()) } },
                        testTag = "calibration_accel_gate_slider"
                    )
                    SliderRow(
                        label = "Gyro Stillness Gate (|ω|)",
                        valueText = String.format(Locale.US, "%.3f rad/s", settings.stillnessGyroThresholdRadPerSec),
                        value = settings.stillnessGyroThresholdRadPerSec.toFloat().coerceIn(0.005f, 0.40f),
                        range = 0.005f..0.40f,
                        onChange = { v -> onUpdateCalibration { it.copy(stillnessGyroThresholdRadPerSec = v.toDouble()) } },
                        testTag = "calibration_gyro_gate_slider"
                    )
                    Text(
                        text = "Each shot requires at least 5 accepted burst samples. Use Calm (0.08 m/s², 1 s) ashore; Swell (0.35 m/s², 4 s) or Rough (0.85 m/s², 8 s) on a moving boat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gravity_horizon_warning_note")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Wave heave, boat turns, and lateral acceleration tilt a gravity-referenced artificial horizon even when averaged over wave periods. Shoot on a steady course when possible and cross-check with multiple sights.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Card 3: Pick US/French almanac style and red night-vision mode.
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

            // Card 4: Your height above sea level and weather so we know how much air bends starlight.
            item {
                CalibrationCard(title = "Sight Reduction Corrections (Ha → Ho)") {
                    Text(
                        text = "Built-in gravity artificial horizon (Dip = 0'). Calibrated altitude is Ha directly. Note: wave and turn acceleration tilt gravity away from true vertical.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SliderRow(
                        label = "Observer Elevation (ASL)",
                        valueText = String.format(
                            Locale.US,
                            "%.0f m (%.0f ft)",
                            settings.observerElevationMeters,
                            settings.observerElevationMeters * 3.28084
                        ),
                        value = settings.observerElevationMeters.toFloat().coerceIn(0f, 4000f),
                        range = 0f..4000f,
                        onChange = { v -> onUpdateCalibration { it.copy(observerElevationMeters = v.toDouble()) } },
                        testTag = "calibration_elevation_slider"
                    )
                    Text(
                        text = "Your physical elevation above sea level (not star altitude) — lowers local air pressure for atmospheric factor f.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (liveState.phoneLocation.hasAltitude) {
                        val gpsElev = liveState.phoneLocation.altitudeMeters.coerceIn(0.0, 9000.0)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                onUpdateCalibration { it.copy(observerElevationMeters = gpsElev) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("calibration_sync_gps_elevation_button")
                        ) {
                            Icon(Icons.Outlined.MyLocation, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                String.format(
                                    Locale.US,
                                    "Use GPS Elevation (%.0f m / %.0f ft)",
                                    gpsElev,
                                    gpsElev * 3.28084
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    SliderRow(
                        label = "Air Temp (Refraction)",
                        valueText = String.format(Locale.US, "%.0f °C", settings.temperatureCelsius),
                        value = settings.temperatureCelsius.toFloat(),
                        range = -10f..45f,
                        onChange = { v -> onUpdateCalibration { it.copy(temperatureCelsius = v.toDouble()) } }
                    )
                    SliderRow(
                        label = "Sea-Level Pressure",
                        valueText = String.format(Locale.US, "%.0f mb", settings.pressureHpa),
                        value = settings.pressureHpa.toFloat(),
                        range = 950f..1050f,
                        onChange = { v -> onUpdateCalibration { it.copy(pressureHpa = v.toDouble()) } }
                    )
                    val localPressureMb = AlmanacEngine.effectiveStationPressureMb(
                        seaLevelPressureMb = settings.pressureHpa,
                        observerElevationMeters = settings.observerElevationMeters
                    )
                    val corr = liveState.altitudeCorrection
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Local P = %.1f mb  •  f = %.4f",
                                    localPressureMb,
                                    corr.atmosphericFactorF
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Ro = %+.2f'  •  R = Ro × f = %+.2f'  •  PA = %+.2f'",
                                    corr.standardRefractionRoArcMin,
                                    corr.refractionArcMin,
                                    corr.parallaxArcMin
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Card 5: Backup starting guess spot (used when phone GPS is off).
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

            // Card 6: Cloud account status, offline mode status, and one-tap offline-to-cloud sync.
            item {
                if (isOfflineMode) {
                    CalibrationCard(title = "Offline Local Mode") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "Working fully offline — no internet needed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "All sights, fixes, calibration, Almanac tables, and Lunars stay saved on this phone across restarts. Sign in later when back on shore to sync your logbook to Cloud Firestore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onExitOfflineToSignIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_sign_in_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign in with Google to Sync")
                        }
                    }
                } else {
                    val (pendingFixes, pendingSights) = pendingOfflineCounts
                    CalibrationCard(title = "Navigator Cloud Account") {
                        Text(
                            text = "Signed in as ${userEmail ?: "Authenticated Navigator"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (pendingFixes > 0 || pendingSights > 0) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = onSyncOfflineToCloud,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sync_offline_to_cloud_button")
                            ) {
                                Icon(Icons.Outlined.CloudUpload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sync Offline Data ($pendingFixes fix, $pendingSights sight)")
                            }
                        }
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
            }

            // Card 7: Shortcut to open the illustrated field guide.
            item {
                CalibrationCard(title = "Field Manual & Help") {
                    Text(
                        text = "Learn every viewfinder symbol, sight reduction correction (Ha → Ho), Almanac coordinate, and Farley Running Fix diagram.",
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
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onExportDiagnostics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibrate_export_diagnostics_button")
                    ) {
                        Icon(Icons.Outlined.IosShare, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export diagnostics")
                    }
                }
            }

            // Card 8: Developer / Backyard Benchmark Mode shortcut.
            item {
                CalibrationCard(title = "Developer / Backyard Benchmark") {
                    Text(
                        text = "Run a 60s flat-surface static drift test, a terrestrial A–B–A flip test, and inspect full SensorManager & Camera2 capability readouts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenDebugBenchmark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibrate_open_debug_button")
                    ) {
                        Icon(Icons.Outlined.BugReport, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Benchmark & Diagnostics")
                    }
                }
            }

            item {
                Text(
                    text = "Celestial Sextant v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 16.dp)
                        .testTag("app_version_label")
                )
            }
        }
    }
}

// Reusable rounded card wrapper used for each settings group on this screen.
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

// Reusable label + number + slider row.
@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    testTag: String? = null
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
            valueRange = range,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}
