package com.example.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.almanac.AlmanacEngine
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.almanac.ConstellationCatalog
import com.example.almanac.StarMapMath
import com.example.ui.components.CatalogSearchDialog
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Round interactive Star Map with real star patterns, planets, Sun, and Moon.
 * Pinch to zoom, drag to look around, and tap any star to lock it for your sight.
 */
@Composable
fun StarMapScreen(
    liveState: LiveSextantUiState,
    onLockBodyForSight: (CelestialBody) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    val standard = liveState.settings.almanacStandard
    val refLat = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else liveState.settings.drLatDeg
    val refLon = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else liveState.settings.drLonDeg

    var showLines by remember { mutableStateOf(true) }
    var showConstellationNames by remember { mutableStateOf(true) }
    var rotateWithHeading by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }

    // Highlighted selection on the dome (defaults to the currently active target).
    var inspectedBodyId by remember { mutableStateOf(liveState.selectedBody.id) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 28.dp.toPx() }
    val domePaddingPx = with(density) { 26.dp.toPx() }

    val topAzimuthDeg = if (rotateWithHeading) liveState.calibratedTrackingAzimuthDeg else 0.0

    // Save the star map math for a moment so dragging and zooming stay smooth.
    val ghaAriesBucket = (liveState.ephemeris.ghaAriesDeg * 40.0).roundToInt() // ~0.025° (~6 sec)
    val latBucket = (refLat * 100.0).roundToInt()
    val lonBucket = (refLon * 100.0).roundToInt()
    val headingBucket = (topAzimuthDeg * 2.0).roundToInt()

    val projectedConstellations = remember(ghaAriesBucket, latBucket, lonBucket, headingBucket) {
        StarMapMath.projectConstellations(
            ghaAriesDeg = liveState.ephemeris.ghaAriesDeg,
            latDeg = refLat,
            lonDeg = refLon,
            topAzimuthDeg = topAzimuthDeg
        )
    }

    val visibleBodies = remember(liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.filter { it.hcDeg >= -1.0 }
    }
    val visibleHcById = remember(liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.associate { it.id to it.hcDeg }
    }

    val centerX = canvasSize.width / 2f
    val centerY = canvasSize.height / 2f
    val domeRadiusPx = (min(canvasSize.width, canvasSize.height) / 2f - domePaddingPx).coerceAtLeast(10f)

    // Figure out where each star sits on screen so we can both draw it and know when you tap it.
    val projectedBodies = remember(visibleBodies, topAzimuthDeg, centerX, centerY, domeRadiusPx, zoom, panX, panY) {
        visibleBodies.map { overlay ->
            val domePt = StarMapMath.projectAltAz(
                altDeg = overlay.hcDeg,
                azDeg = overlay.znDeg,
                topAzimuthDeg = topAzimuthDeg
            )
            val screenPos = StarMapMath.domeToScreen(
                point = domePt,
                centerX = centerX,
                centerY = centerY,
                domeRadiusPx = domeRadiusPx,
                zoom = zoom,
                panX = panX,
                panY = panY
            )
            Triple(overlay, domePt, screenPos)
        }
    }
    val latestTapTargets by rememberUpdatedState(
        projectedBodies.map { (overlay, _, pos) -> overlay.id to pos }
    )

    val inspectedBody = remember(inspectedBodyId) {
        AlmanacEngine.bodyById(inspectedBodyId)
    }
    val inspectedOverlay = remember(inspectedBodyId, liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.firstOrNull { it.id == inspectedBodyId }
    }
    val isAlreadyLocked = !liveState.autoSelectClosest && liveState.selectedBody.id == inspectedBody.id
    val constellationLabel = remember(inspectedBody) {
        ConstellationCatalog.constellationForBody(inspectedBody) ?: "Celestial"
    }

    // App colors (these switch to dark red automatically when Night Vision is turned on).
    val bgColor = MaterialTheme.colorScheme.background
    val domeCenterColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val domeEdgeColor = MaterialTheme.colorScheme.surface
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val horizonColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
    val lineColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
    val helperStarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val starColor = MaterialTheme.colorScheme.onSurface
    val planetColor = MaterialTheme.colorScheme.tertiary
    val sunColor = MaterialTheme.colorScheme.primary
    val selectedColor = MaterialTheme.colorScheme.primary
    val crosshairColor = MaterialTheme.colorScheme.secondary
    val labelColorArgb = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f).toArgb()
    val constellationNameArgb = MaterialTheme.colorScheme.secondary.copy(alpha = 0.72f).toArgb()
    val cardinalColorArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    val starTextPaint = remember(density, labelColorArgb) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColorArgb
            textSize = with(density) { 10.5.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
    }
    val selectedTextPaint = remember(density, selectedColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = selectedColor.toArgb()
            textSize = with(density) { 11.5.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val constTextPaint = remember(density, constellationNameArgb) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = constellationNameArgb
            textSize = with(density) { 9.5.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val cardinalPaint = remember(density, cardinalColorArgb) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardinalColorArgb
            textSize = with(density) { 12.sp.toPx() }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val ringLabelPaint = remember(density, cardinalColorArgb) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardinalColorArgb
            alpha = 150
            textSize = with(density) { 9.sp.toPx() }
            textAlign = Paint.Align.CENTER
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .then(if (onBack != null) Modifier.statusBarsPadding() else Modifier)
            .testTag("star_map_screen")
    ) {
        // Compact header with display toggles & search
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("starmap_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to camera"
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Column {
                    Text(
                        text = "Sky Map",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${visibleBodies.size} objects • ${projectedConstellations.size} constellations",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (zoom > 1.05f || panX != 0f || panY != 0f) {
                    IconButton(
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                        modifier = Modifier.testTag("starmap_reset_zoom_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = "Reset zoom",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { showSearchDialog = true },
                    modifier = Modifier.testTag("starmap_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search star or planet",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Display toggle chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = showLines,
                onClick = { showLines = !showLines },
                label = { Text("Lines") },
                modifier = Modifier.testTag("starmap_toggle_lines")
            )
            FilterChip(
                selected = showConstellationNames,
                onClick = { showConstellationNames = !showConstellationNames },
                label = { Text("Names") },
                modifier = Modifier.testTag("starmap_toggle_names")
            )
            FilterChip(
                selected = rotateWithHeading,
                onClick = { rotateWithHeading = !rotateWithHeading },
                leadingIcon = {
                    Icon(
                        imageVector = if (rotateWithHeading) Icons.Outlined.GpsFixed else Icons.Outlined.Explore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(if (rotateWithHeading) "↑ Look" else "↑ N") },
                modifier = Modifier.testTag("starmap_toggle_heading")
            )
        }

        // Interactive sky dome canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val nextZoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                        zoom = nextZoom
                        if (nextZoom <= 1.01f) {
                            panX = 0f
                            panY = 0f
                        } else {
                            val maxPan = domeRadiusPx * (nextZoom - 0.5f)
                            panX = (panX + pan.x).coerceIn(-maxPan, maxPan)
                            panY = (panY + pan.y).coerceIn(-maxPan, maxPan)
                        }
                    }
                }
                .pointerInput(hitRadiusPx) {
                    detectTapGestures(
                        onDoubleTap = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                        onTap = { offset ->
                            val hitId = StarMapMath.findTappedBodyId(
                                tapX = offset.x,
                                tapY = offset.y,
                                bodyPositions = latestTapTargets,
                                hitRadiusPx = hitRadiusPx
                            )
                            if (hitId != null) {
                                inspectedBodyId = hitId
                            }
                        }
                    )
                }
                .testTag("starmap_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = (min(size.width, size.height) / 2f - domePaddingPx).coerceAtLeast(10f)
                val domeCenter = Offset(cx + panX, cy + panY)
                val scaledRadius = r * zoom

                // Clip interior sky dome to horizon circle
                val horizonPath = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            left = domeCenter.x - scaledRadius,
                            top = domeCenter.y - scaledRadius,
                            right = domeCenter.x + scaledRadius,
                            bottom = domeCenter.y + scaledRadius
                        )
                    )
                }

                // Sky dome background gradient
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(domeCenterColor, domeEdgeColor),
                        center = domeCenter,
                        radius = scaledRadius
                    ),
                    radius = scaledRadius,
                    center = domeCenter
                )

                val dashedGrid = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f)
                clipPath(horizonPath) {
                    // Altitude rings at 30° and 60°
                    listOf(30.0, 60.0).forEach { alt ->
                        val ringR = scaledRadius * ((90.0 - alt) / 90.0).toFloat()
                        drawCircle(
                            color = gridColor,
                            radius = ringR,
                            center = domeCenter,
                            style = Stroke(width = 1.dp.toPx(), pathEffect = dashedGrid)
                        )
                        drawContext.canvas.nativeCanvas.drawText(
                            "${alt.toInt()}°",
                            domeCenter.x,
                            domeCenter.y - ringR + 12.dp.toPx(),
                            ringLabelPaint
                        )
                    }

                    // Zenith crosshair
                    val zCross = 6.dp.toPx()
                    drawLine(
                        color = gridColor,
                        start = Offset(domeCenter.x - zCross, domeCenter.y),
                        end = Offset(domeCenter.x + zCross, domeCenter.y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(domeCenter.x, domeCenter.y - zCross),
                        end = Offset(domeCenter.x, domeCenter.y + zCross),
                        strokeWidth = 1.dp.toPx()
                    )

                    // Constellation stick-figure lines & helper stars
                    if (showLines) {
                        val edgeStroke = 1.15.dp.toPx()
                        val helperDotR = (1.6f * zoom.coerceAtMost(2.2f)).dp.toPx()
                        projectedConstellations.forEach { constellation ->
                            val pts = constellation.vertices.map { v ->
                                val (sx, sy) = StarMapMath.domeToScreen(v, cx, cy, r, zoom, panX, panY)
                                Offset(sx, sy)
                            }
                            constellation.edges.forEach { (a, b) ->
                                drawLine(
                                    color = lineColor,
                                    start = pts[a],
                                    end = pts[b],
                                    strokeWidth = edgeStroke,
                                    cap = StrokeCap.Round
                                )
                            }
                            pts.forEachIndexed { idx, pt ->
                                if (constellation.vertices[idx].altDeg >= 0.0) {
                                    drawCircle(
                                        color = helperStarColor,
                                        radius = helperDotR * 0.65f,
                                        center = pt
                                    )
                                }
                            }
                        }
                    }

                    // Constellation names
                    if (showConstellationNames) {
                        projectedConstellations.forEach { constellation ->
                            val lp = constellation.labelPoint ?: return@forEach
                            val (lx, ly) = StarMapMath.domeToScreen(lp, cx, cy, r, zoom, panX, panY)
                            drawContext.canvas.nativeCanvas.drawText(
                                constellation.name.uppercase(Locale.US),
                                lx,
                                ly - 10.dp.toPx(),
                                constTextPaint
                            )
                        }
                    }

                    // Live phone pointing reticle & dashed guide line to the selected star
                    val phoneDomePt = StarMapMath.projectAltAz(
                        altDeg = liveState.calibratedTrackingAltDeg,
                        azDeg = liveState.calibratedTrackingAzimuthDeg,
                        topAzimuthDeg = topAzimuthDeg
                    )
                    val (aimX, aimY) = StarMapMath.domeToScreen(phoneDomePt, cx, cy, r, zoom, panX, panY)
                    val aimCenter = Offset(aimX, aimY)

                    val selectedEntry = projectedBodies.firstOrNull { (overlay, _, _) ->
                        overlay.id == inspectedBodyId
                    }
                    if (selectedEntry != null && liveState.calibratedTrackingAltDeg >= -5.0) {
                        val (_, _, selPos) = selectedEntry
                        drawLine(
                            color = selectedColor.copy(alpha = 0.55f),
                            start = aimCenter,
                            end = Offset(selPos.first, selPos.second),
                            strokeWidth = 1.4.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    }

                    // All CN navigational stars, planets, Moon, and Sun
                    projectedBodies.forEach { (overlay, _, pos) ->
                        val center = Offset(pos.first, pos.second)
                        val isSelected = overlay.id == inspectedBodyId
                        val isActiveLocked = !liveState.autoSelectClosest && overlay.id == liveState.selectedBody.id
                        val isPlanet = overlay.id in setOf("VENUS", "MARS", "JUPITER", "SATURN")
                        val isSun = overlay.id == "SUN"
                        val isMoon = overlay.id == "MOON"

                        val magRadiusDp = when {
                            isSun -> 7.5f
                            isMoon -> 6.5f
                            overlay.magnitude <= -1.0 -> 5.2f
                            overlay.magnitude <= 0.2 -> 4.3f
                            overlay.magnitude <= 1.2 -> 3.5f
                            overlay.magnitude <= 2.0 -> 2.8f
                            else -> 2.3f
                        }
                        val dotR = (magRadiusDp * (0.85f + 0.15f * zoom.coerceAtMost(2.5f))).dp.toPx()

                        // Subtle glow halo for bright objects & planets
                        if (isSun || isMoon || isPlanet || overlay.magnitude <= 1.0) {
                            val haloColor = when {
                                isSun -> sunColor.copy(alpha = 0.30f)
                                isPlanet -> planetColor.copy(alpha = 0.28f)
                                else -> starColor.copy(alpha = 0.18f)
                            }
                            drawCircle(color = haloColor, radius = dotR * 2.1f, center = center)
                        }

                        // Body symbol
                        val coreColor = when {
                            isSun -> sunColor
                            isPlanet -> planetColor
                            else -> starColor
                        }
                        drawCircle(color = coreColor, radius = dotR, center = center)

                        if (isPlanet) {
                            drawCircle(
                                color = planetColor,
                                radius = dotR * 1.45f,
                                center = center,
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }

                        if (isSelected || isActiveLocked) {
                            drawCircle(
                                color = selectedColor,
                                radius = dotR + 6.dp.toPx(),
                                center = center,
                                style = Stroke(width = 1.8.dp.toPx())
                            )
                            drawCircle(
                                color = selectedColor.copy(alpha = 0.45f),
                                radius = dotR + 11.dp.toPx(),
                                center = center,
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }

                        // Star labels: always show for selected, Sun/Moon/planets, bright stars, or when zoomed in.
                        val shouldLabel = isSelected || isActiveLocked || isSun || isMoon || isPlanet ||
                            overlay.magnitude <= 1.15 || zoom >= 1.8f
                        if (shouldLabel) {
                            drawContext.canvas.nativeCanvas.drawText(
                                overlay.displayName,
                                center.x + dotR + 5.dp.toPx(),
                                center.y + 4.dp.toPx(),
                                if (isSelected) selectedTextPaint else starTextPaint
                            )
                        }
                    }

                    // Phone live pointing crosshair
                    if (liveState.calibratedTrackingAltDeg >= -5.0) {
                        val ch = 9.dp.toPx()
                        drawCircle(
                            color = crosshairColor.copy(alpha = 0.85f),
                            radius = 5.dp.toPx(),
                            center = aimCenter,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        drawLine(crosshairColor, Offset(aimX - ch, aimY), Offset(aimX + ch, aimY), 1.3.dp.toPx())
                        drawLine(crosshairColor, Offset(aimX, aimY - ch), Offset(aimX, aimY + ch), 1.3.dp.toPx())
                    }
                }

                // Horizon outer border ring
                drawCircle(
                    color = horizonColor,
                    radius = scaledRadius,
                    center = domeCenter,
                    style = Stroke(width = 1.8.dp.toPx())
                )

                // Compass degree ticks & N / E / S / W cardinal labels
                val cardinals = listOf(0.0 to "N", 90.0 to "E", 180.0 to "S", 270.0 to "W")
                for (az in 0 until 360 step 30) {
                    val relRad = ((az - topAzimuthDeg) * PI) / 180.0
                    val innerR = scaledRadius - (if (az % 90 == 0) 7.dp.toPx() else 4.dp.toPx())
                    drawLine(
                        color = horizonColor.copy(alpha = if (az % 90 == 0) 0.9f else 0.45f),
                        start = Offset(
                            domeCenter.x + (innerR * sin(relRad)).toFloat(),
                            domeCenter.y - (innerR * cos(relRad)).toFloat()
                        ),
                        end = Offset(
                            domeCenter.x + (scaledRadius * sin(relRad)).toFloat(),
                            domeCenter.y - (scaledRadius * cos(relRad)).toFloat()
                        ),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
                val labelRadius = scaledRadius + 15.dp.toPx()
                cardinals.forEach { (az, txt) ->
                    val relRad = ((az - topAzimuthDeg) * PI) / 180.0
                    val lx = domeCenter.x + (labelRadius * sin(relRad)).toFloat()
                    val ly = domeCenter.y - (labelRadius * cos(relRad)).toFloat() + 4.dp.toPx()
                    drawContext.canvas.nativeCanvas.drawText(txt, lx, ly, cardinalPaint)
                }
            }
        }

        // Bottom target card: tap any star on the dome to inspect & lock for sighting.
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("starmap_selection_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = inspectedBody.displayName(standard),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isAlreadyLocked) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "Locked",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    val meta = buildString {
                        append(constellationLabel)
                        if (inspectedBody.category != BodyCategory.SOLAR_SYSTEM) {
                            if (inspectedBody.almanacNumber != null) {
                                append(" • #${inspectedBody.almanacNumber}")
                            }
                            if (inspectedBody.bayerName.isNotBlank()) {
                                append(" ${inspectedBody.bayerName}")
                            }
                        }
                        append(String.format(Locale.US, " • mag %.1f", inspectedBody.magnitude))
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (inspectedOverlay != null && inspectedOverlay.hcDeg >= -1.0) {
                        Text(
                            text = "Hc ${AlmanacEngine.formatDegMin(inspectedOverlay.hcDeg)} • Zn ${
                                String.format(Locale.US, "%05.1f°", inspectedOverlay.znDeg)
                            } • ${String.format(Locale.US, "%.1f°", inspectedOverlay.angularDistanceDeg)} from aim",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "Currently below horizon",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Button(
                    onClick = { onLockBodyForSight(inspectedBody) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("starmap_lock_target_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isAlreadyLocked) "Open Camera" else "Lock Target",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }

    if (showSearchDialog) {
        CatalogSearchDialog(
            standard = standard,
            selectedBodyId = inspectedBodyId,
            visibleHcById = visibleHcById,
            skyOverlayBodies = liveState.skyOverlayBodies,
            onDismiss = { showSearchDialog = false },
            onSelectBody = { body ->
                inspectedBodyId = body.id
                showSearchDialog = false
            }
        )
    }
}
