package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.Executors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.OpticalFrameExtractor
import com.example.sensors.OpticalLockState
import com.example.sensors.OpticalOffsetMath
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.DampingWaveformCanvas
import com.example.ui.components.SextantReticleCanvas
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The main live camera screen! Works like a digital sextant:
// shows the sky through your back camera, overlays aiming crosshairs & star labels,
// locks onto bright stars to cancel hand wobble, and lets you shoot sights.
@Composable
fun SextantCameraScreen(
    liveState: LiveSextantUiState,
    sightCount: Int,
    onSelectAlmanac: (AlmanacStandard) -> Unit,
    onSelectBody: (CelestialBody) -> Unit,
    onSelectLimb: (ObservedLimb) -> Unit,
    onUpdateDampingTau: (Double) -> Unit,
    onAdjustMicrometer: (Double) -> Unit,
    onToggleNightVision: () -> Unit,
    onShootSight: () -> Unit,
    onShootClosestInHud: (Float, String?) -> Unit,
    onCalibrateOnTarget: (CelestialBody, ObservedLimb) -> Unit,
    onResetOpticalCalibration: () -> Unit,
    onCameraVerticalFovChanged: (Double) -> Unit,
    onToggleOpticalLock: () -> Unit,
    onOpticalLockFrame: (OpticalLockState) -> Unit,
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
    var maxZoomRatio by remember { mutableFloatStateOf(8f) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var showSkyOverlay by remember { mutableStateOf(true) }
    var showAlignDialog by remember { mutableStateOf(false) }
    var showCompassTipDialog by remember { mutableStateOf(false) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var normalDeckHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    BackHandler(enabled = showAlignDialog) {
        showAlignDialog = false
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        onPermissionsUpdated()
    }

    LaunchedEffect(boundCamera) {
        val hwMax = boundCamera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 8f
        maxZoomRatio = hwMax.coerceIn(2f, 12f)
        if (zoomRatio > maxZoomRatio) {
            zoomRatio = maxZoomRatio
        }
    }

    LaunchedEffect(zoomRatio, boundCamera, maxZoomRatio) {
        val cam = boundCamera ?: return@LaunchedEffect
        val zState = cam.cameraInfo.zoomState.value
        val hwMin = zState?.minZoomRatio ?: 1f
        val hwMax = zState?.maxZoomRatio ?: maxZoomRatio
        val clamped = zoomRatio.coerceIn(hwMin.coerceAtLeast(1f), hwMax.coerceAtLeast(1f))
        cam.cameraControl.setZoomRatio(clamped)
    }

    // Ask the camera hardware how tall its view is in degrees so star labels line up with reality.
    LaunchedEffect(viewportWidthPx, viewportHeightPx, hasCameraPermission) {
        if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            val fovDeg = withContext(Dispatchers.IO) {
                readBackCameraVerticalFovDeg(
                    context = context,
                    viewWidthPx = viewportWidthPx.toFloat(),
                    viewHeightPx = viewportHeightPx.toFloat()
                )
            }
            onCameraVerticalFovChanged(fovDeg)
        }
    }

    val utcFormatter = remember {
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }
    val utcClock = remember(liveState.utcEpochMs) {
        "${utcFormatter.format(Date(liveState.utcEpochMs))} ${liveState.settings.almanacStandard.timeLabel}"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. Live camera picture and aiming crosshairs share the exact same box
        // so the center crosshair always matches the true middle of the lens.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    viewportWidthPx = size.width
                    viewportHeightPx = size.height
                }
                .pointerInput(hasCameraPermission, maxZoomRatio) {
                    if (hasCameraPermission) {
                        detectTransformGestures { _, _, gestureZoom, _ ->
                            if (gestureZoom != 1f) {
                                zoomRatio = (zoomRatio * gestureZoom).coerceIn(1f, maxZoomRatio)
                            }
                        }
                    }
                }
        ) {
            if (hasCameraPermission) {
                CameraXPreviewLayer(
                    opticalLockEnabled = liveState.opticalLock.enabled,
                    latestLiveState = liveState,
                    zoomRatio = zoomRatio,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    onOpticalLockFrame = onOpticalLockFrame,
                    onCameraBound = { boundCamera = it },
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                                    0.28f to Color.Transparent,
                                    0.85f to Color.Transparent,
                                    1.0f to MaterialTheme.colorScheme.background.copy(alpha = 0.55f)
                                )
                            )
                        )
                )
            } else {
                AsyncDrawableImage(
                    resId = R.drawable.img_celestial_horizon_1797280806619,
                    contentDescription = "Optical horizon background",
                    contentScale = ContentScale.Crop,
                    alpha = 0.45f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Draw the horizon bar, degree ladder, floating star labels, and lock-on box.
            // Once you calibrate on a known star, we hide the drawn rings so only clean labels stay.
            val isOpticallyCalibrated = liveState.settings.isOpticallyCalibrated ||
                abs(liveState.settings.indexErrorArcMin) > 0.05 ||
                abs(liveState.settings.azimuthBiasDeg) > 0.05
            SextantReticleCanvas(
                dampenedAltDeg = liveState.calibratedTrackingAltDeg,
                azimuthDeg = liveState.calibratedTrackingAzimuthDeg,
                rollDeg = liveState.sensor.rollDeg,
                isStable = liveState.sensor.isStable,
                burstProgress = liveState.burstCapture.progress,
                skyBodies = liveState.skyOverlayBodies,
                showSkyOverlay = showSkyOverlay,
                hideDrawnBodies = isOpticallyCalibrated,
                zoomRatio = zoomRatio,
                cameraVerticalFovDeg = liveState.cameraVerticalFovDeg,
                opticalLock = liveState.opticalLock,
                modifier = Modifier.fillMaxSize()
            )

            // Top Bridge Telemetry Bar (respects status bar / camera cutout)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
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

                    // Compass accuracy + AR Sky toggle + GPS status + Night Vision toggle
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val magAcc = liveState.sensor.compassAccuracy
                        Surface(
                            color = if (magAcc.needsFigureEight) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showCompassTipDialog = true }
                                .testTag("hud_compass_accuracy_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Explore,
                                    contentDescription = "Compass calibration status",
                                    tint = if (magAcc.needsFigureEight) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = magAcc.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (magAcc.needsFigureEight) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }

                        Surface(
                            color = if (showSkyOverlay) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showSkyOverlay = !showSkyOverlay }
                                .testTag("hud_ar_sky_toggle")
                        ) {
                            Text(
                                text = if (showSkyOverlay) "AR" else "AR OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (showSkyOverlay) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }

                        if (hasCameraPermission) {
                            val lockOn = liveState.opticalLock.enabled
                            val lockedNow = lockOn && liveState.opticalLock.isLocked
                            Surface(
                                color = when {
                                    lockedNow -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
                                    lockOn -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
                                    else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onToggleOpticalLock() }
                                    .testTag("hud_optical_lock_toggle")
                            ) {
                                Text(
                                    text = if (lockedNow) "LOCKED" else if (lockOn) "LOCK…" else "LOCK",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (lockOn) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        lockedNow -> MaterialTheme.colorScheme.secondary
                                        lockOn -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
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
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                                    modifier = Modifier.size(15.dp)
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
                            modifier = Modifier.size(36.dp)
                        ) {
                            IconButton(
                                onClick = onToggleNightVision,
                                modifier = Modifier.testTag("night_vision_toggle")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NightsStay,
                                    contentDescription = stringResource(R.string.night_vision_cd),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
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
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val opticalActive = liveState.opticalLock.enabled && liveState.opticalLock.isLocked
                            val haDisplayDeg = if (opticalActive) {
                                liveState.opticalLock.compensatedAltDeg
                            } else {
                                liveState.altitudeCorrection.apparentAltDeg
                            }
                            HudMetric(
                                label = if (opticalActive) "Ha LOCKED" else "Ha DAMPED",
                                value = AlmanacEngine.formatDegMin(haDisplayDeg),
                                highlight = if (opticalActive) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            HudMetric(
                                label = "Ho CORR",
                                value = AlmanacEngine.formatDegMin(liveState.altitudeCorrection.observedAltDeg),
                                highlight = MaterialTheme.colorScheme.primary
                            )
                            HudMetric(
                                label = "AZIMUTH",
                                value = String.format(Locale.US, "%05.1f°", liveState.calibratedDampedAzimuthDeg),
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
                        Spacer(modifier = Modifier.height(5.dp))
                        // Raw vs Adaptive-Damped live waveform visualization
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.width(82.dp)) {
                                Text(
                                    text = if (liveState.sensor.isSlewing) "SLEW FAST" else "DAMP LOCK",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (liveState.sensor.isSlewing) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                                Text(
                                    text = String.format(Locale.US, "τ=%.2fs", liveState.sensor.effectiveTauSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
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

            // Subtle Optical Offset Badge at bottom-left of viewfinder when calibrated
            if (isOpticallyCalibrated) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showAlignDialog = true }
                        .testTag("hud_calibration_offset_pill")
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "CAL IE %+.1f' • AZ %+.1f° • LABELS",
                            liveState.settings.indexErrorArcMin,
                            liveState.settings.azimuthBiasDeg
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Floating Quick-Zoom Presets at bottom-right of viewfinder (pinch anywhere or tap preset)
            if (hasCameraPermission) {
                val zoomPresets = remember(maxZoomRatio) {
                    buildList {
                        add(1f)
                        if (maxZoomRatio >= 2f) add(2f)
                        if (maxZoomRatio >= 4f) add(4f)
                        val topPreset = if (maxZoomRatio >= 8f) 8f else maxZoomRatio
                        if (topPreset > 4.5f || (maxZoomRatio > 2.2f && maxZoomRatio < 4f)) {
                            add(topPreset)
                        }
                    }.distinct()
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            RoundedCornerShape(14.dp)
                        )
                        .testTag("hud_zoom_preset_bar")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        zoomPresets.forEach { preset ->
                            val isSelected = abs(zoomRatio - preset) < 0.25f
                            val presetLabel = if (preset == preset.toInt().toFloat()) {
                                "${preset.toInt()}×"
                            } else {
                                String.format(Locale.US, "%.1f×", preset)
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                                    .clickable { zoomRatio = preset.coerceIn(1f, maxZoomRatio) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("hud_zoom_${preset.toInt()}x")
                            ) {
                                Text(
                                    text = presetLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Bottom control bar tucked cleanly below the camera window.
        // Keeps the same height in Align mode so the crosshair never jumps up or down.
        val lockedAlignHeightModifier = if (showAlignDialog && normalDeckHeightPx > 0) {
            Modifier.height(with(density) { normalDeckHeightPx.toDp() })
        } else {
            Modifier
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .then(lockedAlignHeightModifier)
                .onSizeChanged { size ->
                    if (!showAlignDialog && size.height > 0) {
                        normalDeckHeightPx = size.height
                    }
                }
                .border(
                    width = 1.dp,
                    color = if (showAlignDialog) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    },
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                )
        ) {
            if (showAlignDialog) {
                AlignOnTargetBottomDeck(
                    liveState = liveState,
                    hasCameraPermission = hasCameraPermission,
                    zoomRatio = zoomRatio,
                    maxZoomRatio = maxZoomRatio,
                    onZoomChange = { zoomRatio = it.coerceIn(1f, maxZoomRatio) },
                    onDismiss = { showAlignDialog = false },
                    onConfirmAlign = { body, limb ->
                        showAlignDialog = false
                        onCalibrateOnTarget(body, limb)
                    },
                    onResetCalibration = {
                        showAlignDialog = false
                        onResetOpticalCalibration()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                // Body selector strip + Closest HUD-circle auto-lock button
                // Uses damped angular distance + 0.35° hysteresis + touch-down body snapshot
                // so a thumb-tap jolt can never shoot a neighboring star instead of the displayed Closest body.
                val hudRadiusDeg = (liveState.cameraVerticalFovDeg * 0.14) / zoomRatio.coerceIn(1f, 12f)
                var stickyClosestId by remember { mutableStateOf<String?>(null) }
                val rawClosestInCircle = remember(liveState.skyOverlayBodies, zoomRatio, liveState.cameraVerticalFovDeg) {
                    liveState.skyOverlayBodies
                        .filter { it.angularDistanceDeg <= hudRadiusDeg }
                        .minByOrNull { it.angularDistanceDeg }
                }
                val closestInCircle = remember(rawClosestInCircle, stickyClosestId, liveState.skyOverlayBodies, hudRadiusDeg) {
                    val currentSticky = stickyClosestId?.let { id ->
                        liveState.skyOverlayBodies.firstOrNull { it.id == id && it.angularDistanceDeg <= hudRadiusDeg + 0.35 }
                    }
                    when {
                        currentSticky != null && rawClosestInCircle != null &&
                            rawClosestInCircle.id != currentSticky.id &&
                            currentSticky.angularDistanceDeg - rawClosestInCircle.angularDistanceDeg < 0.35 -> currentSticky
                        else -> rawClosestInCircle
                    }
                }
                LaunchedEffect(closestInCircle?.id) {
                    stickyClosestId = closestInCircle?.id
                }

                val latestClosestInCircle by rememberUpdatedState(closestInCircle)
                val closestInteractionSource = remember { MutableInteractionSource() }
                var pressedClosestBodyId by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(closestInteractionSource) {
                    closestInteractionSource.interactions.collect { interaction ->
                        if (interaction is PressInteraction.Press) {
                            pressedClosestBodyId = latestClosestInCircle?.id
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = closestInCircle != null,
                        enabled = !liveState.burstCapture.capturing,
                        interactionSource = closestInteractionSource,
                        onClick = {
                            val lockedId = pressedClosestBodyId ?: latestClosestInCircle?.id
                            pressedClosestBodyId = null
                            onShootClosestInHud(zoomRatio, lockedId)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.GpsFixed,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (closestInCircle != null) {
                                    "Closest • ${closestInCircle.displayName}"
                                } else {
                                    "Closest"
                                },
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("body_chip_closest")
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    val quickBodies = remember(liveState.selectedBody.id, liveState.skyOverlayBodies) {
                        val visibleIds = liveState.skyOverlayBodies.filter { it.hcDeg > 0.0 }.map { it.id }.toSet()
                        val solarAndPolaris = AlmanacEngine.catalog.take(7) // Sun, Moon, 4 planets, Polaris
                        val brightestVisibleStars = AlmanacEngine.catalog
                            .drop(7)
                            .filter { it.id in visibleIds }
                            .sortedBy { it.magnitude }
                            .take(10)
                        buildList {
                            if (solarAndPolaris.none { it.id == liveState.selectedBody.id } &&
                                brightestVisibleStars.none { it.id == liveState.selectedBody.id }
                            ) {
                                add(liveState.selectedBody)
                            }
                            addAll(solarAndPolaris)
                            addAll(brightestVisibleStars)
                        }
                    }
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
                }

                // Target Almanac Preview + Limb (LL / UL / CTR for Sun & Moon)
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

                    // Limb pills (LL / UL / CTR for Sun & Moon)
                    if (liveState.selectedBody.hasDiskLimb) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(ObservedLimb.LOWER, ObservedLimb.UPPER, ObservedLimb.CENTER).forEach { limb ->
                                val isSel = liveState.selectedLimb == limb
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSel) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable { onSelectLimb(limb) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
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

                // Damping Presets + Micrometer Fine Trim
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "ZOOM %.1f× (%.1f°)", zoomRatio, liveState.cameraVerticalFovDeg / zoomRatio),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Slider(
                            value = zoomRatio.coerceIn(1f, maxZoomRatio),
                            onValueChange = { zoomRatio = it.coerceIn(1f, maxZoomRatio) },
                            valueRange = 1f..maxZoomRatio,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("camera_zoom_slider")
                        )
                    }
                }

                // Primary Action Row: Log Count + Align Target Button + Shoot & Log CTA
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { showAlignDialog = true },
                        enabled = !liveState.burstCapture.capturing,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("align_target_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = "Align display on celestial target",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Align",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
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
                            .height(48.dp)
                            .testTag("shoot_sight_button")
                    ) {
                        if (liveState.burstCapture.capturing) {
                            CircularProgressIndicator(
                                progress = { liveState.burstCapture.progress },
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = liveState.burstCapture.label.ifBlank {
                                    "Averaging (${liveState.burstCapture.sampleCount}/20)…"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val targetName = liveState.selectedBody.displayName(liveState.settings.almanacStandard)
                            val shootPrefix = when {
                                liveState.opticalLock.enabled -> "Lock"
                                liveState.settings.almanacStandard == AlmanacStandard.IMCCE -> "Viser"
                                else -> "Shoot"
                            }
                            Text(
                                text = "$shootPrefix $targetName ($sightCount)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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

    if (showCompassTipDialog) {
        CompassCalibrationDialog(
            liveState = liveState,
            onDismiss = { showCompassTipDialog = false },
            onOpenTargetAlign = {
                showCompassTipDialog = false
                showAlignDialog = true
            }
        )
    }
}

@Composable
private fun AlignOnTargetBottomDeck(
    liveState: LiveSextantUiState,
    hasCameraPermission: Boolean,
    zoomRatio: Float,
    maxZoomRatio: Float,
    onZoomChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    onConfirmAlign: (CelestialBody, ObservedLimb) -> Unit,
    onResetCalibration: () -> Unit,
    modifier: Modifier = Modifier
) {
    val std = liveState.settings.almanacStandard
    val nearestOverlay = remember(liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.minByOrNull { it.angularDistanceDeg }
    }
    val nearestBody = remember(nearestOverlay?.id) {
        nearestOverlay?.let { AlmanacEngine.bodyById(it.id) }
    }

    var useNearest by remember { mutableStateOf(false) }
    var manualBody by remember { mutableStateOf(liveState.selectedBody) }
    val effectiveBody = if (useNearest && nearestBody != null) nearestBody else manualBody

    var diskLimb by remember {
        mutableStateOf(
            if (liveState.selectedBody.hasDiskLimb) {
                liveState.selectedLimb
            } else {
                ObservedLimb.LOWER
            }
        )
    }
    val effectiveLimb = if (effectiveBody.hasDiskLimb) diskLimb else ObservedLimb.CENTER

    val alignBodies = remember {
        val priorityIds = listOf("MOON", "SUN", "POLARIS", "VENUS", "JUPITER", "MARS", "SATURN")
        val priority = priorityIds.map { AlmanacEngine.bodyById(it) }
        val remaining = AlmanacEngine.catalog.filter { c -> priorityIds.none { it == c.id } }
        priority + remaining
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("align_bottom_deck"),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header row: Title + live current offsets + Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Align Display to Target",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "IE %+.1f' • Az %+.1f°",
                            liveState.settings.indexErrorArcMin,
                            liveState.settings.azimuthBiasDeg
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onResetCalibration,
                    modifier = Modifier.testTag("align_reset_button")
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Reference body row: Nearest + full almanac catalog
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val latestNearestBody by rememberUpdatedState(nearestBody)
                val nearestInteractionSource = remember { MutableInteractionSource() }
                var pressedNearestBody by remember { mutableStateOf<CelestialBody?>(null) }
                LaunchedEffect(nearestInteractionSource) {
                    nearestInteractionSource.interactions.collect { interaction ->
                        if (interaction is PressInteraction.Press) {
                            pressedNearestBody = latestNearestBody
                        }
                    }
                }
                FilterChip(
                    selected = nearestBody != null && !useNearest && manualBody.id == nearestBody.id,
                    enabled = nearestBody != null,
                    interactionSource = nearestInteractionSource,
                    onClick = {
                        val locked = pressedNearestBody ?: latestNearestBody
                        pressedNearestBody = null
                        if (locked != null) {
                            manualBody = locked
                            useNearest = false
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.GpsFixed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (nearestOverlay != null) {
                                "Nearest • ${nearestOverlay.displayName} (${String.format(Locale.US, "%.1f°", nearestOverlay.angularDistanceDeg)})"
                            } else {
                                "Nearest"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.secondary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.testTag("align_body_nearest")
                )

                alignBodies.forEach { body ->
                    FilterChip(
                        selected = !useNearest && manualBody.id == body.id,
                        onClick = {
                            useNearest = false
                            manualBody = body
                        },
                        label = { Text(body.displayName(std), style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("align_body_${body.id.lowercase()}")
                    )
                }
            }

            // Limb selection (LL / UL / Center) whenever Sun or Moon is the active target
            if (effectiveBody.hasDiskLimb) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val limbOptions = listOf(
                        ObservedLimb.LOWER to "LL (Bottom)",
                        ObservedLimb.UPPER to "UL (Top)",
                        ObservedLimb.CENTER to "Center"
                    )
                    limbOptions.forEach { (limb, caption) ->
                        val isSel = effectiveLimb == limb
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSel) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { diskLimb = limb }
                                .padding(horizontal = 6.dp, vertical = 7.dp)
                                .testTag("align_limb_${limb.code.lowercase()}")
                        ) {
                            Text(
                                text = caption,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (effectiveBody.id == "SUN") {
                    Text(
                        text = "Solar safety: use an ISO 12312-2 solar filter or Shade 14 welding glass on eyes & lens (see Help).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            // Keep full-range optical zoom handy during alignment so user can zoom in on Moon/Sun edge or stars
            if (hasCameraPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "ZOOM %.1f×", zoomRatio),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Slider(
                        value = zoomRatio.coerceIn(1f, maxZoomRatio),
                        onValueChange = { onZoomChange(it.coerceIn(1f, maxZoomRatio)) },
                        valueRange = 1f..maxZoomRatio,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.secondary,
                            activeTrackColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("align_zoom_slider")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Bottom CTA row: Cancel + Lock Alignment (pinned right where Shoot & Log sits)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("align_cancel_button")
            ) {
                Text("Cancel", style = MaterialTheme.typography.labelLarge)
            }

            Button(
                onClick = { onConfirmAlign(effectiveBody, effectiveLimb) },
                enabled = !liveState.burstCapture.capturing,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("align_confirm_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.CenterFocusStrong,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                val limbSuffix = if (effectiveBody.hasDiskLimb) " (${effectiveLimb.label(std)})" else ""
                Text(
                    text = "Lock to ${effectiveBody.displayName(std)}$limbSuffix",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// Friendly popup explaining how to wake up the phone compass with a figure-8 wave.
@Composable
private fun CompassCalibrationDialog(
    liveState: LiveSextantUiState,
    onDismiss: () -> Unit,
    onOpenTargetAlign: () -> Unit
) {
    val acc = liveState.sensor.compassAccuracy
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

// Reads the back camera's lens specs from Android to calculate its real vertical field of view.
private fun readBackCameraVerticalFovDeg(
    context: Context,
    viewWidthPx: Float,
    viewHeightPx: Float
): Double {
    return try {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return 54.0
        for (cameraId in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(cameraId)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                if (sensorSize != null && focalLengths != null && focalLengths.isNotEmpty()) {
                    return BackCameraOrientationMath.computeVerticalFovDeg(
                        sensorWidthMm = sensorSize.width,
                        sensorHeightMm = sensorSize.height,
                        focalLengthMm = focalLengths[0],
                        sensorOrientationDeg = orientation,
                        viewWidthPx = viewWidthPx,
                        viewHeightPx = viewHeightPx
                    )
                }
            }
        }
        54.0
    } catch (_: Exception) {
        54.0
    }
}

// Small label + number readout inside the top camera telemetry bar.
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

// Quick tap button for choosing a shake-smoothing strength (Calm / Deck / Swell).
@Composable
private fun DampingPresetChip(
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

// Connects Android's CameraX live video stream to the screen.
// When Optical Lock is turned on, it also scans each frame for the brightest star dot!
@Composable
private fun CameraXPreviewLayer(
    opticalLockEnabled: Boolean,
    latestLiveState: LiveSextantUiState,
    zoomRatio: Float,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    onOpticalLockFrame: (OpticalLockState) -> Unit,
    onCameraBound: (Camera?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentLiveState by rememberUpdatedState(latestLiveState)
    val currentZoom by rememberUpdatedState(zoomRatio)
    val currentViewW by rememberUpdatedState(viewportWidthPx)
    val currentViewH by rememberUpdatedState(viewportHeightPx)
    val currentCallback by rememberUpdatedState(onOpticalLockFrame)

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var providerRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            analyzerExecutor.shutdown()
        }
    }

    // Wait one tiny frame before starting the camera so the screen never stalls on launch.
    LaunchedEffect(lifecycleOwner, opticalLockEnabled) {
        withFrameNanos { }
        try {
            val cameraProvider = withContext(Dispatchers.IO) {
                ProcessCameraProvider.getInstance(context).get()
            }
            providerRef = cameraProvider
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            cameraProvider.unbindAll()

            val camera = if (opticalLockEnabled) {
                var reusableLuma: ByteArray? = null
                var hadLock = false
                var lastNormX = 0.5f
                var lastNormY = 0.5f
                var lastEmitMs = 0L

                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                    try {
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastEmitMs < 55L) return@setAnalyzer
                        val viewW = currentViewW.toFloat()
                        val viewH = currentViewH.toFloat()
                        if (viewW < 32f || viewH < 32f) return@setAnalyzer

                        val live = currentLiveState
                        val imgW = imageProxy.width
                        val imgH = imageProxy.height
                        val rotDeg = imageProxy.imageInfo.rotationDegrees

                        val luma = OpticalFrameExtractor.copyLumaPlane(imageProxy, reusableLuma)
                        reusableLuma = luma

                        // Look in a small tight circle if we already locked onto the star,
                        // or a wider circle around the crosshair while still hunting for it.
                        val searchCenterViewX = if (hadLock) lastNormX * viewW else viewW / 2f
                        val searchCenterViewY = if (hadLock) lastNormY * viewH else viewH / 2f
                        val (imgSearchX, imgSearchY) = OpticalOffsetMath.mapViewportToImage(
                            vx = searchCenterViewX,
                            vy = searchCenterViewY,
                            imgWidth = imgW,
                            imgHeight = imgH,
                            rotationDeg = rotDeg,
                            viewWidth = viewW,
                            viewHeight = viewH
                        )
                        val minImgDim = minOf(imgW, imgH).toFloat()
                        val gateRadiusPx = if (hadLock) minImgDim * 0.16f else minImgDim * 0.24f
                        val aperturePx = if (live.selectedBody.hasDiskLimb) 20 else 10

                        val det = OpticalOffsetMath.detectBrightCentroid(
                            luma = luma,
                            width = imgW,
                            height = imgH,
                            searchCenterX = imgSearchX,
                            searchCenterY = imgSearchY,
                            searchRadiusPx = gateRadiusPx,
                            apertureRadiusPx = aperturePx
                        )

                        lastEmitMs = nowMs
                        if (det == null) {
                            hadLock = false
                            currentCallback(
                                OpticalLockState(
                                    enabled = true,
                                    isLocked = false,
                                    timestampMs = nowMs
                                )
                            )
                            return@setAnalyzer
                        }

                        val (vx, vy) = OpticalOffsetMath.mapImageToViewport(
                            imgX = det.imgX,
                            imgY = det.imgY,
                            imgWidth = imgW,
                            imgHeight = imgH,
                            rotationDeg = rotDeg,
                            viewWidth = viewW,
                            viewHeight = viewH
                        )
                        val normX = (vx / viewW).coerceIn(0f, 1f)
                        val normY = (vy / viewH).coerceIn(0f, 1f)

                        val effZoom = currentZoom.coerceIn(1f, 12f)
                        val zoomedVFov = live.cameraVerticalFovDeg.coerceIn(20.0, 110.0) / effZoom
                        val pxPerDeg = viewH / zoomedVFov
                        val offset = OpticalOffsetMath.computeAngularOffset(
                            dxPx = vx - viewW / 2f,
                            dyPx = vy - viewH / 2f,
                            pxPerDeg = pxPerDeg,
                            rollDeg = live.sensor.rollDeg,
                            sensorAltDeg = live.sensor.fusedAltitudeDeg
                        )

                        val fastMotion = live.sensor.angularSpeedDegPerSec > 8.0 ||
                            offset.totalOffsetDeg > zoomedVFov * 0.35

                        val compAlt = (live.sensor.fusedAltitudeDeg + live.micrometerTrimDeg + offset.deltaAltDeg)
                            .coerceIn(-89.5, 89.5)
                        val compAz = BackCameraOrientationMath.normalizeAzimuth(
                            live.sensor.trackingAzimuthDeg + offset.deltaAzDeg
                        )

                        hadLock = true
                        lastNormX = normX
                        lastNormY = normY

                        currentCallback(
                            OpticalLockState(
                                enabled = true,
                                isLocked = true,
                                screenNormX = normX,
                                screenNormY = normY,
                                deltaAltDeg = offset.deltaAltDeg,
                                deltaAzDeg = offset.deltaAzDeg,
                                totalOffsetDeg = offset.totalOffsetDeg,
                                compensatedAltDeg = compAlt,
                                compensatedAzDeg = compAz,
                                confidence = det.confidence,
                                angularSpeedDegPerSec = live.sensor.angularSpeedDegPerSec,
                                frameRejectedFastMotion = fastMotion,
                                timestampMs = nowMs,
                                lockedBodyId = live.selectedBody.id
                            )
                        )
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } else {
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview
                )
            }
            onCameraBound(camera)
        } catch (_: Exception) {
            onCameraBound(null)
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            providerRef?.unbindAll()
            providerRef = null
            onCameraBound(null)
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
