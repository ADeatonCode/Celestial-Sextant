package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsBoat
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.data.FixSessionRecord
import com.example.navigation.CelestialFixSolution
import com.example.navigation.FarleyFixWorksheet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Card that lets you tell the app if you are standing still or moving on a boat.
 * If moving, you enter your speed and direction, plus your starting guess spot.
 */
@Composable
fun FarleyMotionControlCard(
    runningFix: Boolean,
    speedKnots: Double,
    trueCourseDeg: Double,
    assumedLatDeg: Double,
    assumedLonDeg: Double,
    phoneGpsAvailable: Boolean,
    onApplyMotion: (Boolean, Double, Double, Double, Double) -> Unit,
    onUseGpsForAssumed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var localRunning by remember { mutableStateOf(runningFix) }
    var speedText by remember { mutableStateOf(String.format(Locale.US, "%.1f", speedKnots)) }
    var courseText by remember { mutableStateOf(String.format(Locale.US, "%.1f", trueCourseDeg)) }
    var latText by remember { mutableStateOf(String.format(Locale.US, "%.4f", assumedLatDeg)) }
    var lonText by remember { mutableStateOf(String.format(Locale.US, "%.4f", assumedLonDeg)) }

    // Update the text boxes whenever you switch fix folders or tap "GPS -> AP".
    LaunchedEffect(runningFix, speedKnots, trueCourseDeg, assumedLatDeg, assumedLonDeg) {
        localRunning = runningFix
        speedText = String.format(Locale.US, "%.1f", speedKnots)
        courseText = String.format(Locale.US, "%.1f", trueCourseDeg)
        latText = String.format(Locale.US, "%.4f", assumedLatDeg)
        lonText = String.format(Locale.US, "%.4f", assumedLonDeg)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DirectionsBoat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Fix Mode & Vessel Run",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (phoneGpsAvailable) {
                    TextButton(
                        onClick = onUseGpsForAssumed,
                        modifier = Modifier.testTag("use_gps_assumed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("GPS → AP", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Two toggle chips: standing still vs. sailing along (Running Fix).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !localRunning,
                    onClick = {
                        localRunning = false
                        val lat = latText.toDoubleOrNull()?.coerceIn(-90.0, 90.0) ?: assumedLatDeg
                        val lon = lonText.toDoubleOrNull()?.coerceIn(-180.0, 180.0) ?: assumedLonDeg
                        val spd = speedText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: speedKnots
                        val crs = courseText.toDoubleOrNull() ?: trueCourseDeg
                        onApplyMotion(false, spd, crs, lat, lon)
                    },
                    label = { Text("Stationary (V = 0)") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_stationary_chip")
                )
                FilterChip(
                    selected = localRunning,
                    onClick = {
                        localRunning = true
                        val lat = latText.toDoubleOrNull()?.coerceIn(-90.0, 90.0) ?: assumedLatDeg
                        val lon = lonText.toDoubleOrNull()?.coerceIn(-180.0, 180.0) ?: assumedLonDeg
                        val parsedSpd = speedText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: speedKnots
                        val effectiveSpd = if (parsedSpd <= 0.0) 6.0 else parsedSpd
                        if (parsedSpd <= 0.0) {
                            speedText = String.format(Locale.US, "%.1f", effectiveSpd)
                        }
                        val crs = courseText.toDoubleOrNull() ?: trueCourseDeg
                        onApplyMotion(true, effectiveSpd, crs, lat, lon)
                    },
                    label = { Text("Running Fix") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_running_chip")
                )
            }

            if (localRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = speedText,
                        onValueChange = { speedText = it },
                        label = { Text("Speed V (kt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("running_speed_input")
                    )
                    OutlinedTextField(
                        value = courseText,
                        onValueChange = { courseText = it },
                        label = { Text("True Course TC (°T)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("running_course_input")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("LAT_A (°)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assumed_lat_input")
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("LON_A (°E)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("assumed_lon_input")
                )
                FilledTonalButton(
                    onClick = {
                        val lat = latText.toDoubleOrNull()?.coerceIn(-90.0, 90.0) ?: assumedLatDeg
                        val lon = lonText.toDoubleOrNull()?.coerceIn(-180.0, 180.0) ?: assumedLonDeg
                        val spd = speedText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: speedKnots
                        val crs = courseText.toDoubleOrNull() ?: trueCourseDeg
                        onApplyMotion(localRunning, spd, crs, lat, lon)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("apply_farley_params_button")
                ) {
                    Text("Apply")
                }
            }
        }
    }
}

/**
 * Expandable card that shows the step-by-step math behind your final location fix
 * (based on Rodger E. Farley's "Celestial Navigation in a Teacup" worksheet).
 */
@Composable
fun FarleyWorksheetCard(
    fixSolution: CelestialFixSolution,
    modifier: Modifier = Modifier
) {
    val ws: FarleyFixWorksheet = fixSolution.farleyWorksheet ?: return
    var expanded by remember { mutableStateOf(false) }

    val utcShortFmt = remember {
        SimpleDateFormat("HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    val firstStepWithin20 = ws.firstStepDistNm < 20.0

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .testTag("farley_worksheet_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Functions,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Farley \"Teacup\" Equations (p. 69)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "N=%d • G=%.3f • dist=%.1f nm (%s)",
                                ws.sightCountN,
                                ws.detG,
                                ws.firstStepDistNm,
                                if (firstStepWithin20) "< 20 nm ✓" else "${ws.iterations} passes"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse worksheet" else "Expand worksheet",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    // Totals from combining all your star lines together.
                    Text(
                        text = "SUMMATIONS (CONVERGED PASS #${ws.iterations})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MonoMetric("A = Σcos²", String.format(Locale.US, "%.4f", ws.sumA))
                        MonoMetric("B = Σcos·sin", String.format(Locale.US, "%+.4f", ws.sumB))
                        MonoMetric("C = Σsin²", String.format(Locale.US, "%.4f", ws.sumC))
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MonoMetric("D = Σcos(p)", String.format(Locale.US, "%+.5f", ws.sumD))
                        MonoMetric("E = Σsin(p)", String.format(Locale.US, "%+.5f", ws.sumE))
                        MonoMetric("G = AC−B²", String.format(Locale.US, "%.4f", ws.detG))
                    }

                    // Shows how far the math moved from your starting guess to the real fix.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "LAT_A / LON_A: ${AlmanacEngine.formatLat(ws.initialAssumedLatDeg)} • ${AlmanacEngine.formatLon(ws.initialAssumedLonDeg)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "LAT_I / LON_I: ${AlmanacEngine.formatLat(ws.improvedLatDeg)} • ${AlmanacEngine.formatLon(ws.improvedLonDeg)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.secondary
                        )
                        val distCheck = if (firstStepWithin20) {
                            String.format(
                                Locale.US,
                                "dist = %.2f nm (< 20 nm rule met • final step %.3f nm in %d pass%s)",
                                ws.firstStepDistNm,
                                ws.finalStepDistNm,
                                ws.iterations,
                                if (ws.iterations == 1) "" else "es"
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "1st step dist = %.1f nm (≥ 20 nm → auto-recentered %d passes to %.3f nm)",
                                ws.firstStepDistNm,
                                ws.iterations,
                                ws.finalStepDistNm
                            )
                        }
                        Text(
                            text = distCheck,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (ws.isRunningFix) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Running Fix: V = %.1f kt • TC = %05.1f°T • T_fix = %s",
                                    ws.speedKnots,
                                    ws.trueCourseDeg,
                                    utcShortFmt.format(Date(ws.fixTimeEpochMs))
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Breaks down the math for each individual star/planet line.
                    Text(
                        text = "PER-LOP TERMS (p1 = Doffset/60, p2 = (Roffset/60)·cos(AZM−TC))",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    fixSolution.reductionsAtFix.forEachIndexed { idx, red ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1.2f)) {
                                Text(
                                    text = "#${idx + 1} ${red.sight.bodyName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "AZM %05.1f° • %s",
                                        red.trueAzimuthDeg,
                                        utcShortFmt.format(Date(red.sight.observedAtEpochMs))
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier.weight(1.3f)
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "D:%+.1fnm  R:%.1fnm",
                                        red.interceptNm,
                                        red.runningOffsetNm
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "p1:%+.3f° p2:%+.3f°",
                                        red.p1Deg,
                                        red.p2Deg
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// Small helper that draws one tiny label + number pair in typewriter font.
@Composable
private fun MonoMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

// Popup box for making a new Fix Session folder or editing an existing one.
@Composable
fun FixSessionDialog(
    existingSession: FixSessionRecord?,
    defaultName: String,
    defaultLatDeg: Double,
    defaultLonDeg: Double,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (name: String, runningFix: Boolean, speedKnots: Double, trueCourseDeg: Double, latDeg: Double, lonDeg: Double, notes: String) -> Unit
) {
    var name by remember { mutableStateOf(existingSession?.name ?: defaultName) }
    var runningFix by remember { mutableStateOf(existingSession?.runningFix ?: false) }
    var speedText by remember {
        mutableStateOf(String.format(Locale.US, "%.1f", existingSession?.speedKnots ?: 0.0))
    }
    var courseText by remember {
        mutableStateOf(String.format(Locale.US, "%.1f", existingSession?.trueCourseDeg ?: 0.0))
    }
    var latText by remember {
        mutableStateOf(String.format(Locale.US, "%.4f", existingSession?.assumedLatDeg ?: defaultLatDeg))
    }
    var lonText by remember {
        mutableStateOf(String.format(Locale.US, "%.4f", existingSession?.assumedLonDeg ?: defaultLonDeg))
    }
    var notes by remember { mutableStateOf(existingSession?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingSession == null) "New Fix Session" else "Edit Fix Session") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Fix Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fix_session_name_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !runningFix,
                        onClick = { runningFix = false },
                        label = { Text("Stationary") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = runningFix,
                        onClick = {
                            runningFix = true
                            if ((speedText.toDoubleOrNull() ?: 0.0) <= 0.0) {
                                speedText = "6.0"
                            }
                        },
                        label = { Text("Running Fix") },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (runningFix) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = speedText,
                            onValueChange = { speedText = it },
                            label = { Text("Speed (kt)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = courseText,
                            onValueChange = { courseText = it },
                            label = { Text("Course TC (°T)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("LAT_A (°)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it },
                        label = { Text("LON_A (°E)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(300) },
                    label = { Text("Session Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (existingSession != null && onDelete != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_fix_session_button")
                    ) {
                        Text("Delete Fix Session (keeps sights)", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.toDoubleOrNull()?.coerceIn(-90.0, 90.0) ?: defaultLatDeg
                    val lon = lonText.toDoubleOrNull()?.coerceIn(-180.0, 180.0) ?: defaultLonDeg
                    val spd = if (runningFix) (speedText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0) else 0.0
                    val crs = courseText.toDoubleOrNull() ?: 0.0
                    onSave(name.trim().ifBlank { defaultName }, runningFix, spd, crs, lat, lon, notes.trim())
                },
                modifier = Modifier.testTag("save_fix_session_button")
            ) {
                Text(if (existingSession == null) "Create Fix" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
