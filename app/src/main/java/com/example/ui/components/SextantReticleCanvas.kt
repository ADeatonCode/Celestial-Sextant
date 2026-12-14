package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Optical Sextant Horizon & Pitch Ladder Reticle drawn over the live CameraX preview.
 * Rotates smoothly with damped Roll and shifts horizon reference with damped Pitch.
 */
@Composable
fun SextantReticleCanvas(
    dampenedAltDeg: Double,
    rollDeg: Double,
    isStable: Boolean,
    burstProgress: Float,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val stableColor = MaterialTheme.colorScheme.secondary
    val ringColor = if (isStable) stableColor else primaryColor
    val dangerColor = MaterialTheme.colorScheme.error

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val minDim = minOf(size.width, size.height)
        val reticleRadius = minDim * 0.24f
        val pxPerDeg = size.height / 54f // Approximate vertical camera FOV (~54°)

        // Subtle vignette framing brackets
        val bracketLen = minDim * 0.06f
        val margin = minDim * 0.08f
        val bracketStroke = 2.dp.toPx()
        val bracketAlpha = primaryColor.copy(alpha = 0.45f)

        // Top-left bracket
        drawLine(bracketAlpha, Offset(margin, margin), Offset(margin + bracketLen, margin), bracketStroke)
        drawLine(bracketAlpha, Offset(margin, margin), Offset(margin, margin + bracketLen), bracketStroke)
        // Top-right bracket
        drawLine(bracketAlpha, Offset(size.width - margin, margin), Offset(size.width - margin - bracketLen, margin), bracketStroke)
        drawLine(bracketAlpha, Offset(size.width - margin, margin), Offset(size.width - margin, margin + bracketLen), bracketStroke)

        // Rotated horizon & pitch ladder aligned to damped roll
        rotate(degrees = (-rollDeg).toFloat(), pivot = Offset(cx, cy)) {
            // Artificial horizon line at 0° altitude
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

            // Pitch ladder rungs every 5 degrees around current damped altitude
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

            // Roll level indicator ticks around outer optical ring
            val rollArcRadius = reticleRadius * 1.18f
            val rollAlert = abs(rollDeg) > 8.0
            drawCircle(
                color = (if (rollAlert) dangerColor else ringColor).copy(alpha = 0.22f),
                radius = rollArcRadius,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
            // Left and right wing horizon reference bars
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

        // Fixed central optical sextant sight ring (camera optical axis)
        drawCircle(
            color = ringColor.copy(alpha = 0.9f),
            radius = reticleRadius,
            center = Offset(cx, cy),
            style = Stroke(width = if (isStable) 2.2.dp.toPx() else 1.5.dp.toPx())
        )

        // Burst averaging progress arc when shooting sight
        if (burstProgress > 0f) {
            drawArc(
                color = stableColor,
                startAngle = -90f,
                sweepAngle = 360f * burstProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(cx - reticleRadius * 1.09f, cy - reticleRadius * 1.09f),
                size = androidx.compose.ui.geometry.Size(reticleRadius * 2.18f, reticleRadius * 2.18f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Precision inner sighting crosshairs with central celestial body gap
        val gap = 10.dp.toPx()
        val arm = reticleRadius * 0.72f
        val crosshairStroke = 1.5.dp.toPx()
        drawLine(ringColor, Offset(cx - arm, cy), Offset(cx - gap, cy), crosshairStroke)
        drawLine(ringColor, Offset(cx + gap, cy), Offset(cx + arm, cy), crosshairStroke)
        drawLine(ringColor, Offset(cx, cy - arm), Offset(cx, cy - gap), crosshairStroke)
        drawLine(ringColor, Offset(cx, cy + gap), Offset(cx, cy + arm), crosshairStroke)

        // Center aiming dot
        drawCircle(
            color = ringColor,
            radius = 2.5.dp.toPx(),
            center = Offset(cx, cy)
        )
    }
}

/**
 * Live oscilloscope comparing Raw Accelerometer pitch (jittery coral trace) against
 * Gyro+Accel Sensor-Fusion Dampened pitch (smooth teal trace).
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
        val spanDeg = 3.0f // +/- 1.5° full scale so small tremor dampening is clearly visible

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
