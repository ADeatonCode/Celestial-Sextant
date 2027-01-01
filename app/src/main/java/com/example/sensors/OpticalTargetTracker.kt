package com.example.sensors

import androidx.camera.core.ImageProxy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// How many degrees off-center the locked star or planet is right now.
// This lets the app fix shaky hands automatically.
data class OpticalAngularOffset(
    val deltaAltDeg: Double,
    val deltaAzDeg: Double,
    val totalOffsetDeg: Double
)

// Info about the brightest dot (star or planet) found inside the search circle.
data class CentroidDetection(
    val imgX: Float,
    val imgY: Float,
    val peakLuma: Int,
    val bgMean: Double,
    val bgStdDev: Double,
    val confidence: Float,
    val areaPx: Int
)

// Live snapshot of the target-lock feature shown on the camera screen.
// Tells the app if we are locked onto a star, where it sits on screen,
// and what its corrected height (Ha) and compass direction are.
data class OpticalLockState(
    // Always enabled automatically — bring the target into the reticle and shoot.
    val enabled: Boolean = true,
    val isLocked: Boolean = false,
    val screenNormX: Float = 0.5f,
    val screenNormY: Float = 0.5f,
    val deltaAltDeg: Double = 0.0,
    val deltaAzDeg: Double = 0.0,
    val totalOffsetDeg: Double = 0.0,
    val compensatedAltDeg: Double = 0.0,
    val compensatedAzDeg: Double = 0.0,
    val confidence: Float = 0f,
    val angularSpeedDegPerSec: Double = 0.0,
    val frameRejectedFastMotion: Boolean = false,
    val timestampMs: Long = 0L,
    val lockedBodyId: String? = null,
    val limbDetected: Boolean = false,
    val chosenLimb: String? = null,
    val limbRejectReason: String? = null,
    val edgeContrast: Double = 0.0,
    val edgeResidualPx: Double = 0.0,
    val diskRadiusPx: Double = 0.0,
    val expectedSdPx: Double = 0.0
)

/**
 * This helper acts like a steady tripod inside the app.
 * It finds the bright dot of a star or planet in the camera picture,
 * measures how far it drifted from the middle crosshair, and turns that
 * pixel gap into real sky degrees. That way hand wobble gets cancelled out:
 *   Fixed Height = Phone Tilt Height + Star Drift Offset
 */
object OpticalOffsetMath {
    // Number we multiply by to turn degrees into radians for sin/cos math.
    private const val DEG_TO_RAD = PI / 180.0

    /**
     * Turns a screen distance (how many pixels right and down the star is from center)
     * into real sky angle differences. First it "un-spins" the phone tilt so up
     * actually means straight up in the sky.
     */
    fun computeAngularOffset(
        dxPx: Float,
        dyPx: Float,
        pxPerDeg: Double,
        rollDeg: Double,
        sensorAltDeg: Double
    ): OpticalAngularOffset {
        val safePxPerDeg = pxPerDeg.coerceAtLeast(1e-3)
        val rollRad = rollDeg * DEG_TO_RAD
        val cosR = cos(rollRad)
        val sinR = sin(rollRad)

        // Un-spin the screen offset so phone sideways tilt doesn't mess up up/down.
        val unrotDx = dxPx * cosR - dyPx * sinR
        val unrotDy = dxPx * sinR + dyPx * cosR

        // Turn pixel distances into degrees. Screen Y grows downward, so flip the sign for height.
        val horizDeg = unrotDx / safePxPerDeg
        val deltaAltDeg = -unrotDy / safePxPerDeg
        // Lines of compass direction squeeze together near the top of the sky, so adjust for that.
        val cosAlt = cos(sensorAltDeg.coerceIn(-80.0, 80.0) * DEG_TO_RAD).coerceAtLeast(0.18)
        val deltaAzDeg = horizDeg / cosAlt
        val totalOffsetDeg = hypot(horizDeg, deltaAltDeg)

        return OpticalAngularOffset(
            deltaAltDeg = deltaAltDeg,
            deltaAzDeg = deltaAzDeg,
            totalOffsetDeg = totalOffsetDeg
        )
    }

    /**
     * Exact pinhole-camera version of [computeAngularOffset].
     * Uses atan2(pixelOffset, focalLengthPx) instead of a flat pixels-per-degree ratio,
     * which removes up to ~10% error on wide phone lenses and off-center stars.
     */
    fun computeAngularOffsetFromPinhole(
        dxPx: Float,
        dyPx: Float,
        viewHeightPx: Double,
        verticalFovDeg: Double,
        zoomRatio: Double,
        rollDeg: Double,
        sensorAltDeg: Double
    ): OpticalAngularOffset {
        val halfVFovRad = (verticalFovDeg.coerceIn(20.0, 110.0) * 0.5) * DEG_TO_RAD
        val focalLengthPx = (viewHeightPx.coerceAtLeast(1.0) * 0.5) * zoomRatio.coerceIn(1.0, 12.0) / tan(halfVFovRad)
        val rollRad = rollDeg * DEG_TO_RAD
        val cosR = cos(rollRad)
        val sinR = sin(rollRad)

        val unrotDx = dxPx * cosR - dyPx * sinR
        val unrotDy = dxPx * sinR + dyPx * cosR

        val horizDeg = atan2(unrotDx, focalLengthPx) / DEG_TO_RAD
        val deltaAltDeg = atan2(-unrotDy, focalLengthPx) / DEG_TO_RAD
        val cosAlt = cos(sensorAltDeg.coerceIn(-80.0, 80.0) * DEG_TO_RAD).coerceAtLeast(0.18)
        val deltaAzDeg = horizDeg / cosAlt
        val totalOffsetDeg = hypot(horizDeg, deltaAltDeg)

        return OpticalAngularOffset(
            deltaAltDeg = deltaAltDeg,
            deltaAzDeg = deltaAzDeg,
            totalOffsetDeg = totalOffsetDeg
        )
    }

    /**
     * Matches a pixel spot from the raw camera picture to the exact same spot
     * on the phone screen (accounting for screen rotation and zooming to fill).
     */
    fun mapImageToViewport(
        imgX: Float,
        imgY: Float,
        imgWidth: Int,
        imgHeight: Int,
        rotationDeg: Int,
        viewWidth: Float,
        viewHeight: Float
    ): Pair<Float, Float> {
        val normRot = ((rotationDeg % 360) + 360) % 360
        val rotW: Float
        val rotH: Float
        val ux: Float
        val uy: Float

        when (normRot) {
            90 -> {
                rotW = imgHeight.toFloat()
                rotH = imgWidth.toFloat()
                ux = imgHeight - 1f - imgY
                uy = imgX
            }
            180 -> {
                rotW = imgWidth.toFloat()
                rotH = imgHeight.toFloat()
                ux = imgWidth - 1f - imgX
                uy = imgHeight - 1f - imgY
            }
            270 -> {
                rotW = imgHeight.toFloat()
                rotH = imgWidth.toFloat()
                ux = imgY
                uy = imgWidth - 1f - imgX
            }
            else -> {
                rotW = imgWidth.toFloat()
                rotH = imgHeight.toFloat()
                ux = imgX
                uy = imgY
            }
        }

        val scale = max(viewWidth / rotW.coerceAtLeast(1f), viewHeight / rotH.coerceAtLeast(1f))
        val vx = viewWidth / 2f + (ux - rotW / 2f) * scale
        val vy = viewHeight / 2f + (uy - rotH / 2f) * scale
        return vx to vy
    }

    /**
     * Does the reverse trip: takes a spot on the phone screen and figures out
     * where to look inside the raw camera picture for the next video frame.
     */
    fun mapViewportToImage(
        vx: Float,
        vy: Float,
        imgWidth: Int,
        imgHeight: Int,
        rotationDeg: Int,
        viewWidth: Float,
        viewHeight: Float
    ): Pair<Float, Float> {
        val normRot = ((rotationDeg % 360) + 360) % 360
        val rotW = if (normRot == 90 || normRot == 270) imgHeight.toFloat() else imgWidth.toFloat()
        val rotH = if (normRot == 90 || normRot == 270) imgWidth.toFloat() else imgHeight.toFloat()
        val scale = max(viewWidth / rotW.coerceAtLeast(1f), viewHeight / rotH.coerceAtLeast(1f))
            .coerceAtLeast(1e-3f)

        val ux = (vx - viewWidth / 2f) / scale + rotW / 2f
        val uy = (vy - viewHeight / 2f) / scale + rotH / 2f

        return when (normRot) {
            90 -> uy to (imgHeight - 1f - ux)
            180 -> (imgWidth - 1f - ux) to (imgHeight - 1f - uy)
            270 -> (imgWidth - 1f - uy) to ux
            else -> ux to uy
        }
    }

    /**
     * Hunts for the brightest star or planet inside a small circle on a black-and-white
     * brightness map (0 = pitch black, 255 = pure white).
     *
     * It checks the sky background twice so a super-bright Moon or Jupiter doesn't
     * trick the math into thinking the whole night sky is bright. Then it finds the
     * exact weighted center of the dot (even between pixels!).
     */
    fun detectBrightCentroid(
        luma: ByteArray,
        width: Int,
        height: Int,
        searchCenterX: Float,
        searchCenterY: Float,
        searchRadiusPx: Float,
        apertureRadiusPx: Int = 10,
        minContrastDelta: Double = 24.0
    ): CentroidDetection? {
        if (width <= 4 || height <= 4 || luma.size < width * height) return null

        val r = searchRadiusPx.coerceAtLeast(6f)
        val rSq = r * r
        val minX = max(1, (searchCenterX - r).toInt())
        val maxX = min(width - 2, (searchCenterX + r).toInt())
        val minY = max(1, (searchCenterY - r).toInt())
        val maxY = min(height - 2, (searchCenterY + r).toInt())
        if (minX >= maxX || minY >= maxY) return null

        // First pass: skip across pixels quickly to get a rough idea of how dark the sky is
        // and remember the single brightest pixel inside the circle.
        val span = max(maxX - minX, maxY - minY)
        val bgStep = max(1, span / 24)
        var sum1 = 0.0
        var sumSq1 = 0.0
        var count1 = 0
        var peakVal = 0
        var peakX = searchCenterX.roundToInt().coerceIn(minX, maxX)
        var peakY = searchCenterY.roundToInt().coerceIn(minY, maxY)

        for (y in minY..maxY) {
            val dy = y - searchCenterY
            val rowOffset = y * width
            val sampleRow = ((y - minY) % bgStep == 0)
            for (x in minX..maxX) {
                val dx = x - searchCenterX
                if (dx * dx + dy * dy > rSq) continue
                val v = luma[rowOffset + x].toInt() and 0xFF
                if (v > peakVal) {
                    peakVal = v
                    peakX = x
                    peakY = y
                }
                if (sampleRow && ((x - minX) % bgStep == 0)) {
                    sum1 += v
                    sumSq1 += v * v
                    count1++
                }
            }
        }

        if (count1 < 9 || peakVal <= 0) return null
        val coarseMean = sum1 / count1
        val coarseVar = max(0.0, sumSq1 / count1 - coarseMean * coarseMean)
        val coarseStd = sqrt(coarseVar)

        // Second pass: ignore super-bright pixels (like the star itself) so we get
        // the true darkness and graininess of the empty sky around it.
        val clipCeiling = coarseMean + max(18.0, 2.0 * coarseStd)
        var bgSum = 0.0
        var bgSumSq = 0.0
        var bgCount = 0
        for (y in minY..maxY step bgStep) {
            val dy = y - searchCenterY
            val rowOffset = y * width
            for (x in minX..maxX step bgStep) {
                val dx = x - searchCenterX
                if (dx * dx + dy * dy > rSq) continue
                val v = (luma[rowOffset + x].toInt() and 0xFF).toDouble()
                if (v <= clipCeiling) {
                    bgSum += v
                    bgSumSq += v * v
                    bgCount++
                }
            }
        }

        val bgMean = if (bgCount >= 5) bgSum / bgCount else coarseMean
        val bgStd = if (bgCount >= 5) sqrt(max(0.0, bgSumSq / bgCount - bgMean * bgMean)) else coarseStd
        val peakContrast = peakVal - bgMean
        val requiredContrast = max(minContrastDelta, 4.2 * bgStd)
        if (peakContrast < requiredContrast) return null

        // Find the center of brightness around the peak pixel.
        // Think of it like finding the balance point of a glowing puddle.
        val ap = apertureRadiusPx.coerceIn(4, 24)
        val aMinX = max(0, peakX - ap)
        val aMaxX = min(width - 1, peakX + ap)
        val aMinY = max(0, peakY - ap)
        val aMaxY = min(height - 1, peakY + ap)
        val weightFloor = bgMean + max(12.0, peakContrast * 0.35)

        var wSum = 0.0
        var wxSum = 0.0
        var wySum = 0.0
        var area = 0
        for (y in aMinY..aMaxY) {
            val rowOffset = y * width
            for (x in aMinX..aMaxX) {
                val v = (luma[rowOffset + x].toInt() and 0xFF).toDouble()
                if (v >= weightFloor) {
                    val w = v - bgMean
                    wSum += w
                    wxSum += w * x
                    wySum += w * y
                    area++
                }
            }
        }

        if (wSum <= 0.0 || area == 0) return null
        val cx = (wxSum / wSum).toFloat()
        val cy = (wySum / wSum).toFloat()
        val snr = peakContrast / max(3.0, bgStd)
        val confidence = ((snr - 3.5) / 10.0).coerceIn(0.15, 1.0).toFloat()

        return CentroidDetection(
            imgX = cx,
            imgY = cy,
            peakLuma = peakVal,
            bgMean = bgMean,
            bgStdDev = bgStd,
            confidence = confidence,
            areaPx = area
        )
    }
}

/**
 * Pulls just the black-and-white brightness layer out of each camera video frame.
 * Different phones pack camera rows slightly differently, so this handles all of them cleanly.
 */
object OpticalFrameExtractor {
    // Copies brightness bytes (0..255) into a flat array we can reuse to save memory.
    fun copyLumaPlane(imageProxy: ImageProxy, reusableBuffer: ByteArray?): ByteArray {
        val width = imageProxy.width
        val height = imageProxy.height
        val size = width * height
        val out = if (reusableBuffer != null && reusableBuffer.size == size) {
            reusableBuffer
        } else {
            ByteArray(size)
        }
        val plane = imageProxy.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        buffer.rewind()
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(out, 0, size)
        } else {
            val rowData = ByteArray(rowStride)
            for (y in 0 until height) {
                val remaining = buffer.remaining()
                val toRead = min(rowStride, remaining)
                if (toRead <= 0) break
                buffer.get(rowData, 0, toRead)
                val dstOffset = y * width
                var srcIdx = 0
                for (x in 0 until width) {
                    if (srcIdx >= toRead) break
                    out[dstOffset + x] = rowData[srcIdx]
                    srcIdx += pixelStride
                }
            }
        }
        return out
    }
}
