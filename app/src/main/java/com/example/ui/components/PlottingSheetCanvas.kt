package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.navigation.CelestialFixSolution
import com.example.navigation.CelestialFixSolver
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Marine Universal Plotting Sheet visualizing:
 * - Dead Reckoning (DR) origin
 * - Azimuth vectors (Zn) & Marcq St-Hilaire Intercepts (Toward/Away)
 * - Perpendicular Lines of Position (LOPs) for every active sight
 * - Converged Celestial Latitude & Longitude Fix triangle
 * - Phone GPS reference ring (when available)
 */
@Composable
fun PlottingSheetCanvas(
    drLatDeg: Double,
    drLonDeg: Double,
    fix: CelestialFixSolution?,
    phoneLatDeg: Double?,
    phoneLonDeg: Double?,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val drColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lopColor = MaterialTheme.colorScheme.primary
    val azColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val fixColor = MaterialTheme.colorScheme.secondary
    val gpsColor = MaterialTheme.colorScheme.tertiary

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = minOf(size.width, size.height) * 0.43f

        // Compass rose circles & cardinal graticule
        drawCircle(
            color = gridColor,
            radius = radius,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = gridColor.copy(alpha = 0.2f),
            radius = radius * 0.5f,
            center = Offset(cx, cy),
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            )
        )
        // Meridian & parallel grid lines
        drawLine(gridColor, Offset(cx, cy - radius * 1.08f), Offset(cx, cy + radius * 1.08f), 1.dp.toPx())
        drawLine(gridColor, Offset(cx - radius * 1.08f, cy), Offset(cx + radius * 1.08f, cy), 1.dp.toPx())

        val centerLat = fix?.latitudeDeg ?: drLatDeg
        val centerLon = fix?.longitudeDeg ?: drLonDeg
        val cosLat = cos(centerLat * PI / 180.0).coerceAtLeast(0.1)

        // Compute dynamic scale in nautical miles so all LOPs, DR, and GPS fit cleanly
        val reductionsFromCenter = fix?.reductionsAtFix ?: emptyList()
        var maxNm = 15.0
        val drEastNm = (drLonDeg - centerLon) * 60.0 * cosLat
        val drNorthNm = (drLatDeg - centerLat) * 60.0
        maxNm = max(maxNm, max(abs(drEastNm), abs(drNorthNm)) * 1.45)

        if (phoneLatDeg != null && phoneLonDeg != null) {
            val gEast = (phoneLonDeg - centerLon) * 60.0 * cosLat
            val gNorth = (phoneLatDeg - centerLat) * 60.0
            maxNm = max(maxNm, max(abs(gEast), abs(gNorth)) * 1.45)
        }
        for (red in reductionsFromCenter) {
            maxNm = max(maxNm, abs(red.interceptNm) * 1.8)
        }
        val scaleNm = maxNm.coerceIn(10.0, 240.0)
        val pxPerNm = (radius / scaleNm).toFloat()

        fun toPoint(eastNm: Double, northNm: Double): Offset =
            Offset(
                x = (cx + eastNm * pxPerNm).toFloat(),
                y = (cy - northNm * pxPerNm).toFloat()
            )

        // Draw DR reference mark (small circle with cross)
        val drOffset = toPoint(drEastNm, drNorthNm)
        drawCircle(
            color = drColor,
            radius = 5.dp.toPx(),
            center = drOffset,
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Draw LOPs from DR for each active sight
        if (fix != null) {
            for (item in fix.reductionsAtFix) {
                val atDr = CelestialFixSolver.reduceSight(item.sight, centerLat, centerLon)
                val znRad = atDr.trueAzimuthDeg * (PI / 180.0)
                val ux = sin(znRad) // East component
                val uy = cos(znRad) // North component

                // Intercept point along azimuth from center
                val ipEast = ux * atDr.interceptNm
                val ipNorth = uy * atDr.interceptNm
                val ipPt = toPoint(ipEast, ipNorth)

                // Dashed azimuth bearing line
                drawLine(
                    color = azColor,
                    start = Offset(cx, cy),
                    end = ipPt,
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))
                )

                // Perpendicular Line of Position (LOP) passing through Intercept Point
                val px = -uy
                val py = ux
                val lopHalfLen = radius * 0.85f
                val p1 = Offset(ipPt.x - (px * lopHalfLen).toFloat(), ipPt.y + (py * lopHalfLen).toFloat())
                val p2 = Offset(ipPt.x + (px * lopHalfLen).toFloat(), ipPt.y - (py * lopHalfLen).toFloat())
                drawLine(
                    color = lopColor,
                    start = p1,
                    end = p2,
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Converged Celestial Fix triangle at (cx, cy)
            val triR = 9.dp.toPx()
            val triPath = Path().apply {
                moveTo(cx, cy - triR)
                lineTo(cx + triR * 0.88f, cy + triR * 0.65f)
                lineTo(cx - triR * 0.88f, cy + triR * 0.65f)
                close()
            }
            drawPath(
                path = triPath,
                color = fixColor,
                style = Stroke(width = 2.5.dp.toPx())
            )
            drawCircle(
                color = fixColor,
                radius = 2.5.dp.toPx(),
                center = Offset(cx, cy)
            )
        }

        // Draw Phone GPS position diamond if available and within sheet range
        if (phoneLatDeg != null && phoneLonDeg != null) {
            val gEast = (phoneLonDeg - centerLon) * 60.0 * cosLat
            val gNorth = (phoneLatDeg - centerLat) * 60.0
            val gPt = toPoint(gEast, gNorth)
            if (gPt.x in 0f..size.width && gPt.y in 0f..size.height) {
                val r = 6.dp.toPx()
                drawLine(gpsColor, Offset(gPt.x - r, gPt.y), Offset(gPt.x + r, gPt.y), 2.dp.toPx())
                drawLine(gpsColor, Offset(gPt.x, gPt.y - r), Offset(gPt.x, gPt.y + r), 2.dp.toPx())
            }
        }
    }
}
