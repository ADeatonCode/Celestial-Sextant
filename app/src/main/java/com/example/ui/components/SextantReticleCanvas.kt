package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sensors.OpticalLockState
import com.example.ui.SkyOverlayBody
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the see-through aiming lines right on top of the live camera picture:
 * - Level horizon line and degree ladder that tilt with the phone.
 * - Floating labels for stars, planets, Sun, and Moon in their real sky spots.
 * - Off-screen arrows telling you which way to turn to find your selected star.
 * - A green lock-on corner box when Optical Lock is following a bright star dot.
 */
@Composable
fun SextantReticleCanvas(
    dampenedAltDeg: Double,
    azimuthDeg: Double,
    rollDeg: Double,
    isStable: Boolean,
    burstProgress: Float,
    skyBodies: List<SkyOverlayBody>,
    showSkyOverlay: Boolean,
    hideDrawnBodies: Boolean = false,
    zoomRatio: Float,
    cameraVerticalFovDeg: Double = 54.0,
    opticalLock: OpticalLockState = OpticalLockState(),
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val stableColor = MaterialTheme.colorScheme.secondary
    val ringColor = if (isStable) stableColor else primaryColor
    val dangerColor = MaterialTheme.colorScheme.error
    val labelBgColor = MaterialTheme.colorScheme.background.copy(alpha = 0.78f)
    val labelTextColor = MaterialTheme.colorScheme.onBackground
    val textMeasurer = rememberTextMeasurer()

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val minDim = minOf(size.width, size.height)
        val reticleRadius = minDim * 0.24f

        // Figure out how many screen pixels equal 1 degree of sky (updates when you pinch-zoom).
        val effectiveZoom = zoomRatio.coerceIn(1f, 12f)
        val vFovDeg = cameraVerticalFovDeg.toFloat().coerceIn(20f, 110f)
        val pxPerDeg = (size.height / vFovDeg) * effectiveZoom

        // Subtle vignette framing brackets
        val bracketLen = minDim * 0.06f
        val margin = minDim * 0.08f
        val bracketStroke = 2.dp.toPx()
        val bracketAlpha = primaryColor.copy(alpha = 0.45f)

        drawLine(bracketAlpha, Offset(margin, margin), Offset(margin + bracketLen, margin), bracketStroke)
        drawLine(bracketAlpha, Offset(margin, margin), Offset(margin, margin + bracketLen), bracketStroke)
        drawLine(bracketAlpha, Offset(size.width - margin, margin), Offset(size.width - margin - bracketLen, margin), bracketStroke)
        drawLine(bracketAlpha, Offset(size.width - margin, margin), Offset(size.width - margin, margin + bracketLen), bracketStroke)

        // Spin the horizon bar and degree rungs opposite the phone's lean so they stay flat.
        rotate(degrees = (-rollDeg).toFloat(), pivot = Offset(cx, cy)) {
            // Flat 0° horizon line.
            val horizonY = cy + (dampenedAltDeg.toFloat() * pxPerDeg)
            if (horizonY in -size.height * 0.3f..size.height * 1.3f) {
                drawLine(
                    color = stableColor.copy(alpha = 0.85f),
                    start = Offset(cx - minDim * 0.42f, horizonY),
                    end = Offset(cx - reticleRadius * 0.45f, horizonY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = stableColor.copy(alpha = 0.85f),
                    start = Offset(cx + reticleRadius * 0.45f, horizonY),
                    end = Offset(cx + minDim * 0.42f, horizonY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Pitch ladder rungs every 5 degrees around current altitude
            val centerStep = ((dampenedAltDeg / 5.0).toInt()) * 5
            for (deg in (centerStep - 15)..(centerStep + 15) step 5) {
                if (deg == 0 || deg < -10 || deg > 90) continue
                val dy = ((dampenedAltDeg - deg) * pxPerDeg).toFloat()
                val rungY = cy + dy
                if (rungY < cy - minDim * 0.38f || rungY > cy + minDim * 0.38f) continue
                val halfSpan = if (deg % 10 == 0) minDim * 0.14f else minDim * 0.08f
                val alpha = (1f - abs(dy) / (minDim * 0.42f)).coerceIn(0.15f, 0.75f)
                drawLine(
                    color = primaryColor.copy(alpha = alpha),
                    start = Offset(cx - halfSpan, rungY),
                    end = Offset(cx - minDim * 0.03f, rungY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = if (deg < 0) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
                )
                drawLine(
                    color = primaryColor.copy(alpha = alpha),
                    start = Offset(cx + minDim * 0.03f, rungY),
                    end = Offset(cx + halfSpan, rungY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = if (deg < 0) PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
                )
            }

            // Roll level indicator ring
            val rollArcRadius = reticleRadius * 1.18f
            val rollAlert = abs(rollDeg) > 8.0
            drawCircle(
                color = (if (rollAlert) dangerColor else ringColor).copy(alpha = 0.22f),
                radius = rollArcRadius,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
            drawLine(
                color = if (rollAlert) dangerColor else stableColor,
                start = Offset(cx - rollArcRadius - 14.dp.toPx(), cy),
                end = Offset(cx - rollArcRadius + 4.dp.toPx(), cy),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (rollAlert) dangerColor else stableColor,
                start = Offset(cx + rollArcRadius - 4.dp.toPx(), cy),
                end = Offset(cx + rollArcRadius + 14.dp.toPx(), cy),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Draw floating sky labels for visible stars, planets, Sun, and Moon.
        if (showSkyOverlay) {
            val rollRad = (-rollDeg) * (PI / 180.0)
            val cosR = cos(rollRad)
            val sinR = sin(rollRad)
            val cosAlt = cos(dampenedAltDeg.coerceIn(-80.0, 80.0) * (PI / 180.0)).coerceAtLeast(0.18)

            for (body in skyBodies) {
                val dAz = wrapSignedDeg(body.znDeg - azimuthDeg)
                val dAlt = body.apparentAltDeg - dampenedAltDeg

                // Angular offset in camera tangent plane (corrected for cos(alt) convergence near zenith)
                val horizDeg = dAz * cosAlt
                val vertDeg = dAlt

                // Unrotated screen displacement from center crosshair
                val rawDx = (horizDeg * pxPerDeg).toFloat()
                val rawDy = (-vertDeg * pxPerDeg).toFloat()

                // Apply horizon roll rotation around optical center so stars stay locked to real sky
                val screenX = cx + (rawDx * cosR - rawDy * sinR).toFloat()
                val screenY = cy + (rawDx * sinR + rawDy * cosR).toFloat()

                val inFrame = screenX in 24f..(size.width - 24f) &&
                    screenY in 90f..(size.height - 24f) &&
                    abs(dAz) < 85.0

                val bodyColor = if (body.isSelectedTarget) primaryColor else stableColor

                if (inFrame) {
                    val center = Offset(screenX, screenY)

                    // Approximate visual size:
                    // - Sun & Moon: real angular radius = (angularDiameterArcMin / 2 / 60) * pxPerDeg
                    // - Stars & Planets: magnitude-scaled visual size (brighter = larger glowing star)
                    val symbolRadiusPx = if (body.isDisk) {
                        val trueRadiusPx = ((body.angularDiameterArcMin / 2.0) / 60.0 * pxPerDeg).toFloat()
                        trueRadiusPx.coerceIn(11.dp.toPx(), 64.dp.toPx())
                    } else {
                        // Magnitude range ~ -4.5 (Venus) to +2.5 (fainter nav stars) -> 9.5dp down to 3.5dp
                        val magNorm = ((2.5 - body.magnitude) / 7.0).coerceIn(0.0, 1.0)
                        (3.5 + magNorm * 6.5).dp.toPx()
                    }

                    if (!hideDrawnBodies) {
                        if (body.isDisk) {
                            // Draw true-scale approximate disk outline for Sun / Moon
                            drawCircle(
                                color = bodyColor.copy(alpha = 0.16f),
                                radius = symbolRadiusPx,
                                center = center
                            )
                            drawCircle(
                                color = bodyColor,
                                radius = symbolRadiusPx,
                                center = center,
                                style = Stroke(
                                    width = if (body.isSelectedTarget) 2.2.dp.toPx() else 1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f))
                                )
                            )
                            // Center dot for exact limb/center alignment before calibration
                            drawCircle(color = bodyColor, radius = 2.dp.toPx(), center = center)
                        } else {
                            // Hollow star-finder ring + outer hairline ticks before calibration
                            val ringR = (symbolRadiusPx * 1.15f).coerceIn(5.dp.toPx(), 12.dp.toPx())
                            val outerTick = ringR + 4.dp.toPx()
                            drawCircle(
                                color = bodyColor.copy(alpha = 0.78f),
                                radius = ringR,
                                center = center,
                                style = Stroke(width = 1.dp.toPx())
                            )
                            drawLine(bodyColor.copy(alpha = 0.7f), Offset(screenX - outerTick, screenY), Offset(screenX - ringR, screenY), 1f)
                            drawLine(bodyColor.copy(alpha = 0.7f), Offset(screenX + ringR, screenY), Offset(screenX + outerTick, screenY), 1f)
                            drawLine(bodyColor.copy(alpha = 0.7f), Offset(screenX, screenY - outerTick), Offset(screenX, screenY - ringR), 1f)
                            drawLine(bodyColor.copy(alpha = 0.7f), Offset(screenX, screenY + ringR), Offset(screenX, screenY + outerTick), 1f)
                        }

                        // Target verification bracket when this is the selected sighting body
                        if (body.isSelectedTarget) {
                            val boxR = (symbolRadiusPx + 8.dp.toPx()).coerceAtLeast(16.dp.toPx())
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.9f),
                                radius = boxR,
                                center = center,
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                        }
                    }

                    // Keyed Name + Approximate Size/Magnitude Pill Label (always positioned cleanly beside the real body)
                    val sizeCaption = if (body.isDisk) {
                        String.format(Locale.US, "Ø %.1f'", body.angularDiameterArcMin)
                    } else {
                        String.format(Locale.US, "m%+.1f", body.magnitude)
                    }
                    val labelString = "${body.displayName}  $sizeCaption"
                    val textResult = textMeasurer.measure(
                        text = labelString,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = if (body.isSelectedTarget) 11.sp else 10.sp,
                            fontWeight = if (body.isSelectedTarget) FontWeight.Bold else FontWeight.Medium,
                            color = if (body.isSelectedTarget) primaryColor else labelTextColor
                        )
                    )
                    val padH = 6.dp.toPx()
                    val padV = 3.dp.toPx()
                    val pillW = textResult.size.width + padH * 2
                    val pillH = textResult.size.height + padV * 2
                    val labelOffsetPx = if (hideDrawnBodies) {
                        if (body.isDisk) symbolRadiusPx + 8.dp.toPx() else 12.dp.toPx()
                    } else {
                        symbolRadiusPx + 8.dp.toPx()
                    }
                    val labelX = (screenX + labelOffsetPx)
                        .coerceIn(10f, (size.width - pillW - 10f).coerceAtLeast(10f))
                    val labelY = (screenY - pillH / 2f)
                        .coerceIn(76f, (size.height - pillH - 10f).coerceAtLeast(76f))

                    drawRoundRect(
                        color = labelBgColor,
                        topLeft = Offset(labelX, labelY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                    drawRoundRect(
                        color = bodyColor.copy(alpha = if (body.isSelectedTarget) 0.85f else 0.45f),
                        topLeft = Offset(labelX, labelY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = textResult,
                        topLeft = Offset(labelX + padH, labelY + padV)
                    )
                } else if (body.isSelectedTarget) {
                    // Target star is outside the camera view: draw an arrow showing which way to turn.
                    val angleRad = atan2(
                        (rawDx * sinR + rawDy * cosR),
                        (rawDx * cosR - rawDy * sinR)
                    )
                    val edgeRadius = minDim * 0.37f
                    val arrowX = (cx + cos(angleRad).toFloat() * edgeRadius).coerceIn(36f, size.width - 36f)
                    val arrowY = (cy + sin(angleRad).toFloat() * edgeRadius).coerceIn(105f, size.height - 46f)

                    val angularSep = sqrt(horizDeg * horizDeg + vertDeg * vertDeg)
                    val guideText = "${body.displayName} ${String.format(Locale.US, "%.0f°", angularSep)}"
                    val guideLayout = textMeasurer.measure(
                        text = guideText,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                    )

                    // Draw pointer triangle oriented toward off-screen target
                    rotate(degrees = (angleRad * 180.0 / PI).toFloat(), pivot = Offset(arrowX, arrowY)) {
                        val tri = Path().apply {
                            moveTo(arrowX + 10.dp.toPx(), arrowY)
                            lineTo(arrowX - 6.dp.toPx(), arrowY - 7.dp.toPx())
                            lineTo(arrowX - 6.dp.toPx(), arrowY + 7.dp.toPx())
                            close()
                        }
                        drawPath(tri, color = primaryColor)
                    }

                    val padH = 6.dp.toPx()
                    val padV = 3.dp.toPx()
                    val pillW = guideLayout.size.width + padH * 2
                    val pillH = guideLayout.size.height + padV * 2
                    val lx = (arrowX - pillW / 2f).coerceIn(10f, (size.width - pillW - 10f).coerceAtLeast(10f))
                    val ly = (arrowY + 12.dp.toPx()).coerceIn(90f, (size.height - pillH - 10f).coerceAtLeast(90f))

                    drawRoundRect(
                        color = labelBgColor,
                        topLeft = Offset(lx, ly),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                    drawRoundRect(
                        color = primaryColor.copy(alpha = 0.8f),
                        topLeft = Offset(lx, ly),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = guideLayout,
                        topLeft = Offset(lx + padH, ly + padV)
                    )
                }
            }
        }

        // Fixed center aiming circle (stays locked to the middle of the camera lens).
        drawCircle(
            color = ringColor.copy(alpha = 0.9f),
            radius = reticleRadius,
            center = Offset(cx, cy),
            style = Stroke(width = if (isStable) 2.2.dp.toPx() else 1.5.dp.toPx())
        )

        // Filling progress ring while taking a steady multi-sample sight.
        if (burstProgress > 0f) {
            drawArc(
                color = stableColor,
                startAngle = -90f,
                sweepAngle = 360f * burstProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(cx - reticleRadius * 1.09f, cy - reticleRadius * 1.09f),
                size = Size(reticleRadius * 2.18f, reticleRadius * 2.18f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Super-thin see-through crosshair lines so tiny faint stars don't get hidden.
        val hairlineColor = ringColor.copy(alpha = 0.26f)
        drawLine(
            color = hairlineColor,
            start = Offset(0f, cy),
            end = Offset(size.width, cy),
            strokeWidth = 1f
        )
        drawLine(
            color = hairlineColor,
            start = Offset(cx, 0f),
            end = Offset(cx, size.height),
            strokeWidth = 1f
        )

        // Draw the Optical Lock tracking box around the bright dot we locked onto.
        if (opticalLock.enabled) {
            if (opticalLock.isLocked) {
                val tx = (opticalLock.screenNormX * size.width).coerceIn(16f, size.width - 16f)
                val ty = (opticalLock.screenNormY * size.height).coerceIn(16f, size.height - 16f)
                val lockColor = if (opticalLock.frameRejectedFastMotion) dangerColor else stableColor
                val half = 18.dp.toPx()
                val arm = 6.dp.toPx()
                val sw = 2.dp.toPx()

                // Faint tether showing real-time pixel offset being compensated from optical axis
                drawLine(
                    color = lockColor.copy(alpha = 0.55f),
                    start = Offset(cx, cy),
                    end = Offset(tx, ty),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))
                )
                // Four corner brackets around tracked star/planet
                drawLine(lockColor, Offset(tx - half, ty - half), Offset(tx - half + arm, ty - half), sw)
                drawLine(lockColor, Offset(tx - half, ty - half), Offset(tx - half, ty - half + arm), sw)
                drawLine(lockColor, Offset(tx + half, ty - half), Offset(tx + half - arm, ty - half), sw)
                drawLine(lockColor, Offset(tx + half, ty - half), Offset(tx + half, ty - half + arm), sw)
                drawLine(lockColor, Offset(tx - half, ty + half), Offset(tx - half + arm, ty + half), sw)
                drawLine(lockColor, Offset(tx - half, ty + half), Offset(tx - half, ty + half - arm), sw)
                drawLine(lockColor, Offset(tx + half, ty + half), Offset(tx + half - arm, ty + half), sw)
                drawLine(lockColor, Offset(tx + half, ty + half), Offset(tx + half, ty + half - arm), sw)

                val tagText = if (opticalLock.frameRejectedFastMotion) {
                    "FAST"
                } else {
                    String.format(Locale.US, "LOCK Δ%+.2f°", opticalLock.deltaAltDeg)
                }
                val lockLayout = textMeasurer.measure(
                    text = tagText,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = lockColor
                    )
                )
                val padH = 5.dp.toPx()
                val padV = 2.dp.toPx()
                val pw = lockLayout.size.width + padH * 2f
                val ph = lockLayout.size.height + padV * 2f
                val lx = (tx - pw / 2f).coerceIn(8f, (size.width - pw - 8f).coerceAtLeast(8f))
                val ly = (ty - half - ph - 4.dp.toPx()).coerceAtLeast(72f)
                drawRoundRect(
                    color = labelBgColor,
                    topLeft = Offset(lx, ly),
                    size = Size(pw, ph),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawText(lockLayout, topLeft = Offset(lx + padH, ly + padV))
            } else {
                // Searching ring pulse indicator right inside the crosshair
                drawCircle(
                    color = primaryColor.copy(alpha = 0.55f),
                    radius = reticleRadius * 0.62f,
                    center = Offset(cx, cy),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                )
            }
        }
    }
}

// Keeps compass angle differences neatly between -180° and +180°.
private fun wrapSignedDeg(delta: Double): Double {
    var d = delta % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return d
}

/**
 * Small live wiggle graph comparing bouncy raw gravity tilt (red line)
 * against the calm, smoothed sextant reading (teal line).
 */
@Composable
fun DampingWaveformCanvas(
    rawHistory: List<Float>,
    dampedHistory: List<Float>,
    modifier: Modifier = Modifier
) {
    val rawColor = MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
    val dampedColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        val midY = size.height / 2f
        drawLine(
            color = gridColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
        )

        if (rawHistory.size < 2 || dampedHistory.size < 2) return@Canvas

        val centerVal = dampedHistory.last()
        val spanDeg = 3.0f

        fun buildPath(values: List<Float>): Path {
            val path = Path()
            val stepX = size.width / (values.size - 1).coerceAtLeast(1)
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                val norm = ((v - centerVal) / spanDeg).coerceIn(-0.48f, 0.48f)
                val y = midY - norm * size.height
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }

        drawPath(
            path = buildPath(rawHistory),
            color = rawColor,
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = buildPath(dampedHistory),
            color = dampedColor,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
