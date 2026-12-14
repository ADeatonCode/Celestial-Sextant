package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.ObservedLimb
import com.example.ui.components.DampingWaveformCanvas
import com.example.ui.components.SextantReticleCanvas
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun SextantCameraScreen(
    liveState: LiveSextantUiState,
    sightCount: Int,
    onSelectAlmanac: (AlmanacStandard) -> Unit,
    onSelectBody: (com.example.almanac.CelestialBody) -> Unit,
    onSelectLimb: (ObservedLimb) -> Unit,
    onUpdateDampingTau: (Double) -> Unit,
    onAdjustMicrometer: (Double) -> Unit,
    onToggleNightVision: () -> Unit,
    onShootSight: () -> Unit,
    onPermissionsUpdated: () -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        onPermissionsUpdated()
    }

    LaunchedEffect(zoomRatio, boundCamera) {
        boundCamera?.cameraControl?.setZoomRatio(zoomRatio)
    }

    val utcFormatter = remember {
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val utcClock = remember(liveState.utcEpochMs) {
        "${utcFormatter.format(Date(liveState.utcEpochMs))} ${liveState.settings.almanacStandard.timeLabel}"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. Live CameraX Viewfinder (or celestial backdrop if permission not yet granted)
        if (hasCameraPermission) {
            CameraXPreviewLayer(
                onCameraBound = { boundCamera = it },
                modifier = Modifier.fillMaxSize()
            )
            // Subtle readability gradient top & bottom
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                                0.22f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1.0f to MaterialTheme.colorScheme.background.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_celestial_horizon_1797280806619),
                contentDescription = "Optical horizon background",
                contentScale = ContentScale.Crop,
                alpha = 0.45f,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Live Optical Horizon Reticle HUD (driven by damped accel+gyro sensor fusion)
        SextantReticleCanvas(
            dampenedAltDeg = liveState.altitudeCorrection.sextantAltDeg,
            rollDeg = liveState.sensor.rollDeg,
            isStable = liveState.sensor.isStable,
            burstProgress = liveState.burstCapture.progress,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 175.dp)
        )

        // 3. Top Bridge Telemetry Bar (respects status bar / camera cutout)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Chronometer + Almanac pill
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                        RoundedCornerShape(12.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = utcClock,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable {
                                    val next = if (liveState.settings.almanacStandard == AlmanacStandard.USNO) {
                                        AlmanacStandard.IMCCE
                                    } else {
                                        AlmanacStandard.USNO
                                    }
                                    onSelectAlmanac(next)
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("hud_almanac_toggle")
                        ) {
                            Text(
                                text = liveState.settings.almanacStandard.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // GPS status + Night Vision Red toggle
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                permissionsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.CAMERA,
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                            .testTag("hud_gps_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (liveState.phoneLocation.available) {
                                    Icons.Outlined.GpsFixed
                                } else {
                                    Icons.Outlined.GpsOff
                                },
                                contentDescription = "Phone GPS status",
                                tint = if (liveState.phoneLocation.available) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (liveState.phoneLocation.available) "GPS" else "NO GPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        color = if (liveState.settings.nightVisionRed) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        },
                        shape = CircleShape,
                        modifier = Modifier.size(40.dp)
                    ) {
                        IconButton(
                            onClick = onToggleNightVision,
                            modifier = Modifier.testTag("night_vision_toggle")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NightsStay,
                                contentDescription = stringResource(R.string.night_vision_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Live Altitude / Azimuth / Stability HUD Strip
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(14.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        HudMetric(
                            label = "Hs DAMPED",
                            value = AlmanacEngine.formatDegMin(liveState.altitudeCorrection.sextantAltDeg),
                            highlight = MaterialTheme.colorScheme.onSurface
                        )
                        HudMetric(
                            label = "Ho CORR",
                            value = AlmanacEngine.formatDegMin(liveState.altitudeCorrection.observedAltDeg),
                            highlight = MaterialTheme.colorScheme.primary
                        )
                        HudMetric(
                            label = "AZIMUTH",
                            value = String.format(Locale.US, "%05.1f°", liveState.sensor.azimuthDeg),
                            highlight = MaterialTheme.colorScheme.secondary
                        )
                        HudMetric(
                            label = "JITTER σ",
                            value = String.format(Locale.US, "%.1f'", liveState.sensor.jitterArcMin),
                            highlight = if (liveState.sensor.isStable) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    // Raw vs Damped live waveform visualization
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.width(68.dp)) {
                            Text(
                                text = "RAW vs DAMP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = String.format(Locale.US, "τ=%.2fs", liveState.sensor.dampingTauSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        DampingWaveformCanvas(
                            rawHistory = liveState.sensor.rawHistory,
                            dampedHistory = liveState.sensor.dampedHistory,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Camera + Location Permission Prompt if camera not enabled yet
            if (!hasCameraPermission) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.camera_permission_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Enable Camera & GPS to align celestial targets and record phone Lat/Lon.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = {
                                permissionsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.CAMERA,
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("grant_camera_location_button")
                        ) {
                            Text("Enable", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // 4. Bottom Instrument Control Deck
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Body selector strip + predicted target guide
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val quickBodies = remember { AlmanacEngine.catalog.take(10) }
                    quickBodies.forEach { body ->
                        val selected = body.id == liveState.selectedBody.id
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectBody(body) },
                            label = {
                                Text(
                                    text = body.displayName(liveState.settings.almanacStandard),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("body_chip_${body.id.lowercase()}")
                        )
                    }
                }

                // Target Almanac Preview + Limb + Damping Presets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val std = liveState.settings.almanacStandard
                        Text(
                            text = "${std.ghaLabel} ${AlmanacEngine.formatDegMin(liveState.ephemeris.ghaDeg)} • ${std.decLabel} ${AlmanacEngine.formatDec(liveState.ephemeris.decDeg)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Aim Hc ${AlmanacEngine.formatDegMin(liveState.predictedHcDeg)} • Zn ${String.format(Locale.US, "%05.1f°", liveState.predictedZnDeg)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    // Limb pills (only for Sun/Moon)
                    if (liveState.selectedBody.hasDiskLimb) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(ObservedLimb.LOWER, ObservedLimb.UPPER).forEach { limb ->
                                val isSel = liveState.selectedLimb == limb
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSel) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable { onSelectLimb(limb) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                        .testTag("limb_${limb.code.lowercase()}")
                                ) {
                                    Text(
                                        text = limb.label(liveState.settings.almanacStandard),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSel) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Damping Presets + Micrometer Fine Trim + Camera Zoom
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        DampingPresetChip("Light", 0.35, liveState.sensor.dampingTauSec, onUpdateDampingTau)
                        DampingPresetChip("Swell", 1.20, liveState.sensor.dampingTauSec, onUpdateDampingTau)
                        DampingPresetChip("Heavy", 2.60, liveState.sensor.dampingTauSec, onUpdateDampingTau)
                    }

                    // Micrometer drum trim control
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { onAdjustMicrometer(liveState.micrometerTrimDeg - 0.5) },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("micrometer_minus")
                        ) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Decrease micrometer trim", modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = String.format(Locale.US, "%+.1f°", liveState.micrometerTrimDeg),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(
                            onClick = { onAdjustMicrometer(liveState.micrometerTrimDeg + 0.5) },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("micrometer_plus")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Increase micrometer trim", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (hasCameraPermission) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "OPTICAL %.1fx", zoomRatio),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = zoomRatio,
                            onValueChange = { zoomRatio = it },
                            valueRange = 1f..4f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                                .testTag("camera_zoom_slider")
                        )
                    }
                }

                // Primary Shoot Sight CTA + Sight Logbook Count Badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "$sightCount LOGGED",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = if (liveState.sensor.isStable) "STABLE" else "HOLD STEADY",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (liveState.sensor.isStable) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }

                    Button(
                        onClick = onShootSight,
                        enabled = !liveState.burstCapture.capturing,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("shoot_sight_button")
                    ) {
                        if (liveState.burstCapture.capturing) {
                            CircularProgressIndicator(
                                progress = { liveState.burstCapture.progress },
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Averaging (${liveState.burstCapture.sampleCount}/20)…",
                                style = MaterialTheme.typography.labelLarge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (liveState.settings.almanacStandard == AlmanacStandard.IMCCE) {
                                    "Viser & Log Sight"
                                } else {
                                    "Shoot & Log Sight"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudMetric(label: String, value: String, highlight: Color) {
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

@Composable
private fun DampingPresetChip(
    label: String,
    tauSec: Double,
    currentTau: Double,
    onSelect: (Double) -> Unit
) {
    val active = kotlin.math.abs(currentTau - tauSec) < 0.25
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

@Composable
private fun CameraXPreviewLayer(
    onCameraBound: (Camera?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var providerRef: ProcessCameraProvider? = null
        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()
                providerRef = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview
                )
                onCameraBound(camera)
            } catch (_: Exception) {
                onCameraBound(null)
            }
        }
        cameraProviderFuture.addListener(listener, executor)
        onDispose {
            providerRef?.unbindAll()
            onCameraBound(null)
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
