package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.navigation.CelestialFixSolution
import com.example.navigation.CelestialFixSolver
import com.example.ui.theme.lopColorForIndex
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private fun deltaLonDeg(lonDeg: Double, refLonDeg: Double): Double {
    var d = (lonDeg - refLonDeg) % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return d
}

private fun pickNiceRangeRingNm(requiredNm: Double): Double {
    val steps = listOf(5.0, 10.0, 15.0, 20.0, 30.0, 40.0, 50.0, 75.0, 100.0, 150.0, 200.0, 300.0, 500.0, 1000.0)
    return steps.firstOrNull { it >= requiredNm } ?: requiredNm.coerceAtMost(1500.0)
}

/**
 * Draws a nautical perpendicular arrow extending from [start] along unit vector ([dirX], [dirY])
 * by [lengthPx], showing the true azimuth direction (Zn, toward the celestial body) off an LOP.
 */
private fun DrawScope.drawPerpendicularBodyArrow(
    start: Offset,
    dirX: Float,
    dirY: Float,
    lengthPx: Float,
    color: Color
) {
    val tip = Offset(start.x + dirX * lengthPx, start.y + dirY * lengthPx)
    val headLen = 4.5.dp.toPx()
    val halfWidth = 2.2.dp.toPx()
    val base = Offset(tip.x - dirX * headLen, tip.y - dirY * headLen)
    val perpX = -dirY
    val perpY = dirX

    // Small dot right where the perpendicular arrow meets the LOP
    drawCircle(
        color = color,
        radius = 1.6.dp.toPx(),
        center = start
    )
    // Compact shaft
    drawLine(
        color = color,
        start = start,
        end = tip,
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round
    )
    // Crisp compact V-arrowhead pointing toward the body (Zn)
    drawLine(
        color = color,
        start = tip,
        end = Offset(base.x + perpX * halfWidth, base.y + perpY * halfWidth),
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = tip,
        end = Offset(base.x - perpX * halfWidth, base.y - perpY * halfWidth),
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round
    )
}

/**
 * Marine Universal Plotting Sheet centered on the Assumed Position (AP / DR):
 * - Assumed Position (LAT_A, LON_A) pinned at the center of the compass rose
 * - Dashed intercept step from AP toward (+) or away (−) from each body to its Intercept Point
 * - Distinct color-coded Lines of Position (LOPs) with body labels breaking the line
 * - Perpendicular nautical arrows sticking off each LOP pointing along Zn (toward the body)
 * - Converged Celestial Fix triangle (LAT_I, LON_I) plotted at its offset away from AP
 * - Vessel True Course (TC) track arrow entering the Fix when Running Fix is active
 * - Phone GPS reference cross plotted relative to AP (when in sheet range)
 */
@Composable
fun PlottingSheetCanvas(
    drLatDeg: Double,
    drLonDeg: Double,
    fix: CelestialFixSolution?,
    phoneLatDeg: Double?,
    phoneLonDeg: Double?,
    nightVisionRed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
    val drColor = MaterialTheme.colorScheme.onSurfaceVariant
    val fixColor = MaterialTheme.colorScheme.secondary
    val gpsColor = MaterialTheme.colorScheme.tertiary

    val textMeasurer = rememberTextMeasurer()
    val cardinalStyle = MaterialTheme.typography.labelSmall.copy(
        color = labelColor,
        fontSize = 10.sp
    )
    val scaleLabelStyle = MaterialTheme.typography.labelSmall.copy(
        color = labelColor.copy(alpha = 0.75f),
        fontSize = 9.sp
    )

    // Reduce every active sight directly from AP (LAT_A, LON_A) so intercepts step outward
    // from the center compass rose just like Farley's Universal Plotting Sheet.
    val apReductions = remember(drLatDeg, drLonDeg, fix) {
        fix?.reductionsAtFix?.map { item ->
            CelestialFixSolver.reduceSight(
                sight = item.sight,
                assumedLatDeg = drLatDeg,
                assumedLonDeg = drLonDeg,
                runningFix = fix.isRunningFix,
                speedKnots = fix.speedKnots,
                trueCourseDeg = fix.trueCourseDeg,
                fixTimeEpochMs = fix.fixTimeEpochMs
            )
        } ?: emptyList()
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = minOf(size.width, size.height) * 0.40f

        // Compass rose circles & cardinal graticule centered on AP
        drawCircle(
            color = gridColor,
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = gridColor.copy(alpha = 0.24f),
            radius = radius * 0.5f,
            center = Offset(cx, cy),
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            )
        )

        // Subtle compass rose degree ticks around the outer ring (every 10°, longer every 30°)
        for (deg in 0 until 360 step 10) {
            val rad = deg * (PI / 180.0)
            val isMajor = deg % 30 == 0
            val tickLen = if (isMajor) 6.dp.toPx() else 3.dp.toPx()
            val sinR = sin(rad).toFloat()
            val cosR = cos(rad).toFloat()
            drawLine(
                color = if (isMajor) gridColor.copy(alpha = 0.55f) else gridColor.copy(alpha = 0.30f),
                start = Offset(cx + sinR * (radius - tickLen), cy - cosR * (radius - tickLen)),
                end = Offset(cx + sinR * radius, cy - cosR * radius),
                strokeWidth = 1.dp.toPx()
            )
        }

        // Meridian & parallel grid lines intersecting at AP (center)
        drawLine(gridColor, Offset(cx, cy - radius), Offset(cx, cy + radius), 1.dp.toPx())
        drawLine(gridColor, Offset(cx - radius, cy), Offset(cx + radius, cy), 1.dp.toPx())

        // Cardinal labels N / E / S / W outside the compass rose
        val labelGap = 4.dp.toPx()
        val nLayout = textMeasurer.measure("N", cardinalStyle)
        drawText(
            nLayout,
            topLeft = Offset(cx - nLayout.size.width / 2f, cy - radius - nLayout.size.height - labelGap)
        )
        val sLayout = textMeasurer.measure("S", cardinalStyle)
        drawText(
            sLayout,
            topLeft = Offset(cx - sLayout.size.width / 2f, cy + radius + labelGap)
        )
        val eLayout = textMeasurer.measure("E", cardinalStyle)
        drawText(
            eLayout,
            topLeft = Offset(cx + radius + labelGap, cy - eLayout.size.height / 2f)
        )
        val wLayout = textMeasurer.measure("W", cardinalStyle)
        drawText(
            wLayout,
            topLeft = Offset(cx - radius - wLayout.size.width - labelGap, cy - wLayout.size.height / 2f)
        )

        // AP is always at the center of the compass rose
        val cosLat = cos(drLatDeg * PI / 180.0).coerceAtLeast(0.1)

        val fixEastNm = fix?.let { deltaLonDeg(it.longitudeDeg, drLonDeg) * 60.0 * cosLat }
        val fixNorthNm = fix?.let { (it.latitudeDeg - drLatDeg) * 60.0 }
        val fixDistNm = if (fixEastNm != null && fixNorthNm != null) {
            hypot(fixEastNm, fixNorthNm)
        } else {
            0.0
        }

        // Compute dynamic scale in nautical miles so the Fix and LOPs from AP sit clearly inside the rose
        var requiredNm = 5.0
        if (fixDistNm > 0.0) {
            requiredNm = max(requiredNm, fixDistNm * 1.32)
        }
        val interceptCap = max(fixDistNm * 2.2, 60.0)
        for (red in apReductions) {
            val clampedIntercept = abs(red.effectiveInterceptNm).coerceAtMost(interceptCap)
            requiredNm = max(requiredNm, clampedIntercept * 1.25)
        }

        val gpsEastNm = phoneLonDeg?.let { deltaLonDeg(it, drLonDeg) * 60.0 * cosLat }
        val gpsNorthNm = phoneLatDeg?.let { (it - drLatDeg) * 60.0 }
        if (gpsEastNm != null && gpsNorthNm != null) {
            val gpsDistNm = hypot(gpsEastNm, gpsNorthNm)
            // Include nearby Phone GPS in auto-scale, but don't blow out scale for distant worked examples
            if (gpsDistNm <= max(60.0, requiredNm * 2.0)) {
                requiredNm = max(requiredNm, gpsDistNm * 1.25)
            }
        }

        val scaleNm = pickNiceRangeRingNm(requiredNm)
        val pxPerNm = (radius / scaleNm).toFloat()

        // Range ring scale readout (outer compass rose radius in nm)
        val ringText = "${scaleNm.toInt()} nm"
        val ringLayout = textMeasurer.measure(ringText, scaleLabelStyle)
        drawText(
            ringLayout,
            topLeft = Offset(
                x = cx + radius * 0.72f + 2.dp.toPx(),
                y = cy - radius * 0.72f - ringLayout.size.height
            )
        )

        fun toPoint(eastNm: Double, northNm: Double): Offset =
            Offset(
                x = (cx + eastNm * pxPerNm).toFloat(),
                y = (cy - northNm * pxPerNm).toFloat()
            )

        data class LopEndArrows(
            val color: Color,
            val end1: Offset,
            val end2: Offset,
            val znDirX: Float,
            val znDirY: Float
        )
        val pendingEndArrows = mutableListOf<LopEndArrows>()

        // Draw LOPs & dashed AP-to-Intercept vectors, clipped cleanly to canvas bounds
        clipRect {
            if (fix != null) {
                val lopClipRadius = radius * 0.88f

                apReductions.forEachIndexed { idx, red ->
                    val lineColor = lopColorForIndex(idx, nightVisionRed)
                    val azLineColor = lineColor.copy(alpha = 0.45f)

                    val znRad = red.trueAzimuthDeg * (PI / 180.0)
                    val ux = sin(znRad) // East component (Toward body, Zn)
                    val uy = cos(znRad) // North component (Toward body, Zn)
                    val znDirX = ux.toFloat()
                    val znDirY = (-uy).toFloat() // Screen Y is down

                    // Intercept point stepped off from AP along Zn (+ Toward) or Zn+180° (− Away)
                    val ipEast = ux * red.effectiveInterceptNm
                    val ipNorth = uy * red.effectiveInterceptNm
                    val ipPt = toPoint(ipEast, ipNorth)

                    // Subtle dashed intercept vector from AP (center) to Intercept Point
                    drawLine(
                        color = azLineColor,
                        start = Offset(cx, cy),
                        end = ipPt,
                        strokeWidth = 1.1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
                    )

                    // Crisp dot at the Intercept Point where AP's step meets the LOP
                    drawCircle(
                        color = lineColor,
                        radius = 2.3.dp.toPx(),
                        center = ipPt
                    )

                    // Unit tangent direction along the perpendicular LOP in screen coordinates
                    val tx = (-uy).toFloat()
                    val ty = (-ux).toFloat()

                    // Clip LOP chord cleanly to the compass rose circle
                    val dx0 = ipPt.x - cx
                    val dy0 = ipPt.y - cy
                    val b = 2f * (dx0 * tx + dy0 * ty)
                    val c = dx0 * dx0 + dy0 * dy0 - lopClipRadius * lopClipRadius
                    val disc = b * b - 4f * c

                    val p1: Offset
                    val p2: Offset
                    if (disc > 64f) {
                        val sqrtDisc = sqrt(disc)
                        val t1 = (-b - sqrtDisc) / 2f
                        val t2 = (-b + sqrtDisc) / 2f
                        p1 = Offset(ipPt.x + t1 * tx, ipPt.y + t1 * ty)
                        p2 = Offset(ipPt.x + t2 * tx, ipPt.y + t2 * ty)
                    } else {
                        val halfLen = radius * 0.55f
                        p1 = Offset(ipPt.x - tx * halfLen, ipPt.y - ty * halfLen)
                        p2 = Offset(ipPt.x + tx * halfLen, ipPt.y + ty * halfLen)
                    }

                    // Clean straight Line of Position (LOP) without end arrowheads
                    drawLine(
                        color = lineColor,
                        start = p1,
                        end = p2,
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    pendingEndArrows.add(
                        LopEndArrows(
                            color = lineColor,
                            end1 = p1,
                            end2 = p2,
                            znDirX = znDirX,
                            znDirY = znDirY
                        )
                    )
                }

                // If Running Fix is active, draw vessel True Course (TC) track arrow entering the Fix
                if (fix.isRunningFix && fix.speedKnots > 0.0 && fixEastNm != null && fixNorthNm != null) {
                    val fixPt = toPoint(fixEastNm, fixNorthNm)
                    val tcRad = fix.trueCourseDeg * (PI / 180.0)
                    val courseUx = sin(tcRad).toFloat()
                    val courseUy = -cos(tcRad).toFloat() // Screen Y is down
                    val trackLen = radius * 0.45f
                    val startPt = Offset(fixPt.x - courseUx * trackLen, fixPt.y - courseUy * trackLen)
                    val endPt = Offset(fixPt.x + courseUx * (trackLen * 0.35f), fixPt.y + courseUy * (trackLen * 0.35f))
                    drawLine(
                        color = fixColor.copy(alpha = 0.55f),
                        start = startPt,
                        end = endPt,
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)),
                        cap = StrokeCap.Round
                    )
                    val headLen = 8.dp.toPx()
                    val leftAngle = tcRad + PI * 0.78
                    val rightAngle = tcRad - PI * 0.78
                    drawLine(
                        color = fixColor.copy(alpha = 0.8f),
                        start = endPt,
                        end = Offset(
                            endPt.x + (sin(leftAngle) * headLen).toFloat(),
                            endPt.y - (cos(leftAngle) * headLen).toFloat()
                        ),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = fixColor.copy(alpha = 0.8f),
                        start = endPt,
                        end = Offset(
                            endPt.x + (sin(rightAngle) * headLen).toFloat(),
                            endPt.y - (cos(rightAngle) * headLen).toFloat()
                        ),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Draw AP (Assumed Position) circle right at the center of the compass rose (cx, cy)
        drawCircle(
            color = drColor,
            radius = 5.5.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawCircle(
            color = drColor,
            radius = 1.8.dp.toPx(),
            center = Offset(cx, cy)
        )

        // Draw Converged Celestial Fix triangle offset from AP at (fixEastNm, fixNorthNm)
        if (fixEastNm != null && fixNorthNm != null) {
            val fixPt = toPoint(fixEastNm, fixNorthNm)
            val triR = 8.5.dp.toPx()
            val triPath = Path().apply {
                moveTo(fixPt.x, fixPt.y - triR)
                lineTo(fixPt.x + triR * 0.88f, fixPt.y + triR * 0.65f)
                lineTo(fixPt.x - triR * 0.88f, fixPt.y + triR * 0.65f)
                close()
            }
            drawPath(
                path = triPath,
                color = fixColor,
                style = Stroke(width = 2.4.dp.toPx())
            )
            drawCircle(
                color = fixColor,
                radius = 2.3.dp.toPx(),
                center = fixPt
            )
        }

        // Draw Phone GPS position cross relative to AP if within plotting sheet bounds
        if (gpsEastNm != null && gpsNorthNm != null) {
            val gPt = toPoint(gpsEastNm, gpsNorthNm)
            if (gPt.x in 4f..(size.width - 4f) && gPt.y in 4f..(size.height - 4f)) {
                val r = 6.dp.toPx()
                drawLine(gpsColor, Offset(gPt.x - r, gPt.y), Offset(gPt.x + r, gPt.y), 2.dp.toPx())
                drawLine(gpsColor, Offset(gPt.x, gPt.y - r), Offset(gPt.x, gPt.y + r), 2.dp.toPx())
            }
        }

        // Draw perpendicular Zn (toward-body) arrows connected to BOTH ends of every LOP
        val arrowLen = 12.dp.toPx()
        for (arrows in pendingEndArrows) {
            drawPerpendicularBodyArrow(
                start = arrows.end1,
                dirX = arrows.znDirX,
                dirY = arrows.znDirY,
                lengthPx = arrowLen,
                color = arrows.color
            )
            drawPerpendicularBodyArrow(
                start = arrows.end2,
                dirX = arrows.znDirX,
                dirY = arrows.znDirY,
                lengthPx = arrowLen,
                color = arrows.color
            )
        }
    }
}
