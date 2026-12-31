package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.material.icons.outlined.ScreenRotation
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
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import com.example.sensors.AbaStep
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.BackCameraPose
import com.example.sensors.LifeboatAccuracyMath
import com.example.sensors.OpticalFrameExtractor
import com.example.sensors.OpticalLockState
import com.example.sensors.OpticalOffsetMath
import com.example.sensors.STANDARD_GRAVITY_MPS2
import com.example.sensors.SeaStateProfile
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.example.data.SightRecord
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.BodyQuickPicker
import com.example.ui.components.DampingWaveformCanvas
import com.example.ui.components.ManualSightEntry
import com.example.ui.components.ReassignBodyDialog
import com.example.ui.components.SextantReticleCanvas
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The main live camera screen! Works like a digital sextant:
// shows the sky through your back camera, overlays aiming crosshairs & star labels,
// locks onto bright stars to cancel hand wobble, and lets you shoot sights.
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun SextantCameraScreen(
    liveState: LiveSextantUiState,
    sightCount: Int,
    activeFixName: String = "Default Fix",
    onSelectAlmanac: (AlmanacStandard) -> Unit,
    onSelectBody: (CelestialBody) -> Unit,
    onSelectLimb: (ObservedLimb) -> Unit,
    onUpdateDampingTau: (Double) -> Unit,
    onAdjustMicrometer: (Double) -> Unit,
    onToggleNightVision: () -> Unit,
    onShootSight: (Float, String?, Double?) -> Unit,
    onToggleAutoClosest: () -> Unit,
    onResetAzimuthBias: () -> Unit = {},
    onSnapArToTarget: () -> Unit = {},
    onApplySeaStateProfile: (SeaStateProfile) -> Unit = {},
    onOpenAlignTab: () -> Unit = {},
    onCameraVerticalFovChanged: (Double) -> Unit,
    onOpticalLockFrame: (OpticalLockState) -> Unit,
    onToggleAbaMode: () -> Unit = {},
    onResetAbaSequence: () -> Unit = {},
    onDismissRollPrompt: (Boolean) -> Unit = {},
    onIdentifySightBody: (SightRecord, CelestialBody, ObservedLimb) -> Unit = { _, _, _ -> },
    onIdentifySightManual: (SightRecord, ManualSightEntry, ObservedLimb) -> Unit = { _, _, _ -> },
    onDismissIdentifySight: () -> Unit = {},
    onSamplePoseAtTimestampNs: (Long) -> BackCameraPose? = { null },
    onPermissionsUpdated: () -> Unit,
    isUiInverted: Boolean = false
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
    var aeLocked by remember { mutableStateOf(false) }
    var exposureCompIndex by remember { mutableIntStateOf(0) }
    var showSkyOverlay by remember { mutableStateOf(true) }
    var showCompassTipDialog by remember { mutableStateOf(false) }
    var showStarMap by remember { mutableStateOf(false) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var showUnidentifiedFlash by remember { mutableStateOf(false) }

    LaunchedEffect(liveState.unidentifiedFlashId) {
        if (liveState.unidentifiedFlashId > 0L) {
            showUnidentifiedFlash = true
            delay(4500L)
            showUnidentifiedFlash = false
        }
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

    // Apply AE lock for filtered Sun sights so brightness stays locked across A–B–A roll flips.
    LaunchedEffect(aeLocked, exposureCompIndex, boundCamera) {
        val cam = boundCamera ?: return@LaunchedEffect
        try {
            val expRange = cam.cameraInfo.exposureState.exposureCompensationRange
            if (expRange.upper > expRange.lower) {
                cam.cameraControl.setExposureCompensationIndex(
                    exposureCompIndex.coerceIn(expRange.lower, expRange.upper)
                )
            }
            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(
                CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, aeLocked)
                    .build()
            )
        } catch (_: Exception) {
            // Device may not support Camera2 AE lock; ignore gracefully.
        }
    }

    // Ask the camera hardware how tall its view is in degrees so star labels line up with reality.
    LaunchedEffect(viewportWidthPx, viewportHeightPx, hasCameraPermission, boundCamera) {
        if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            val fovDeg = withContext(Dispatchers.IO) {
                readBackCameraVerticalFovDeg(
                    context = context,
                    viewWidthPx = viewportWidthPx.toFloat(),
                    viewHeightPx = viewportHeightPx.toFloat(),
                    boundCamera = boundCamera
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

    Box(modifier = Modifier.fillMaxSize()) {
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
                    // Optical lock runs automatically whenever camera permission is granted.
                    opticalLockEnabled = true,
                    latestLiveState = liveState,
                    zoomRatio = zoomRatio,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    onOpticalLockFrame = onOpticalLockFrame,
                    onSamplePoseAtTimestampNs = onSamplePoseAtTimestampNs,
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
            val abaEnabled = liveState.settings.abaCaptureEnabled
            val abaStep = liveState.abaState.nextStep
            val abaRollAligned = LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = liveState.sensor.opticalRollDeg,
                step = abaStep,
                altitudeDeg = liveState.sensor.fusedAltitudeDeg
            )
            // Automatically dismiss the flip/right-phone banner briefly after target roll is reached.
            val pendingRollPrompt = liveState.abaState.pendingRollPrompt
            val promptRollAligned = pendingRollPrompt != null && LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = liveState.sensor.opticalRollDeg,
                step = pendingRollPrompt,
                altitudeDeg = liveState.sensor.fusedAltitudeDeg
            )
            LaunchedEffect(pendingRollPrompt, promptRollAligned) {
                if (pendingRollPrompt != null && promptRollAligned) {
                    delay(450L)
                    onDismissRollPrompt(true)
                }
            }
            SextantReticleCanvas(
                dampenedAltDeg = liveState.calibratedTrackingAltDeg,
                azimuthDeg = liveState.calibratedTrackingAzimuthDeg,
                rollDeg = liveState.sensor.trackingOpticalRollDeg,
                isStable = liveState.sensor.isStable,
                burstProgress = liveState.burstCapture.progress,
                skyBodies = liveState.skyOverlayBodies,
                showSkyOverlay = showSkyOverlay,
                hideDrawnBodies = isOpticallyCalibrated,
                zoomRatio = zoomRatio,
                cameraVerticalFovDeg = liveState.cameraVerticalFovDeg,
                opticalLock = liveState.opticalLock,
                opticalRollDeg = liveState.sensor.opticalRollDeg,
                abaTargetRollDeg = if (abaEnabled) abaStep.targetRollDeg else null,
                abaRollAligned = abaRollAligned,
                invertLabels = isUiInverted,
                modifier = Modifier.fillMaxSize()
            )

            // Top Bridge Telemetry Bar (respects status bar / camera cutout)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .graphicsLayer {
                        rotationZ = if (isUiInverted) 180f else 0f
                    },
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
                                .minimumInteractiveComponentSize()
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
                            // AE/ISO Exposure Lock button for filtered Sun sights (optical star lock is automatic).
                            Surface(
                                color = if (aeLocked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { aeLocked = !aeLocked }
                                    .testTag("hud_ae_lock_toggle")
                            ) {
                                Text(
                                    text = if (aeLocked) "AE LCK" else "AE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (aeLocked) FontWeight.Bold else FontWeight.Medium,
                                    color = if (aeLocked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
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
                        val opticalActive = liveState.opticalLock.enabled && liveState.opticalLock.isLocked
                        val liveEffIeArcMin = liveState.settings.effectiveIndexErrorForRollArcMin(
                            liveState.predictedZnDeg,
                            liveState.sensor.trackingOpticalRollDeg
                        )
                        val ieDeg = liveEffIeArcMin / 60.0
                        val haDisplayDeg = if (opticalActive) {
                            (liveState.opticalLock.compensatedAltDeg + ieDeg).coerceIn(-89.5, 90.0)
                        } else {
                            liveState.altitudeCorrection.apparentAltDeg
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val azDisplayDeg = if (opticalActive) {
                                BackCameraOrientationMath.normalizeAzimuth(
                                    liveState.opticalLock.compensatedAzDeg + liveState.settings.azimuthBiasDeg
                                )
                            } else {
                                liveState.calibratedDampedAzimuthDeg
                            }
                            val hoDisplayDeg = if (opticalActive) {
                                val refLat = if (liveState.phoneLocation.available) {
                                    liveState.phoneLocation.latitude
                                } else {
                                    liveState.settings.drLatDeg
                                }
                                AlmanacEngine.correctAltitude(
                                    sextantAltDeg = liveState.opticalLock.compensatedAltDeg,
                                    limb = liveState.selectedLimb,
                                    ephemeris = liveState.ephemeris,
                                    standard = liveState.settings.almanacStandard,
                                    indexErrorArcMin = liveEffIeArcMin,
                                    heightOfEyeMeters = 0.0,
                                    artificialHorizon = true,
                                    temperatureCelsius = liveState.settings.temperatureCelsius,
                                    pressureHpa = liveState.settings.pressureHpa,
                                    observerLatDeg = refLat,
                                    observerElevationMeters = liveState.settings.observerElevationMeters
                                ).observedAltDeg
                            } else {
                                liveState.altitudeCorrection.observedAltDeg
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
                                label = if (opticalActive) "Ho LOCKED" else "Ho DAMPED",
                                value = AlmanacEngine.formatDegMin(hoDisplayDeg),
                                highlight = MaterialTheme.colorScheme.primary
                            )
                            HudMetric(
                                label = if (opticalActive) "AZ LOCKED" else "AZIMUTH",
                                value = String.format(Locale.US, "%05.1f°", azDisplayDeg),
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
                        Spacer(modifier = Modifier.height(4.dp))
                        val fusedHaDeg = liveState.fusedAltitudeCorrection.apparentAltDeg
                        val fusedHoDeg = liveState.fusedAltitudeCorrection.observedAltDeg
                        val dampedToFusedDeltaArcMin = (fusedHaDeg - haDisplayDeg) * 60.0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("hud_fused_capture_readout"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (opticalActive) {
                                Text(
                                    text = "CAPTURE (LOCKED)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Fused Ha ${AlmanacEngine.formatDegMin(fusedHaDeg)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            } else {
                                Text(
                                    text = "FUSED CAP • Ha ${AlmanacEngine.formatDegMin(fusedHaDeg)}  Ho ${AlmanacEngine.formatDegMin(fusedHoDeg)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(Locale.US, "Δ %+.1f'", dampedToFusedDeltaArcMin),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (abs(dampedToFusedDeltaArcMin) >= 6.0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    maxLines = 1
                                )
                            }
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

            // Flashing red notice when a sight is taken on an object not found in the Closest list.
            if (showUnidentifiedFlash) {
                val pulseTransition = rememberInfiniteTransition(label = "unidentified_flash")
                val pulseAlpha by pulseTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = 0.45f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 420),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "unidentified_flash_alpha"
                )
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.94f * pulseAlpha),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 58.dp)
                        .graphicsLayer {
                            rotationZ = if (isUiInverted) 180f else 0f
                        }
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.onError,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .testTag("unidentified_flash_banner")
                ) {
                    Text(
                        text = "OBJECT NOT IN CLOSEST LIST — Must be manually identified!",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onError,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            // Subtle Optical Offset Badge at bottom-left of viewfinder when calibrated
            if (isOpticallyCalibrated) {
                // Warn right on the viewfinder if either pitch Index Error or horizontal AR shift looks unusually large.
                val largeIeAlert = abs(liveState.settings.indexErrorArcMin) > 120.0
                val largeArAlert = abs(liveState.settings.azimuthBiasDeg) > 10.0
                val calAlert = largeIeAlert || largeArAlert
                Surface(
                    color = if (calAlert) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.80f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .graphicsLayer {
                            rotationZ = if (isUiInverted) 180f else 0f
                        }
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenAlignTab() }
                        .testTag("hud_calibration_offset_pill")
                ) {
                    val hasTilt = abs(liveState.settings.tiltNorthArcMin) > 0.05 ||
                        abs(liveState.settings.tiltEastArcMin) > 0.05
                    val tiltPart = if (hasTilt) {
                        String.format(Locale.US, " • N%+.0f' E%+.0f'", liveState.settings.tiltNorthArcMin, liveState.settings.tiltEastArcMin)
                    } else ""
                    val alertSuffix = when {
                        largeIeAlert -> " • TAP TO FIX"
                        largeArAlert -> " • CHECK AR"
                        else -> ""
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "CAL IE %+.1f'%s • AR %+.1f°%s",
                            liveState.settings.indexErrorArcMin,
                            tiltPart,
                            liveState.settings.azimuthBiasDeg,
                            alertSuffix
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (calAlert) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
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
                        .graphicsLayer {
                            rotationZ = if (isUiInverted) 180f else 0f
                        }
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
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    rotationZ = if (isUiInverted) 180f else 0f
                }
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // Body selector strip + live Closest mode toggle
                // Uses fast tracking angular distance + 0.35° hysteresis so the displayed
                // Closest star matches the reticle ring and updates live until Shoot/Lock is pressed.
                // Shared fraction matches the drawn aiming circle so Closest stays accurate across zoom levels.
                val hudRadiusDeg = BackCameraOrientationMath.computeReticleAngularRadiusDeg(
                    viewWidthPx = viewportWidthPx.toFloat(),
                    viewHeightPx = viewportHeightPx.toFloat(),
                    verticalFovDeg = liveState.cameraVerticalFovDeg,
                    zoomRatio = zoomRatio.toDouble()
                )
                var stickyClosestId by remember { mutableStateOf<String?>(null) }
                // Track the nearest body anywhere on screen to explain why Closest is empty if AR drifted off.
                val nearestOverall = remember(liveState.skyOverlayBodies) {
                    liveState.skyOverlayBodies.minByOrNull { it.angularDistanceDeg }
                }
                val rawClosestInCircle = remember(liveState.skyOverlayBodies, hudRadiusDeg) {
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

                // Snapshot the displayed Closest star when your finger touches Shoot/Lock so a
                // thumb-tap jolt can never switch to a neighbor right at trigger time.
                val latestClosestInCircle by rememberUpdatedState(closestInCircle)
                val shootInteractionSource = remember { MutableInteractionSource() }
                var pressedShootClosestId by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(shootInteractionSource) {
                    shootInteractionSource.interactions.collect { interaction ->
                        when (interaction) {
                            is PressInteraction.Press -> pressedShootClosestId = latestClosestInCircle?.id
                            is PressInteraction.Cancel -> pressedShootClosestId = null
                            else -> Unit
                        }
                    }
                }

                // Show only the 15 brightest bodies currently above the horizon (Hc > 0°),
                // so set Sun / unrisen Moon / below-horizon stars never clutter the deck bar.
                val visibleHcById = remember(liveState.skyOverlayBodies) {
                    liveState.skyOverlayBodies.associate { it.id to it.hcDeg }
                }
                BodyQuickPicker(
                    standard = liveState.settings.almanacStandard,
                    selectedBodyId = liveState.selectedBody.id,
                    visibleHcById = visibleHcById,
                    autoChipLabel = if (liveState.autoSelectClosest && closestInCircle != null) {
                        "Closest • ${closestInCircle.displayName}"
                    } else {
                        "Closest"
                    },
                    autoChipSelected = liveState.autoSelectClosest,
                    autoChipEnabled = !liveState.burstCapture.capturing,
                    onToggleAutoChip = onToggleAutoClosest,
                    onSelectBody = onSelectBody,
                    autoChipTestTag = "body_chip_closest",
                    bodyChipTestTagPrefix = "body_chip_",
                    skyOverlayBodies = liveState.skyOverlayBodies,
                    onOpenStarMap = { showStarMap = true }
                )

                // Target Almanac Preview + Limb (LL / UL / CTR for Sun & Moon)
                val activePreviewBody = if (liveState.autoSelectClosest) {
                    closestInCircle?.let { AlmanacEngine.bodyById(it.id) }
                } else {
                    liveState.selectedBody
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (liveState.autoSelectClosest) {
                            if (closestInCircle != null) {
                                Text(
                                    text = "Closest • ${closestInCircle.displayName} (${String.format(Locale.US, "%.1f°", closestInCircle.angularDistanceDeg)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Aim Hc ${AlmanacEngine.formatDegMin(closestInCircle.hcDeg)} • Zn ${String.format(Locale.US, "%05.1f°", closestInCircle.znDeg)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            } else {
                                Text(
                                    text = if (nearestOverall != null) {
                                        "Outside ring • nearest: ${nearestOverall.displayName} (${String.format(Locale.US, "%.1f°", nearestOverall.angularDistanceDeg)})"
                                    } else {
                                        "Outside ring • tap Search or Shoot to ID"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (nearestOverall != null) {
                                        Text(
                                            text = "Use ${nearestOverall.displayName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable {
                                                    onSelectBody(AlmanacEngine.bodyById(nearestOverall.id))
                                                }
                                                .testTag("use_nearest_body_action")
                                        )
                                        Text(
                                            text = "Fix AR",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { onOpenAlignTab() }
                                                .testTag("fix_ar_from_hud_action")
                                        )
                                    }
                                    Text(
                                        text = "or Shoot to ID",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            val std = liveState.settings.almanacStandard
                            Text(
                                text = "${std.ghaLabel} ${AlmanacEngine.formatDegMin(liveState.ephemeris.ghaDeg)} • ${std.decLabel} ${AlmanacEngine.formatDec(liveState.ephemeris.decDeg)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Aim Hc ${AlmanacEngine.formatDegMin(liveState.predictedHcDeg)} • Zn ${String.format(Locale.US, "%05.1f°", liveState.predictedZnDeg)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = "Snap AR",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { onSnapArToTarget() }
                                        .testTag("snap_ar_target_action")
                                )
                            }
                        }
                    }

                    // Limb pills (LL / UL / CTR for Sun & Moon with explicit SD so zero double-counting)
                    if (activePreviewBody?.hasDiskLimb == true) {
                        val sdVal = liveState.ephemeris.semiDiameterArcMin
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(ObservedLimb.LOWER, ObservedLimb.UPPER, ObservedLimb.CENTER).forEach { limb ->
                                val isSel = liveState.selectedLimb == limb
                                val sdHint = when (limb) {
                                    ObservedLimb.LOWER -> String.format(Locale.US, " +%.0f'", sdVal)
                                    ObservedLimb.UPPER -> String.format(Locale.US, " −%.0f'", sdVal)
                                    ObservedLimb.CENTER -> " 0'"
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSel) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable { onSelectLimb(limb) }
                                        .padding(horizontal = 7.dp, vertical = 5.dp)
                                        .testTag("limb_${limb.code.lowercase()}")
                                ) {
                                    Text(
                                        text = "${limb.label(liveState.settings.almanacStandard)}$sdHint",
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

                // Guided A–B–A Roll-Flip & Stillness Guardrail Strip
                val abaEnabled = liveState.settings.abaCaptureEnabled
                val abaState = liveState.abaState
                val curAccelErr = abs(liveState.sensor.accelNormMps2 - STANDARD_GRAVITY_MPS2)
                val isStillNow = curAccelErr <= liveState.settings.stillnessAccelThresholdMps2 &&
                    (!liveState.sensor.hasGyroscope || liveState.sensor.gyroNormRadPerSec <= liveState.settings.stillnessGyroThresholdRadPerSec)
                if (abaEnabled) {
                    val step = abaState.nextStep
                    val activePts = if (abaState.inProgress) abaState.targetPoints else if (liveState.settings.abaFlipPoints == 2) 2 else 3
                    val stepNum = when (step) {
                        AbaStep.SHOT_A -> 1
                        AbaStep.SHOT_B -> 2
                        AbaStep.SHOT_A_PRIME -> 3
                    }
                    val stepLabel = if (activePts == 2 && step == AbaStep.SHOT_B) {
                        "Shot B • Flip 180° (2/2)"
                    } else {
                        "${step.promptLabel} ($stepNum/$activePts)"
                    }
                    val rollOk = LifeboatAccuracyMath.isRollAligned(
                        opticalRollDeg = liveState.sensor.opticalRollDeg,
                        step = step,
                        altitudeDeg = liveState.sensor.fusedAltitudeDeg
                    )
                    val windowRemSec = if (abaState.inProgress && abaState.startedAtEpochMs > 0L) {
                        (liveState.settings.abaWindowSec - ((liveState.utcEpochMs - abaState.startedAtEpochMs) / 1000L).toInt()).coerceAtLeast(0)
                    } else null
                    val oisFlag = if (liveState.deviceCapabilities.camera.oisSupported && !liveState.deviceCapabilities.camera.oisCanDisable) {
                        " • OIS ON!"
                    } else ""
                    Surface(
                        color = when {
                            abaState.lastRejectionMessage != null -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                            rollOk && isStillNow -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("aba_status_strip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(stepLabel)
                                        append(String.format(Locale.US, " • Roll %+.0f°", liveState.sensor.opticalRollDeg))
                                        if (windowRemSec != null) append(" • ${windowRemSec}s")
                                        append(if (isStillNow) " • STILL" else " • HOLD")
                                        append(oisFlag)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        abaState.lastRejectionMessage != null -> MaterialTheme.colorScheme.onErrorContainer
                                        rollOk && isStillNow -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                val seaState = liveState.settings.seaStateProfile
                                val burstSec = liveState.settings.burstDurationMs / 1000.0
                                val isWaveMode = burstSec > 1.5 || seaState != com.example.sensors.SeaStateProfile.CALM_ASHORE
                                val subMsg = abaState.lastRejectionMessage ?: if (isWaveMode) {
                                    String.format(
                                        Locale.US,
                                        "%s %.0fs wave avg → %s • wave/turn accel tilts gravity horizon.",
                                        seaState.shortLabel,
                                        burstSec,
                                        activeFixName
                                    )
                                } else {
                                    "${seaState.shortLabel} • $activeFixName • wave/turn accel tilts gravity horizon."
                                }
                                Text(
                                    text = subMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (abaState.lastRejectionMessage != null) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (abaState.lastRejectionMessage != null &&
                                    liveState.settings.seaStateProfile == SeaStateProfile.CALM_ASHORE
                                ) {
                                    TextButton(
                                        onClick = { onApplySeaStateProfile(SeaStateProfile.MODERATE_SWELL) },
                                        enabled = !liveState.burstCapture.capturing,
                                        modifier = Modifier.testTag("aba_use_swell_button")
                                    ) {
                                        Text("Use Swell", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (abaState.inProgress) {
                                    TextButton(
                                        onClick = onResetAbaSequence,
                                        enabled = !liveState.burstCapture.capturing,
                                        modifier = Modifier.testTag("aba_reset_button")
                                    ) {
                                        Text("Reset", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Primary Action Row: A–B–A / Auto 3× Toggle + Shoot CTA
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (abaEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .border(
                                width = 1.dp,
                                color = if (abaEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !liveState.burstCapture.capturing) { onToggleAbaMode() }
                            .padding(horizontal = 10.dp)
                            .testTag("aba_mode_toggle")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val modeLabel = when {
                                !abaEnabled -> "Auto 3×"
                                liveState.settings.abaFlipPoints == 2 -> "A–B 2pt"
                                else -> "A–B–A 3pt"
                            }
                            Text(
                                text = modeLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (abaEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                            )
                        }
                    }

                    Button(
                        interactionSource = shootInteractionSource,
                        onClick = {
                            val triggerId = pressedShootClosestId ?: latestClosestInCircle?.id
                            pressedShootClosestId = null
                            onShootSight(zoomRatio, triggerId, hudRadiusDeg)
                        },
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
                                    "Burst (${liveState.burstCapture.sampleCount})…"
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
                            val targetName = if (abaEnabled && abaState.inProgress && !abaState.lockedBodyName.isNullOrBlank()) {
                                abaState.lockedBodyName
                            } else if (liveState.autoSelectClosest) {
                                closestInCircle?.displayName ?: "ID after"
                            } else {
                                liveState.selectedBody.displayName(liveState.settings.almanacStandard)
                            }
                            val isManuallyLocked = !liveState.autoSelectClosest &&
                                !(abaEnabled && abaState.inProgress)
                            val shootText = when {
                                abaEnabled -> "Shoot ${abaState.nextStep.shortLabel} • $targetName" +
                                    if (isManuallyLocked) " (locked)" else ""
                                isManuallyLocked -> "Shoot $targetName (locked)"
                                else -> "Shoot $targetName ($sightCount)"
                            }
                            Text(
                                text = shootText,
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

    if (showCompassTipDialog) {
        CompassCalibrationDialog(
            liveState = liveState,
            onDismiss = { showCompassTipDialog = false },
            onResetAzimuthBias = {
                onResetAzimuthBias()
            },
            onSnapArToTarget = {
                onSnapArToTarget()
            },
            onOpenTargetAlign = {
                showCompassTipDialog = false
                onOpenAlignTab()
            }
        )
    }

    val activeRollPrompt = liveState.abaState.pendingRollPrompt
    if (activeRollPrompt != null && liveState.settings.abaCaptureEnabled) {
        AbaRollFlipPromptDialog(
            targetStep = activeRollPrompt,
            liveRollDeg = liveState.sensor.opticalRollDeg,
            liveAltitudeDeg = liveState.sensor.fusedAltitudeDeg,
            activeFixName = activeFixName,
            targetPoints = liveState.abaState.targetPoints,
            isUiInverted = isUiInverted,
            onClose = { onDismissRollPrompt(false) }
        )
    }

    val pendingIdentify = liveState.pendingIdentifySight
    if (pendingIdentify != null) {
        val refLat = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else liveState.settings.drLatDeg
        val refLon = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else liveState.settings.drLonDeg
        ReassignBodyDialog(
            sight = pendingIdentify,
            assumedLatDeg = refLat,
            assumedLonDeg = refLon,
            titleText = "Identify Sighted Object",
            confirmButtonText = "Identify & Save",
            dismissButtonText = "Later",
            onDismiss = onDismissIdentifySight,
            onConfirm = { newBody, newLimb ->
                onIdentifySightBody(pendingIdentify, newBody, newLimb)
            },
            onConfirmManual = { entry, limb ->
                onIdentifySightManual(pendingIdentify, entry, limb)
            }
        )
    }

    if (showStarMap) {
        StarMapScreen(
            liveState = liveState,
            onLockBodyForSight = { body ->
                onSelectBody(body)
                showStarMap = false
            },
            onBack = { showStarMap = false },
            modifier = Modifier.fillMaxSize()
        )
    }
    } // end root Box
}
