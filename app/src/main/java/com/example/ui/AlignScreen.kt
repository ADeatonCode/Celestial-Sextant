package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.sensors.AlignMode
import com.example.sensors.AlignStarObservation
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.BackCameraPose
import com.example.sensors.OpticalLockState
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.BodyQuickPicker
import com.example.ui.components.SextantReticleCanvas
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dedicated camera-assisted alignment screen for 3-Body (full horizon tilt plane + separation checks),
 * 2-Body (lunar-distance check + tilt verification or 1D chord tilt), and 1-Body (IE trim preserving
 * saved tilt, or fresh single-body alignment).
 */
@Composable
fun AlignScreen(
    liveState: LiveSextantUiState,
    onRecordAlignPoint: (CelestialBody, ObservedLimb, AlignMode, Boolean) -> Unit,
    onClearAlignPoints: () -> Unit,
    onResetOpticalCalibration: () -> Unit,
    onResetAzimuthBias: () -> Unit = {},
    onCameraVerticalFovChanged: (Double) -> Unit,
    onOpticalLockFrame: (OpticalLockState) -> Unit,
    onSamplePoseAtTimestampNs: (Long) -> BackCameraPose?,
    onPermissionsUpdated: () -> Unit,
    isUiInverted: Boolean = false
) {
    val context = LocalContext.current
    val std = liveState.settings.almanacStandard

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(8f) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    val hasSavedTilt = abs(liveState.settings.tiltNorthArcMin) > 0.05 ||
        abs(liveState.settings.tiltEastArcMin) > 0.05

    var alignMode by rememberSaveable { mutableStateOf(AlignMode.THREE_BODY) }
    var keepTilt by rememberSaveable { mutableStateOf(hasSavedTilt) }
    // Lets you hide AR labels while centering a star on the Align tab without changing the Sextant tab.
    var showSkyOverlay by rememberSaveable { mutableStateOf(true) }
    var useNearest by remember { mutableStateOf(false) }
    var manualBodyId by rememberSaveable { mutableStateOf(liveState.selectedBody.id) }
    val manualBody = remember(manualBodyId) { AlmanacEngine.bodyById(manualBodyId) }

    // Never leave the Align tab pre-selected on a set Sun or below-horizon body when opened.
    LaunchedEffect(liveState.skyOverlayBodies) {
        if (liveState.skyOverlayBodies.isEmpty()) return@LaunchedEffect
        val currentHc = liveState.skyOverlayBodies.firstOrNull { it.id == manualBodyId }?.hcDeg ?: -90.0
        if (currentHc <= 0.0) {
            val brightestRisen = liveState.skyOverlayBodies
                .filter { it.hcDeg > 0.0 }
                .minByOrNull { it.magnitude }
            if (brightestRisen != null) {
                manualBodyId = brightestRisen.id
            }
        }
    }

    val nearestOverlay = remember(liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.minByOrNull { it.angularDistanceDeg }
    }
    val nearestBody = remember(nearestOverlay?.id) {
        nearestOverlay?.let { AlmanacEngine.bodyById(it.id) }
    }
    val effectiveBody = if (useNearest && nearestBody != null) nearestBody else manualBody

    var diskLimb by remember {
        mutableStateOf(
            if (liveState.selectedBody.hasDiskLimb) liveState.selectedLimb else ObservedLimb.LOWER
        )
    }
    val effectiveLimb = if (effectiveBody.hasDiskLimb) diskLimb else ObservedLimb.CENTER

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
        if (zoomRatio > maxZoomRatio) zoomRatio = maxZoomRatio
    }

    LaunchedEffect(zoomRatio, boundCamera, maxZoomRatio) {
        val cam = boundCamera ?: return@LaunchedEffect
        val zState = cam.cameraInfo.zoomState.value
        val hwMin = zState?.minZoomRatio ?: 1f
        val hwMax = zState?.maxZoomRatio ?: maxZoomRatio
        cam.cameraControl.setZoomRatio(zoomRatio.coerceIn(hwMin.coerceAtLeast(1f), hwMax.coerceAtLeast(1f)))
    }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("align_screen")
    ) {
        // 1. Live camera viewfinder with reticle and optical lock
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
                    // Optical lock runs automatically — center the target and record.
                    opticalLockEnabled = true,
                    latestLiveState = liveState,
                    zoomRatio = zoomRatio,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    onOpticalLockFrame = onOpticalLockFrame,
                    onSamplePoseAtTimestampNs = onSamplePoseAtTimestampNs,
                    onCameraBound = { cam -> boundCamera = cam },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncDrawableImage(
                    resId = R.drawable.img_celestial_horizon_1797280806619,
                    contentDescription = "Optical horizon fallback background",
                    contentScale = ContentScale.Crop,
                    alpha = 0.45f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            val isOpticallyCalibrated = liveState.settings.isOpticallyCalibrated ||
                abs(liveState.settings.indexErrorArcMin) > 0.05 ||
                abs(liveState.settings.azimuthBiasDeg) > 0.05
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
                invertLabels = isUiInverted,
                modifier = Modifier.fillMaxSize()
            )

            // Top bar: Title + AR toggle (optical lock runs automatically in the background)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .graphicsLayer {
                        rotationZ = if (isUiInverted) 180f else 0f
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        RoundedCornerShape(12.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (liveState.phoneLocation.available) Icons.Outlined.GpsFixed else Icons.Outlined.GpsOff,
                            contentDescription = if (liveState.phoneLocation.available) "GPS locked" else "Using DR position",
                            tint = if (liveState.phoneLocation.available) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (liveState.phoneLocation.available) {
                                String.format(Locale.US, "GPS ±%.0fm", liveState.phoneLocation.accuracyMeters)
                            } else {
                                "DR fallback"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (liveState.phoneLocation.available) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Toggle AR sky labels on/off so bright or faint stars are easy to center unobstructed.
                    Surface(
                        color = if (showSkyOverlay) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f)
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                if (showSkyOverlay) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                RoundedCornerShape(12.dp)
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showSkyOverlay = !showSkyOverlay }
                            .testTag("align_ar_sky_toggle")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (showSkyOverlay) "AR" else "AR OFF",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (showSkyOverlay) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            if (!hasCameraPermission) {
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
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer {
                            rotationZ = if (isUiInverted) 180f else 0f
                        }
                        .testTag("align_enable_camera_button")
                ) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Enable Camera & GPS")
                }
            }

            // Bottom-right quick zoom presets
            if (hasCameraPermission) {
                val zoomPresets = remember(maxZoomRatio) {
                    buildList {
                        add(1f)
                        if (maxZoomRatio >= 2f) add(2f)
                        if (maxZoomRatio >= 4f) add(4f)
                        val topPreset = if (maxZoomRatio >= 8f) 8f else maxZoomRatio
                        if (topPreset > 4.5f || (maxZoomRatio > 2.2f && maxZoomRatio < 4f)) add(topPreset)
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
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        zoomPresets.forEach { preset ->
                            val isSelected = abs(zoomRatio - preset) < 0.25f
                            val label = if (preset == preset.toInt().toFloat()) "${preset.toInt()}×"
                            else String.format(Locale.US, "%.1f×", preset)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                    )
                                    .clickable { zoomRatio = preset.coerceIn(1f, maxZoomRatio) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Dedicated 3-Body / 2-Body / 1-Body Alignment Control Deck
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
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Header: saved calibration status + Clear/Reset
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sky Alignment",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val tiltText = if (hasSavedTilt) {
                                String.format(
                                    Locale.US,
                                    " • N%+.1f' E%+.1f'",
                                    liveState.settings.tiltNorthArcMin,
                                    liveState.settings.tiltEastArcMin
                                )
                            } else {
                                " • Tilt 0'"
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "IE %+.1f'%s • AR %+.1f°",
                                    liveState.settings.indexErrorArcMin,
                                    tiltText,
                                    liveState.settings.azimuthBiasDeg
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Clears only the horizontal AR compass shift while keeping your solved IE and tilt plane.
                            if (abs(liveState.settings.azimuthBiasDeg) > 0.5) {
                                TextButton(
                                    onClick = onResetAzimuthBias,
                                    modifier = Modifier.testTag("align_zero_ar_button")
                                ) {
                                    Text("Zero AR", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (liveState.threeStarAlignPoints.isNotEmpty() ||
                                liveState.lastOneBodySolution != null ||
                                liveState.lastTwoBodySolution != null ||
                                liveState.lastThreeStarSolution != null
                            ) {
                                TextButton(
                                    onClick = onClearAlignPoints,
                                    modifier = Modifier.testTag("align_clear_points_button")
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            TextButton(
                                onClick = onResetOpticalCalibration,
                                modifier = Modifier.testTag("align_reset_button")
                            ) {
                                Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset calibration", modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Reset", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // 3-Body / 2-Body / 1-Body selector
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(AlignMode.THREE_BODY, AlignMode.TWO_BODY, AlignMode.ONE_BODY)
                        modes.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = alignMode == mode,
                                onClick = {
                                    if (alignMode != mode) {
                                        alignMode = mode
                                        onClearAlignPoints()
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                                modifier = Modifier.testTag("align_mode_${mode.count}body")
                            ) {
                                val badge = if (alignMode == mode &&
                                    liveState.threeStarAlignPoints.isNotEmpty() &&
                                    liveState.threeStarAlignPoints.size < mode.count
                                ) {
                                    " (${liveState.threeStarAlignPoints.size}/${mode.count})"
                                } else ""
                                Text(
                                    text = "${mode.label}$badge",
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }

                    // Mode-specific keep-tilt option for 1-Body and 2-Body
                    if (alignMode != AlignMode.THREE_BODY) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = keepTilt,
                                onClick = { keepTilt = true },
                                label = {
                                    Text(
                                        text = if (alignMode == AlignMode.ONE_BODY) "Keep Tilt (Trim IE)" else "Verify Tilt + Trim IE",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("align_keep_tilt_chip")
                            )
                            FilterChip(
                                selected = !keepTilt,
                                onClick = { keepTilt = false },
                                label = {
                                    Text(
                                        text = if (alignMode == AlignMode.ONE_BODY) "Fresh IE (Zero Tilt)" else "Fresh 1D Chord Tilt",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("align_fresh_solve_chip")
                            )
                        }
                    }

                    // Diagnostics panel + 360° horizon spread compass for multi-body modes
                    AlignDiagnosticsCard(
                        alignMode = alignMode,
                        keepTilt = keepTilt,
                        liveState = liveState,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Show only the 15 brightest bodies currently above the horizon (Hc > 0°),
                    // so set Sun / unrisen Moon / below-horizon stars never clutter alignment.
                    val visibleHcById = remember(liveState.skyOverlayBodies) {
                        liveState.skyOverlayBodies.associate { it.id to it.hcDeg }
                    }
                    BodyQuickPicker(
                        standard = std,
                        selectedBodyId = manualBodyId,
                        visibleHcById = visibleHcById,
                        autoChipLabel = if (useNearest && nearestOverlay != null) {
                            "Nearest • ${nearestOverlay.displayName} (${String.format(Locale.US, "%.1f°", nearestOverlay.angularDistanceDeg)})"
                        } else {
                            "Nearest"
                        },
                        autoChipSelected = useNearest,
                        onToggleAutoChip = { useNearest = !useNearest },
                        onSelectBody = { body ->
                            useNearest = false
                            manualBodyId = body.id
                        },
                        autoChipTestTag = "align_body_nearest",
                        bodyChipTestTagPrefix = "align_body_",
                        skyOverlayBodies = liveState.skyOverlayBodies
                    )

                    // Limb pills for Sun / Moon
                    if (effectiveBody.hasDiskLimb) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                ObservedLimb.LOWER to "LL (Bottom)",
                                ObservedLimb.UPPER to "UL (Top)",
                                ObservedLimb.CENTER to "Center"
                            ).forEach { (limb, caption) ->
                                val isSel = effectiveLimb == limb
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSel) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .border(
                                            1.dp,
                                            if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { diskLimb = limb }
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                        .testTag("align_limb_${limb.code.lowercase()}")
                                ) {
                                    Text(
                                        text = caption,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (effectiveBody.id == "SUN") {
                            Text(
                                text = "Solar safety: use an ISO 12312-2 solar filter or Shade 14 welding glass on eyes & lens.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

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
                                onValueChange = { zoomRatio = it.coerceIn(1f, maxZoomRatio) },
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

                // Primary Capture CTA
                Button(
                    onClick = { onRecordAlignPoint(effectiveBody, effectiveLimb, alignMode, keepTilt) },
                    enabled = !liveState.burstCapture.capturing,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("align_confirm_button")
                ) {
                    if (liveState.burstCapture.capturing) {
                        CircularProgressIndicator(
                            progress = { liveState.burstCapture.progress },
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSecondary,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = liveState.burstCapture.label.ifBlank { "Aligning…" },
                            style = MaterialTheme.typography.labelLarge
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val limbSuffix = if (effectiveBody.hasDiskLimb) " (${effectiveLimb.label(std)})" else ""
                        val nextNum = if (liveState.threeStarAlignPoints.size >= alignMode.count) 1
                        else liveState.threeStarAlignPoints.size + 1
                        val btnText = when (alignMode) {
                            AlignMode.ONE_BODY -> if (keepTilt) {
                                "Trim IE: ${effectiveBody.displayName(std)}$limbSuffix"
                            } else {
                                "Align IE: ${effectiveBody.displayName(std)}$limbSuffix"
                            }
                            AlignMode.TWO_BODY -> "Capture $nextNum/2: ${effectiveBody.displayName(std)}$limbSuffix"
                            AlignMode.THREE_BODY -> "Capture $nextNum/3: ${effectiveBody.displayName(std)}$limbSuffix"
                        }
                        Text(
                            text = btnText,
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

@Composable
private fun AlignDiagnosticsCard(
    alignMode: AlignMode,
    keepTilt: Boolean,
    liveState: LiveSextantUiState,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (alignMode != AlignMode.ONE_BODY) {
                SkyAlignSpreadCompass(
                    points = liveState.threeStarAlignPoints,
                    currentAzDeg = liveState.calibratedTrackingAzimuthDeg,
                    modifier = Modifier.size(56.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val points = liveState.threeStarAlignPoints
                if (points.isNotEmpty()) {
                    Text(
                        text = points.mapIndexed { idx, p ->
                            String.format(
                                Locale.US,
                                "S%d %s (Az %.0f°, %+.0f')",
                                idx + 1,
                                p.bodyName,
                                BackCameraOrientationMath.normalizeAzimuth(p.trueZnDeg),
                                p.residualIeArcMin
                            )
                        }.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                when (alignMode) {
                    AlignMode.ONE_BODY -> {
                        val sol = liveState.lastOneBodySolution
                        if (sol != null) {
                            Text(
                                text = sol.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        } else {
                            Text(
                                text = if (keepTilt) {
                                    "Daytime Sun or mid-session check: adjusts IE while keeping your saved N/E tilt plane."
                                } else {
                                    "Quick single-target align: sets IE and clears N/E tilt to 0'."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AlignMode.TWO_BODY -> {
                        val sol = liveState.lastTwoBodySolution
                        if (sol != null) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "S1↔S2 Δ%+.2f° • spread %.1f'",
                                    sol.pairCheck.errorDeg,
                                    sol.residualSpreadArcMin
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = sol.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sol.keptExistingTilt && sol.residualSpreadArcMin > 15.0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        } else {
                            Text(
                                text = "Pair two widely spaced bodies (e.g. Sun + Moon): checks true sky separation and verifies tilt or fits a 1D axis.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AlignMode.THREE_BODY -> {
                        val sol = liveState.lastThreeStarSolution
                        if (sol != null) {
                            val pairsText = sol.pairChecks.joinToString("  ") {
                                String.format(Locale.US, "%s Δ%+.2f°", it.label, it.errorDeg)
                            }
                            Text(
                                text = pairsText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = sol.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sol.tiltPlaneSolved) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        } else {
                            Text(
                                text = "Space 3 bodies ~90°–120° apart in azimuth to null full-sky tilt + check all 3 sky separations.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

// Mini 360° compass ring showing where S1/S2/S3 sit around the horizon vs. your live heading.
@Composable
private fun SkyAlignSpreadCompass(
    points: List<AlignStarObservation>,
    currentAzDeg: Double,
    modifier: Modifier = Modifier
) {
    val ringColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val pointColor = MaterialTheme.colorScheme.secondary
    val headingColor = MaterialTheme.colorScheme.primary
    val linkColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = (minOf(size.width, size.height) / 2f) - 4.dp.toPx()

        drawCircle(color = ringColor, radius = radius, center = Offset(cx, cy), style = Stroke(width = 1.5.dp.toPx()))
        // Subtle N/E/S/W ticks
        for (deg in listOf(0.0, 90.0, 180.0, 270.0)) {
            val rad = (deg - 90.0) * PI / 180.0
            val p1 = Offset(cx + ((radius - 3.dp.toPx()) * cos(rad)).toFloat(), cy + ((radius - 3.dp.toPx()) * sin(rad)).toFloat())
            val p2 = Offset(cx + (radius * cos(rad)).toFloat(), cy + (radius * sin(rad)).toFloat())
            drawLine(ringColor, p1, p2, strokeWidth = 1.2.dp.toPx())
        }

        // Live heading needle tick
        val hRad = (currentAzDeg - 90.0) * PI / 180.0
        drawLine(
            color = headingColor,
            start = Offset(cx, cy),
            end = Offset(cx + (radius * 0.72f * cos(hRad)).toFloat(), cy + (radius * 0.72f * sin(hRad)).toFloat()),
            strokeWidth = 1.5.dp.toPx()
        )

        // Connect captured alignment points to visualize triangle spread
        val offsets = points.map { p ->
            val rad = (p.trueZnDeg - 90.0) * PI / 180.0
            Offset(cx + (radius * cos(rad)).toFloat(), cy + (radius * sin(rad)).toFloat())
        }
        if (offsets.size >= 2) {
            for (i in offsets.indices) {
                val next = offsets[(i + 1) % offsets.size]
                if (offsets.size > 2 || i == 0) {
                    drawLine(linkColor, offsets[i], next, strokeWidth = 1.5.dp.toPx())
                }
            }
        }
        offsets.forEach { pt ->
            drawCircle(color = pointColor, radius = 3.8.dp.toPx(), center = pt)
        }
    }
}
