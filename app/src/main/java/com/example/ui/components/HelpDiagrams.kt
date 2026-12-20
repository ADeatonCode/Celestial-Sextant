package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Draws a little numbered circle badge (like 1, 2, 3) on a help picture.
private fun DrawScope.drawBadge(
    textMeasurer: TextMeasurer,
    number: String,
    center: Offset,
    bgColor: Color,
    textColor: Color
) {
    val radius = 10.dp.toPx()
    drawCircle(color = bgColor, radius = radius, center = center)
    val style = TextStyle(
        color = textColor,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold
    )
    val layout = textMeasurer.measure(number, style)
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f)
    )
}

// Draws a tiny text label while keeping it safely inside the picture borders.
private fun DrawScope.drawTag(
    textMeasurer: TextMeasurer,
    text: String,
    topLeft: Offset,
    color: Color,
    fontSizeSp: Float = 10.5f,
    bold: Boolean = false
) {
    val style = TextStyle(
        color = color,
        fontSize = fontSizeSp.sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    )
    val layout = textMeasurer.measure(text, style)
    val clampedX = topLeft.x.coerceIn(4f, (size.width - layout.size.width - 4f).coerceAtLeast(4f))
    val clampedY = topLeft.y.coerceIn(2f, (size.height - layout.size.height - 2f).coerceAtLeast(2f))
    drawText(textLayoutResult = layout, topLeft = Offset(clampedX, clampedY))
}

// Draws a small triangle arrowhead pointing in the direction of angleRad.
private fun DrawScope.drawArrowHead(
    tip: Offset,
    angleRad: Double,
    color: Color,
    lengthPx: Float = 9.dp.toPx()
) {
    val spread = 0.45
    val p1 = Offset(
        tip.x - (lengthPx * cos(angleRad - spread)).toFloat(),
        tip.y - (lengthPx * sin(angleRad - spread)).toFloat()
    )
    val p2 = Offset(
        tip.x - (lengthPx * cos(angleRad + spread)).toFloat(),
        tip.y - (lengthPx * sin(angleRad + spread)).toFloat()
    )
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(path, color = color)
}

// Wraps every help diagram in a nice rounded box with a caption underneath.
@Composable
private fun DiagramFrame(
    caption: String,
    contentDescriptionText: String,
    heightDp: Int = 210,
    onDraw: DrawScope.(TextMeasurer) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val bgTop = MaterialTheme.colorScheme.background
    val bgBottom = MaterialTheme.colorScheme.surfaceVariant
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp.dp)
                .semantics { contentDescription = contentDescriptionText }
        ) {
            onDraw(textMeasurer)
        }
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                .padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

/**
 * Picture 1: Shows what all the lines, numbers, and icons on the camera screen mean.
 */
@Composable
fun ViewfinderHudDiagram() {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val error = MaterialTheme.colorScheme.error

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DiagramFrame(
            caption = "Diagram 1 — Optical Viewfinder Reticle, AR Star Marker, and Swell-Damping Waveform",
            contentDescriptionText = "Diagram of the sextant viewfinder showing top telemetry HUD, horizon bar, target crosshair, AR star marker, and swell damping waveform",
            heightDp = 220
        ) { tm ->
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.56f

            // Subtle sky grid
            val gridColor = outline.copy(alpha = 0.28f)
            for (i in 1..3) {
                val y = h * (0.28f + i * 0.18f)
                drawLine(gridColor, Offset(12f, y), Offset(w - 12f, y), strokeWidth = 1f)
            }

            // (1) Top telemetry strip mockup
            val stripPad = 12.dp.toPx()
            val stripH = 34.dp.toPx()
            drawRoundRect(
                color = outline.copy(alpha = 0.35f),
                topLeft = Offset(stripPad, 8.dp.toPx()),
                size = Size(w - stripPad * 2f, stripH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())
            )
            drawTag(tm, "Hs 34°14.2'", Offset(stripPad + 10f, 13.dp.toPx()), onSurface, 9.5f, true)
            drawTag(tm, "Ho 34°12.8'", Offset(w * 0.31f, 13.dp.toPx()), primary, 9.5f, true)
            drawTag(tm, "AZ 218.4°", Offset(w * 0.56f, 13.dp.toPx()), secondary, 9.5f, true)
            drawTag(tm, "σ 0.4'", Offset(w * 0.78f, 13.dp.toPx()), secondary, 9.5f, true)
            drawBadge(tm, "1", Offset(w - stripPad - 12.dp.toPx(), 10.dp.toPx()), primary, onPrimary)

            // (2) Artificial horizon line & roll tick marks
            val horizY = cy + 16.dp.toPx()
            drawLine(
                color = secondary.copy(alpha = 0.8f),
                start = Offset(w * 0.12f, horizY),
                end = Offset(cx - 34.dp.toPx(), horizY),
                strokeWidth = 2.dp.toPx()
            )
            drawLine(
                color = secondary.copy(alpha = 0.8f),
                start = Offset(cx + 34.dp.toPx(), horizY),
                end = Offset(w * 0.88f, horizY),
                strokeWidth = 2.dp.toPx()
            )
            drawTag(tm, "HORIZON 0°", Offset(w * 0.12f, horizY + 4.dp.toPx()), secondary, 9.5f, true)
            drawBadge(tm, "2", Offset(w * 0.16f, horizY - 12.dp.toPx()), primary, onPrimary)

            // (3) Center HUD target ring & full-width razor-thin horizontal sighting wire (no center dot)
            val ringR = 32.dp.toPx()
            drawCircle(
                color = primary.copy(alpha = 0.85f),
                radius = ringR,
                center = Offset(cx, cy),
                style = Stroke(width = 1.6.dp.toPx())
            )
            drawLine(primary.copy(alpha = 0.85f), Offset(0f, cy), Offset(w, cy), 1f)
            drawLine(primary.copy(alpha = 0.75f), Offset(cx, cy - 20.dp.toPx()), Offset(cx, cy - 8.dp.toPx()), 1f)
            drawLine(primary.copy(alpha = 0.75f), Offset(cx, cy + 8.dp.toPx()), Offset(cx, cy + 20.dp.toPx()), 1f)
            drawBadge(tm, "3", Offset(cx + ringR + 8.dp.toPx(), cy - ringR + 4.dp.toPx()), primary, onPrimary)

            // (4) AR Celestial Body Marker (diamond + star label)
            val starX = w * 0.72f
            val starY = cy - 22.dp.toPx()
            val d = 8.dp.toPx()
            val diamond = Path().apply {
                moveTo(starX, starY - d)
                lineTo(starX + d, starY)
                lineTo(starX, starY + d)
                lineTo(starX - d, starY)
                close()
            }
            drawPath(diamond, color = secondary, style = Stroke(width = 1.8.dp.toPx()))
            drawCircle(primary, radius = 2.5.dp.toPx(), center = Offset(starX, starY))
            drawTag(tm, "#18 Sirius", Offset(starX + 12.dp.toPx(), starY - 10.dp.toPx()), onSurface, 10f, true)
            drawTag(tm, "Hc 34°13'", Offset(starX + 12.dp.toPx(), starY + 2.dp.toPx()), muted, 9f)
            drawBadge(tm, "4", Offset(starX - 14.dp.toPx(), starY - 12.dp.toPx()), primary, onPrimary)

            // (5) Bottom swell-damping waveform preview
            val waveLeft = 18.dp.toPx()
            val waveRight = w - 18.dp.toPx()
            val waveMidY = h - 22.dp.toPx()
            val rawPath = Path()
            val dampedPath = Path()
            val steps = 40
            for (i in 0..steps) {
                val frac = i / steps.toFloat()
                val x = waveLeft + (waveRight - waveLeft) * frac
                val rawY = waveMidY + (sin(frac * 6.0 * PI) * 8.dp.toPx() + cos(frac * 15.0 * PI) * 3.dp.toPx()).toFloat()
                val smoothY = waveMidY + (sin(frac * 6.0 * PI - 0.4) * 2.5.dp.toPx()).toFloat()
                if (i == 0) {
                    rawPath.moveTo(x, rawY)
                    dampedPath.moveTo(x, smoothY)
                } else {
                    rawPath.lineTo(x, rawY)
                    dampedPath.lineTo(x, smoothY)
                }
            }
            drawPath(rawPath, color = error.copy(alpha = 0.55f), style = Stroke(width = 1.3.dp.toPx()))
            drawPath(dampedPath, color = secondary, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
            drawTag(tm, "Raw swell vs Damped τ", Offset(waveLeft, h - 40.dp.toPx()), muted, 9f)
            drawBadge(tm, "5", Offset(waveRight - 10.dp.toPx(), h - 32.dp.toPx()), primary, onPrimary)
        }

        DiagramLegend(
            items = listOf(
                "1" to "Live HUD: Sextant (Hs), Corrected (Ho), True Azimuth, and jitter stability σ",
                "2" to "Horizon Bar: Artificial gravity level (0° pitch) and roll indicator",
                "3" to "Target Ring & Full-Width Hairline Wire: Place pinpoint stars or Sun/Moon limb cleanly on the thin horizontal wire (no dot blocking the star)",
                "4" to "AR Sky Overlay: Real-time projected positions of all 64 Almanac bodies",
                "5" to "Adaptive Damping Waveform: Raw deck motion (red) smoothed into lock (teal)"
            )
        )
    }
}

/**
 * Picture 2: Shows how your eye height and Earth's air bend light, changing raw Ha into true Ho.
 */
@Composable
fun SightCorrectionDiagram() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val error = MaterialTheme.colorScheme.error

    DiagramFrame(
        caption = "Diagram 2 — Sight Reduction Corrections: Index Error (IE), Dip, Atmospheric Refraction (R), and Semi-Diameter (SD)",
        contentDescriptionText = "Diagram showing curved ocean surface, observer height of eye, dip angle, atmospheric refraction bending starlight, and Sun lower/upper limb semi-diameter",
        heightDp = 215
    ) { tm ->
        val w = size.width
        val h = size.height
        val obs = Offset(w * 0.14f, h * 0.62f)
        val seaY = h * 0.80f

        // Curved Earth / Sea arc
        val seaPath = Path().apply {
            moveTo(0f, seaY + 12.dp.toPx())
            quadraticTo(w * 0.45f, seaY - 10.dp.toPx(), w, seaY + 26.dp.toPx())
        }
        drawPath(seaPath, color = secondary.copy(alpha = 0.85f), style = Stroke(width = 2.5.dp.toPx()))

        // Observer mast / eye height
        drawLine(onSurface, Offset(obs.x, seaY + 6.dp.toPx()), obs, strokeWidth = 2.dp.toPx())
        drawCircle(primary, radius = 4.dp.toPx(), center = obs)
        drawTag(tm, "Eye (h)", Offset(obs.x - 22.dp.toPx(), seaY + 6.dp.toPx()), onSurface, 9.5f, true)

        // True Horizontal (Artificial Horizon) dashed
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        drawLine(
            color = muted.copy(alpha = 0.85f),
            start = obs,
            end = Offset(w * 0.94f, obs.y),
            strokeWidth = 1.4.dp.toPx(),
            pathEffect = dash
        )
        drawTag(tm, "True Horizon (Dip = 0')", Offset(w * 0.56f, obs.y - 14.dp.toPx()), muted, 9.5f)

        // Visible Sea Horizon line (dipped downward)
        val dipEnd = Offset(w * 0.92f, seaY + 12.dp.toPx())
        drawLine(
            color = secondary,
            start = obs,
            end = dipEnd,
            strokeWidth = 1.6.dp.toPx()
        )
        drawTag(tm, "Dip = -1.76' × √h", Offset(w * 0.55f, obs.y + 10.dp.toPx()), secondary, 9.5f, true)

        // Apparent sight ray (straight) vs Refracted true ray (curved downward)
        val apparentTarget = Offset(w * 0.78f, h * 0.16f)
        val trueTarget = Offset(w * 0.82f, h * 0.30f)

        drawLine(
            color = primary.copy(alpha = 0.7f),
            start = obs,
            end = apparentTarget,
            strokeWidth = 1.6.dp.toPx(),
            pathEffect = dash
        )
        val curvedRay = Path().apply {
            moveTo(obs.x, obs.y)
            quadraticTo(w * 0.50f, h * 0.33f, trueTarget.x, trueTarget.y)
        }
        drawPath(curvedRay, color = primary, style = Stroke(width = 2.2.dp.toPx()))

        // Sun/Moon disk showing UL / CTR / LL
        val diskR = 13.dp.toPx()
        drawCircle(primary.copy(alpha = 0.25f), radius = diskR, center = trueTarget)
        drawCircle(primary, radius = diskR, center = trueTarget, style = Stroke(width = 1.8.dp.toPx()))
        drawCircle(primary, radius = 2.dp.toPx(), center = trueTarget)

        // Labels
        drawTag(tm, "Apparent (Ha)", Offset(w * 0.42f, h * 0.16f), primary, 9.5f, true)
        drawTag(tm, "Refraction (-R)", Offset(w * 0.55f, h * 0.26f), error, 9.5f, true)
        drawTag(tm, "UL (-SD)", Offset(trueTarget.x - 16.dp.toPx(), trueTarget.y - diskR - 14.dp.toPx()), onSurface, 9f)
        drawTag(tm, "LL (+SD)", Offset(trueTarget.x - 16.dp.toPx(), trueTarget.y + diskR + 2.dp.toPx()), onSurface, 9f)

        // Altitude arc near observer
        drawArc(
            color = primary,
            startAngle = -36f,
            sweepAngle = 36f,
            useCenter = false,
            topLeft = Offset(obs.x - 42.dp.toPx(), obs.y - 42.dp.toPx()),
            size = Size(84.dp.toPx(), 84.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )
        drawTag(tm, "Ho", Offset(obs.x + 46.dp.toPx(), obs.y - 22.dp.toPx()), primary, 10.5f, true)

        // Atmospheric glow arc
        val atmoPath = Path().apply {
            moveTo(w * 0.22f, h * 0.08f)
            quadraticTo(w * 0.55f, h * 0.02f, w * 0.96f, h * 0.18f)
        }
        drawPath(atmoPath, color = outline.copy(alpha = 0.5f), style = Stroke(width = 1.dp.toPx(), pathEffect = dash))
        drawTag(tm, "Atmosphere", Offset(w * 0.20f, h * 0.04f), muted, 9f)
    }
}

/**
 * Picture 3: Shows the sky like a giant globe around Earth with GHA, SHA, LHA, and Declination.
 */
@Composable
fun CelestialSphereDiagram() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline

    DiagramFrame(
        caption = "Diagram 3 — Celestial Coordinates: Greenwich Hour Angle (GHA), Sidereal Hour Angle (SHA), Local Hour Angle (LHA), and Declination (Dec)",
        contentDescriptionText = "Diagram of the celestial sphere showing North Pole, Celestial Equator, Greenwich meridian, First Point of Aries, GHA, SHA, LHA, and Declination",
        heightDp = 210
    ) { tm ->
        val w = size.width
        val h = size.height
        val center = Offset(w * 0.46f, h * 0.52f)
        val r = (minOf(w * 0.38f, h * 0.40f))

        // Outer celestial sphere
        drawCircle(
            color = outline.copy(alpha = 0.75f),
            radius = r,
            center = center,
            style = Stroke(width = 1.6.dp.toPx())
        )

        // Earth at center
        drawCircle(color = secondary.copy(alpha = 0.22f), radius = r * 0.24f, center = center)
        drawCircle(color = secondary, radius = r * 0.24f, center = center, style = Stroke(width = 1.5.dp.toPx()))
        drawTag(tm, "Earth", Offset(center.x - 14.dp.toPx(), center.y - 6.dp.toPx()), secondary, 9f, true)

        // Polar axis (Polaris at top)
        val northPole = Offset(center.x, center.y - r)
        drawLine(
            color = outline.copy(alpha = 0.6f),
            start = Offset(center.x, center.y - r - 6.dp.toPx()),
            end = Offset(center.x, center.y + r + 4.dp.toPx()),
            strokeWidth = 1.2.dp.toPx()
        )
        drawCircle(primary, radius = 3.5.dp.toPx(), center = northPole)
        drawTag(tm, "North Pole (Polaris)", Offset(center.x + 8.dp.toPx(), northPole.y - 7.dp.toPx()), primary, 9.5f, true)

        // Celestial Equator ellipse
        drawOval(
            color = secondary.copy(alpha = 0.85f),
            topLeft = Offset(center.x - r, center.y - r * 0.28f),
            size = Size(r * 2f, r * 0.56f),
            style = Stroke(width = 1.6.dp.toPx())
        )
        drawTag(tm, "Celestial Equator (0°)", Offset(center.x + r * 0.42f, center.y + r * 0.28f), secondary, 9.5f)

        // Greenwich meridian point on equator (left-front)
        val greenwichEq = Offset(center.x - r * 0.52f, center.y + r * 0.24f)
        // Aries point on equator (center-front)
        val ariesEq = Offset(center.x + r * 0.08f, center.y + r * 0.27f)
        // Star foot on equator (right-front)
        val starEq = Offset(center.x + r * 0.66f, center.y + r * 0.21f)
        // Star above equator by Declination
        val starPt = Offset(center.x + r * 0.66f, center.y - r * 0.36f)

        // Hour circle for Star
        drawLine(primary.copy(alpha = 0.85f), starEq, starPt, strokeWidth = 2.dp.toPx())
        drawCircle(primary, radius = 4.5.dp.toPx(), center = starPt)
        drawTag(tm, "★ Body", Offset(starPt.x + 8.dp.toPx(), starPt.y - 8.dp.toPx()), primary, 10f, true)
        drawTag(tm, "Dec (+N/-S)", Offset(starPt.x + 8.dp.toPx(), (starPt.y + starEq.y) * 0.5f - 6.dp.toPx()), primary, 9.5f, true)

        // Greenwich & Aries markers on equator
        drawCircle(onSurface, radius = 3.5.dp.toPx(), center = greenwichEq)
        drawTag(tm, "Greenwich", Offset(greenwichEq.x - 42.dp.toPx(), greenwichEq.y + 8.dp.toPx()), onSurface, 9.5f, true)

        drawCircle(secondary, radius = 3.5.dp.toPx(), center = ariesEq)
        drawTag(tm, "♈ Aries", Offset(ariesEq.x - 16.dp.toPx(), ariesEq.y + 8.dp.toPx()), secondary, 9.5f, true)

        // Westward arcs along equator: GHA Aries + SHA Star = GHA Star
        val arcY = center.y + r * 0.54f
        drawLine(primary, Offset(greenwichEq.x, arcY), Offset(ariesEq.x, arcY), strokeWidth = 2.dp.toPx())
        drawArrowHead(Offset(ariesEq.x, arcY), 0.0, primary, 6.dp.toPx())
        drawTag(tm, "GHA ♈", Offset((greenwichEq.x + ariesEq.x) * 0.5f - 14.dp.toPx(), arcY + 4.dp.toPx()), primary, 9.5f, true)

        drawLine(secondary, Offset(ariesEq.x + 4.dp.toPx(), arcY), Offset(starEq.x, arcY), strokeWidth = 2.dp.toPx())
        drawArrowHead(Offset(starEq.x, arcY), 0.0, secondary, 6.dp.toPx())
        drawTag(tm, "SHA ★", Offset((ariesEq.x + starEq.x) * 0.5f - 12.dp.toPx(), arcY + 4.dp.toPx()), secondary, 9.5f, true)

        // Formula summary on left
        drawTag(tm, "GHA★ = GHA♈ + SHA★", Offset(10.dp.toPx(), 10.dp.toPx()), onSurface, 9.5f, true)
        drawTag(tm, "LHA  = GHA★ + Lon(E)", Offset(10.dp.toPx(), 24.dp.toPx()), muted, 9.5f)
    }
}

/**
 * Picture 4: Shows how we step toward or away from a star from our guess spot to draw an LOP line.
 */
@Composable
fun InterceptLopDiagram() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val error = MaterialTheme.colorScheme.error

    DiagramFrame(
        caption = "Diagram 4 — Marcq St-Hilaire Intercept Method: Plot intercept a = Ho − Hc along Azimuth Zn, then draw the perpendicular LOP",
        contentDescriptionText = "Diagram showing Assumed Position AP, Azimuth line Zn toward the body, Toward intercept when Ho exceeds Hc, Away intercept when Ho is less than Hc, and the perpendicular Line of Position",
        heightDp = 210
    ) { tm ->
        val w = size.width
        val h = size.height
        val ap = Offset(w * 0.36f, h * 0.62f)

        // North arrow at top-left
        val nBase = Offset(26.dp.toPx(), 42.dp.toPx())
        val nTip = Offset(26.dp.toPx(), 16.dp.toPx())
        drawLine(muted, nBase, nTip, strokeWidth = 1.6.dp.toPx())
        drawArrowHead(nTip, -PI / 2.0, muted, 6.dp.toPx())
        drawTag(tm, "N", Offset(22.dp.toPx(), 4.dp.toPx()), onSurface, 10f, true)

        // Azimuth line Zn (say 055° -> -35° from +X)
        val azRad = -0.58 // ~57° true azimuth on screen
        val cosA = cos(azRad).toFloat()
        val sinA = sin(azRad).toFloat()
        val perpX = -sinA
        val perpY = cosA

        // Away ray (dashed)
        val awayPt = Offset(ap.x - cosA * 72.dp.toPx(), ap.y - sinA * 72.dp.toPx())
        drawLine(
            color = error.copy(alpha = 0.75f),
            start = ap,
            end = awayPt,
            strokeWidth = 1.8.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
        )
        drawTag(tm, "AWAY (Ho < Hc)", Offset(awayPt.x - 10.dp.toPx(), awayPt.y + 6.dp.toPx()), error, 9.5f, true)

        // Toward ray (solid)
        val interceptLen = 84.dp.toPx()
        val itp = Offset(ap.x + cosA * interceptLen, ap.y + sinA * interceptLen)
        val rayEnd = Offset(ap.x + cosA * 145.dp.toPx(), ap.y + sinA * 145.dp.toPx())

        drawLine(secondary, ap, itp, strokeWidth = 2.6.dp.toPx())
        drawLine(
            color = secondary.copy(alpha = 0.45f),
            start = itp,
            end = rayEnd,
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
        )
        drawArrowHead(rayEnd, azRad, secondary, 8.dp.toPx())
        drawTag(tm, "Azimuth Zn → Body", Offset(rayEnd.x - 74.dp.toPx(), rayEnd.y - 16.dp.toPx()), secondary, 9.5f, true)

        // Perpendicular LOP through intercept point (itp)
        val lopHalf = 64.dp.toPx()
        val lop1 = Offset(itp.x - perpX * lopHalf, itp.y - perpY * lopHalf)
        val lop2 = Offset(itp.x + perpX * lopHalf, itp.y + perpY * lopHalf)
        drawLine(primary, lop1, lop2, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)

        // Right-angle 90° marker
        val sq = 9.dp.toPx()
        val sq1 = Offset(itp.x - cosA * sq, itp.y - sinA * sq)
        val sq2 = Offset(sq1.x + perpX * sq, sq1.y + perpY * sq)
        val sq3 = Offset(itp.x + perpX * sq, itp.y + perpY * sq)
        drawLine(outline, sq1, sq2, strokeWidth = 1.3.dp.toPx())
        drawLine(outline, sq2, sq3, strokeWidth = 1.3.dp.toPx())

        // AP dot & Intercept dot
        drawCircle(onSurface, radius = 5.dp.toPx(), center = ap)
        drawCircle(primary, radius = 4.dp.toPx(), center = itp)

        // Labels
        drawTag(tm, "AP / DR", Offset(ap.x - 16.dp.toPx(), ap.y + 10.dp.toPx()), onSurface, 10f, true)
        drawTag(tm, "TOWARD a = Ho - Hc", Offset((ap.x + itp.x) * 0.5f - 10.dp.toPx(), (ap.y + itp.y) * 0.5f + 10.dp.toPx()), secondary, 9.5f, true)
        drawTag(tm, "LOP (90° to Zn)", Offset(lop2.x - 42.dp.toPx(), lop2.y + 4.dp.toPx()), primary, 10f, true)
        drawTag(tm, "1' altitude = 1 nm", Offset(w - 118.dp.toPx(), h - 22.dp.toPx()), muted, 9.5f)
    }
}

/**
 * Picture 5: Shows how sliding an earlier star line forward along a boat's path makes an X fix.
 */
@Composable
fun RunningFixDiagram() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline

    DiagramFrame(
        caption = "Diagram 5 — Farley Running Fix: Advance earlier LOP 1 along True Course (TC) by Roffset = Speed × Δt to cross LOP 2 at the Fix",
        contentDescriptionText = "Diagram of a running celestial fix showing LOP 1 at time T1 advanced along the vessel True Course by Roffset to intersect LOP 2 at time T2 for the computed Fix",
        heightDp = 215
    ) { tm ->
        val w = size.width
        val h = size.height

        // Subtle chart grid
        for (i in 1..4) {
            val x = w * (i / 5f)
            drawLine(outline.copy(alpha = 0.22f), Offset(x, 8f), Offset(x, h - 8f), 1f)
        }
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(outline.copy(alpha = 0.22f), Offset(8f, y), Offset(w - 8f, y), 1f)
        }

        // LOP 1 at T1 (dashed)
        val lop1A = Offset(w * 0.16f, h * 0.22f)
        val lop1B = Offset(w * 0.36f, h * 0.84f)
        drawLine(
            color = muted.copy(alpha = 0.8f),
            start = lop1A,
            end = lop1B,
            strokeWidth = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
        )
        drawTag(tm, "LOP 1 (T1)", Offset(w * 0.08f, h * 0.14f), muted, 9.5f, true)

        // Vessel run vector Roffset along TC (east-northeast)
        val shiftX = w * 0.34f
        val shiftY = -h * 0.10f
        val runStart = Offset((lop1A.x + lop1B.x) * 0.5f, (lop1A.y + lop1B.y) * 0.5f)
        val runEnd = Offset(runStart.x + shiftX, runStart.y + shiftY)
        val runAngle = kotlin.math.atan2((runEnd.y - runStart.y).toDouble(), (runEnd.x - runStart.x).toDouble())

        drawLine(secondary, runStart, runEnd, strokeWidth = 2.4.dp.toPx())
        drawArrowHead(runEnd, runAngle, secondary, 8.dp.toPx())
        drawTag(
            tm,
            "Run: TC & Roffset",
            Offset((runStart.x + runEnd.x) * 0.5f - 44.dp.toPx(), (runStart.y + runEnd.y) * 0.5f - 18.dp.toPx()),
            secondary,
            9.5f,
            true
        )

        // LOP 1 Advanced to T2 (solid)
        val advA = Offset(lop1A.x + shiftX, lop1A.y + shiftY)
        val advB = Offset(lop1B.x + shiftX, lop1B.y + shiftY)
        drawLine(primary, advA, advB, strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
        drawTag(tm, "LOP 1 Adv (T2)", Offset(advA.x - 10.dp.toPx(), advA.y - 16.dp.toPx()), primary, 9.5f, true)

        // LOP 2 at T2 (solid crossing LOP 1 Advanced)
        val fixPt = Offset(
            advA.x + (advB.x - advA.x) * 0.58f,
            advA.y + (advB.y - advA.y) * 0.58f
        )
        val lop2A = Offset(fixPt.x - w * 0.24f, fixPt.y + h * 0.22f)
        val lop2B = Offset(fixPt.x + w * 0.24f, fixPt.y - h * 0.22f)
        drawLine(secondary, lop2A, lop2B, strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
        drawTag(tm, "LOP 2 (T2)", Offset(lop2B.x - 56.dp.toPx(), lop2B.y - 16.dp.toPx()), secondary, 9.5f, true)

        // Computed Fix intersection marker
        drawCircle(primary.copy(alpha = 0.22f), radius = 14.dp.toPx(), center = fixPt)
        drawCircle(primary, radius = 8.dp.toPx(), center = fixPt, style = Stroke(width = 2.dp.toPx()))
        drawCircle(onSurface, radius = 3.dp.toPx(), center = fixPt)
        drawTag(tm, "FIX (LAT_I, LON_I)", Offset(fixPt.x + 14.dp.toPx(), fixPt.y + 8.dp.toPx()), primary, 10f, true)
        drawTag(tm, "Auto-iterates if dist ≥ 20 nm", Offset(10.dp.toPx(), h - 20.dp.toPx()), muted, 9.5f)
    }
}

// Draws the matching numbered key list right under a help picture.
@Composable
private fun DiagramLegend(items: List<Pair<String, String>>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items.forEach { (num, text) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "($num)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
