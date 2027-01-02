package com.example.ui

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.almanac.AlmanacEngine
import com.example.almanac.ObservedLimb
import com.example.diagnostics.DiagnosticLogger
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.BackCameraPose
import com.example.sensors.LimbEdgeDetector
import com.example.sensors.OpticalFrameExtractor
import com.example.sensors.OpticalLockState
import com.example.sensors.OpticalOffsetMath
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Reads the back camera's lens specs from Android to calculate its real vertical field of view.
@OptIn(ExperimentalCamera2Interop::class)
internal fun readBackCameraVerticalFovDeg(
    context: Context,
    viewWidthPx: Float,
    viewHeightPx: Float,
    boundCamera: Camera? = null
): Double {
    return try {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return 54.0
        val boundId = boundCamera?.let {
            try {
                Camera2CameraInfo.from(it.cameraInfo).cameraId
            } catch (_: Exception) {
                null
            }
        }
        val candidateIds = buildList {
            if (boundId != null && boundId in manager.cameraIdList) add(boundId)
            if ("0" in manager.cameraIdList && "0" != boundId) add("0")
            addAll(manager.cameraIdList.filter { it != boundId && it != "0" })
        }
        for (cameraId in candidateIds) {
            val chars = manager.getCameraCharacteristics(cameraId)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                if (sensorSize != null && focalLengths != null && focalLengths.isNotEmpty()) {
                    val cropRatioW = if (activeArray != null && pixelArray != null && pixelArray.width > 0 && activeArray.width() > 0) {
                        activeArray.width().toFloat() / pixelArray.width.toFloat()
                    } else 1f
                    val cropRatioH = if (activeArray != null && pixelArray != null && pixelArray.height > 0 && activeArray.height() > 0) {
                        activeArray.height().toFloat() / pixelArray.height.toFloat()
                    } else 1f
                    return BackCameraOrientationMath.computeVerticalFovDeg(
                        sensorWidthMm = sensorSize.width * cropRatioW,
                        sensorHeightMm = sensorSize.height * cropRatioH,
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

// Locks lens optics (OIS/EIS off, manual focus at infinity) so the camera doesn't shift stars mid-sight.
@OptIn(ExperimentalCamera2Interop::class)
private fun <T> lockCameraOptics(extender: Camera2Interop.Extender<T>) {
    extender.setCaptureRequestOption(
        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
    )
    extender.setCaptureRequestOption(
        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
    )
    extender.setCaptureRequestOption(
        CaptureRequest.CONTROL_AF_MODE,
        CaptureRequest.CONTROL_AF_MODE_OFF
    )
    extender.setCaptureRequestOption(
        CaptureRequest.LENS_FOCUS_DISTANCE,
        0.0f
    )
}

// Connects Android's CameraX live video stream to the screen.
// When Optical Lock is turned on, it also scans each frame for the brightest star dot!
@OptIn(ExperimentalCamera2Interop::class)
@Composable
internal fun CameraXPreviewLayer(
    opticalLockEnabled: Boolean,
    latestLiveState: LiveSextantUiState,
    zoomRatio: Float,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    onOpticalLockFrame: (OpticalLockState) -> Unit,
    onSamplePoseAtTimestampNs: (Long) -> BackCameraPose?,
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
    val currentPoseSampler by rememberUpdatedState(onSamplePoseAtTimestampNs)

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
            val previewResolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
            val preview = Preview.Builder()
                .setResolutionSelector(previewResolutionSelector)
                .also { lockCameraOptics(Camera2Interop.Extender(it)) }
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            cameraProvider.unbindAll()

            val camera = if (opticalLockEnabled) {
                var reusableLuma: ByteArray? = null
                var hadLock = false
                var lastNormX = 0.5f
                var lastNormY = 0.5f
                var lastEmitMs = 0L

                val analysisResolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(analysisResolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .also { lockCameraOptics(Camera2Interop.Extender(it)) }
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
                        val effZoom = currentZoom.coerceIn(1f, 12f)
                        val minImgDim = minOf(imgW, imgH).toFloat()
                        val gateRadiusPx = if (hadLock) minImgDim * 0.12f else minImgDim * 0.14f
                        val aperturePx = if (live.selectedBody.hasDiskLimb) {
                            (16f * effZoom).roundToInt().coerceIn(14, 48)
                        } else {
                            10
                        }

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
                        val diskTarget = live.selectedBody.hasDiskLimb ||
                            live.abaState.lockedBodyId.equals("SUN", true) ||
                            live.abaState.lockedBodyId.equals("MOON", true)
                        if (det == null && !diskTarget) {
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

                        val zoomedVFov = live.cameraVerticalFovDeg.coerceIn(20.0, 110.0) / effZoom
                        // Match the camera frame's exact shutter timestamp against our IMU history buffer
                        // so camera pipeline delay (60-150 ms) doesn't offset the star's real altitude.
                        val poseAtShutter = currentPoseSampler(imageProxy.imageInfo.timestamp)
                        val poseAltDeg = poseAtShutter?.altitudeDeg ?: live.sensor.fusedAltitudeDeg
                        val poseAzDeg = poseAtShutter?.azimuthDeg ?: live.sensor.fusedAzimuthDeg
                        // Use full -180..+180° optical roll so upside-down Shot B frames un-rotate accurately.
                        val poseRollDeg = poseAtShutter?.opticalRollDeg ?: live.sensor.opticalRollDeg
                        if (poseAtShutter == null) {
                            DiagnosticLogger.logFallback(
                                "pose_fallback_latest",
                                "cameraTs=${imageProxy.imageInfo.timestamp} using latest fused pose"
                            )
                        }

                        val diskBody = live.selectedBody.hasDiskLimb ||
                            live.abaState.lockedBodyId.equals("SUN", true) ||
                            live.abaState.lockedBodyId.equals("MOON", true)
                        val diskBodyId = live.abaState.lockedBodyId?.takeIf {
                            it.equals("SUN", true) || it.equals("MOON", true)
                        } ?: live.selectedBody.id
                        var trackImgX = det?.imgX ?: imgSearchX
                        var trackImgY = det?.imgY ?: imgSearchY
                        var limbDetected = false
                        var chosenLimb: String? = null
                        var limbReject: String? = null
                        var edgeContrast = 0.0
                        var edgeResidual = 0.0
                        var diskRadiusPx = 0.0
                        var expectedSdPx = 0.0
                        if (diskBody && (diskBodyId.equals("SUN", true) || diskBodyId.equals("MOON", true))) {
                            val halfVFovRad = Math.toRadians(live.cameraVerticalFovDeg.coerceIn(20.0, 110.0) * 0.5)
                            val focalPx = (imgH.coerceAtLeast(1) * 0.5) * effZoom / kotlin.math.tan(halfVFovRad)
                            val sdDeg = if (diskBodyId.equals("MOON", true)) {
                                live.ephemeris.semiDiameterArcMin / 60.0
                            } else {
                                live.ephemeris.semiDiameterArcMin / 60.0
                            }
                            expectedSdPx = sdDeg * Math.toRadians(1.0) * focalPx
                            val (upVx, upVy) = LimbEdgeDetector.skyUpInViewport(poseRollDeg)
                            val (imgUpX, imgUpY) = OpticalOffsetMath.mapViewportToImage(
                                vx = viewW / 2f + upVx * 40f,
                                vy = viewH / 2f + upVy * 40f,
                                imgWidth = imgW,
                                imgHeight = imgH,
                                rotationDeg = rotDeg,
                                viewWidth = viewW,
                                viewHeight = viewH
                            )
                            val (imgCtrX, imgCtrY) = OpticalOffsetMath.mapViewportToImage(
                                vx = viewW / 2f,
                                vy = viewH / 2f,
                                imgWidth = imgW,
                                imgHeight = imgH,
                                rotationDeg = rotDeg,
                                viewWidth = viewW,
                                viewHeight = viewH
                            )
                            val moonIllum = if (diskBodyId.equals("MOON", true) && live.hasAssumedPosition) {
                                AlmanacEngine.moonIllumination(live.utcEpochMs, live.assumedLatDeg, live.assumedLonDeg)
                            } else null
                            if (diskBodyId.equals("MOON", true) && moonIllum == null) {
                                limbReject = "Moon limb not found: re-center / adjust zoom / check filter. (need GPS or assumed position for phase)"
                            }
                            val limb = LimbEdgeDetector.detect(
                                luma = luma,
                                width = imgW,
                                height = imgH,
                                searchCenterX = det?.imgX ?: imgSearchX,
                                searchCenterY = det?.imgY ?: imgSearchY,
                                searchRadiusPx = gateRadiusPx * 1.6f,
                                skyUpX = imgUpX - imgCtrX,
                                skyUpY = imgUpY - imgCtrY,
                                expectedSdPx = expectedSdPx,
                                bodyId = diskBodyId,
                                moonLitLimb = moonIllum?.litVerticalLimb,
                                moonIlluminatedFraction = moonIllum?.illuminatedFraction ?: 0.0
                            )
                            diskRadiusPx = limb.diskRadiusPx
                            edgeContrast = limb.contrast
                            edgeResidual = limb.residualPx
                            limbReject = limb.rejectReason
                            if (limb.reliable && limb.chosenLimb != null && limb.chosenLimb != ObservedLimb.CENTER) {
                                val locked = live.abaState.lockedLimb
                                if (locked != null && locked != limb.chosenLimb) {
                                    limbDetected = false
                                    chosenLimb = null
                                    limbReject = "A–B–A limb changed: keep the same ${locked.code} limb"
                                } else {
                                    limbDetected = true
                                    chosenLimb = limb.chosenLimb.code
                                    trackImgX = limb.chosenX
                                    trackImgY = limb.chosenY
                                }
                            } else {
                                limbDetected = false
                                chosenLimb = null
                                limbReject = limb.rejectReason
                                    ?: "${if (diskBodyId.equals("MOON", true)) "Moon" else "Sun"} limb not found: re-center / adjust zoom / check filter."
                            }
                            DiagnosticLogger.logEvent(
                                "limb_edge",
                                "body=$diskBodyId limb=${chosenLimb ?: "NONE"} contrast=${"%.1f".format(edgeContrast)} residualPx=${"%.2f".format(edgeResidual)} radiusPx=${"%.1f".format(diskRadiusPx)} expectedSdPx=${"%.1f".format(expectedSdPx)} reason=${limbReject ?: "ok"}"
                            )
                        }

                        val (vx, vy) = OpticalOffsetMath.mapImageToViewport(
                            imgX = trackImgX,
                            imgY = trackImgY,
                            imgWidth = imgW,
                            imgHeight = imgH,
                            rotationDeg = rotDeg,
                            viewWidth = viewW,
                            viewHeight = viewH
                        )
                        val normX = (vx / viewW).coerceIn(0f, 1f)
                        val normY = (vy / viewH).coerceIn(0f, 1f)

                        val offset = OpticalOffsetMath.computeAngularOffsetFromPinhole(
                            dxPx = vx - viewW / 2f,
                            dyPx = vy - viewH / 2f,
                            viewHeightPx = viewH.toDouble(),
                            verticalFovDeg = live.cameraVerticalFovDeg,
                            zoomRatio = effZoom.toDouble(),
                            rollDeg = poseRollDeg,
                            sensorAltDeg = poseAltDeg
                        )

                        val maxAllowedOffsetDeg = minOf(zoomedVFov * 0.25, 8.0)
                        val fastMotion = live.sensor.angularSpeedDegPerSec > 8.0 ||
                            offset.totalOffsetDeg > maxAllowedOffsetDeg

                        val compAlt = (poseAltDeg + live.micrometerTrimDeg + offset.deltaAltDeg)
                            .coerceIn(-89.5, 89.5)
                        val compAz = BackCameraOrientationMath.normalizeAzimuth(
                            poseAzDeg + offset.deltaAzDeg
                        )

                        val diskLimbMissing = diskBody &&
                            (diskBodyId.equals("SUN", true) || diskBodyId.equals("MOON", true)) &&
                            !limbDetected
                        val lockConfidence = det?.confidence ?: if (limbDetected) 0.7f else 0f
                        hadLock = !diskLimbMissing
                        lastNormX = normX
                        lastNormY = normY

                        DiagnosticLogger.offerCameraFrame(
                            cameraTimestampNs = imageProxy.imageInfo.timestamp,
                            sensorTimestampNs = live.sensor.latestTimestampNs,
                            poseHit = poseAtShutter != null,
                            fallbackLatest = poseAtShutter == null,
                            confidence = lockConfidence,
                            rejected = fastMotion || diskLimbMissing,
                            locked = !fastMotion && !diskLimbMissing
                        )
                        currentCallback(
                            OpticalLockState(
                                enabled = true,
                                isLocked = !diskLimbMissing,
                                screenNormX = normX,
                                screenNormY = normY,
                                deltaAltDeg = offset.deltaAltDeg,
                                deltaAzDeg = offset.deltaAzDeg,
                                totalOffsetDeg = offset.totalOffsetDeg,
                                compensatedAltDeg = compAlt,
                                compensatedAzDeg = compAz,
                                confidence = lockConfidence,
                                angularSpeedDegPerSec = live.sensor.angularSpeedDegPerSec,
                                frameRejectedFastMotion = fastMotion,
                                timestampMs = nowMs,
                                lockedBodyId = if (diskBody) diskBodyId else live.selectedBody.id,
                                limbDetected = limbDetected,
                                chosenLimb = chosenLimb,
                                limbRejectReason = limbReject,
                                edgeContrast = edgeContrast,
                                edgeResidualPx = edgeResidual,
                                diskRadiusPx = diskRadiusPx,
                                expectedSdPx = expectedSdPx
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
