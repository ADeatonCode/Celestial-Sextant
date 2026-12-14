package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolution
import com.example.ui.components.PlottingSheetCanvas
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun FixAndLogScreen(
    liveState: LiveSextantUiState,
    sightsState: SightsUiState,
    fixSolution: CelestialFixSolution?,
    onToggleSightInFix: (SightRecord) -> Unit,
    onUpdateSightNotes: (String, String) -> Unit,
    onDeleteSight: (String) -> Unit,
    onLogManualSight: (CelestialBody, ObservedLimb, Double, Double, String) -> Unit
) {
    var showManualDialog by remember { mutableStateOf(false) }
    var editingSight by remember { mutableStateOf<SightRecord?>(null) }

    val utcFmt = remember {
        SimpleDateFormat("MMM dd • HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    val sightsList = (sightsState as? SightsUiState.Success)?.sights.orEmpty()
    val activeCount = sightsList.count { it.includedInFix }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Celestial Fix & Logbook",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Marcq St-Hilaire Lat/Lon • 20+ Sight Cloud Database",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    FilledTonalButton(
                        onClick = { showManualDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("add_manual_sight_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Log", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Celestial Fix Hero Card + Plotting Sheet
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            RoundedCornerShape(18.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = fixSolution?.methodLabel ?: "Awaiting Sights for Fix",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "$activeCount active LOP${if (activeCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (fixSolution != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "CALCULATED LATITUDE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = AlmanacEngine.formatLat(fixSolution.latitudeDeg),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.5f°", fixSolution.latitudeDeg),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "CALCULATED LONGITUDE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = AlmanacEngine.formatLon(fixSolution.longitudeDeg),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.5f°", fixSolution.longitudeDeg),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Residual + Phone GPS comparison delta
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = String.format(Locale.US, "RMS Residual: %.1f nm", fixSolution.rmsResidualNm),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (liveState.phoneLocation.available) {
                                    val deltaNm = haversineNm(
                                        fixSolution.latitudeDeg,
                                        fixSolution.longitudeDeg,
                                        liveState.phoneLocation.latitude,
                                        liveState.phoneLocation.longitude
                                    )
                                    Text(
                                        text = String.format(Locale.US, "vs Phone GPS: %.1f nm", deltaNm),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Shoot 1 sight for a Line of Position (or Polaris latitude), or shoot 2+ bodies (e.g., Sun & Moon or two stars) to intersect a complete Latitude & Longitude fix.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        PlottingSheetCanvas(
                            drLatDeg = liveState.settings.drLatDeg,
                            drLonDeg = liveState.settings.drLonDeg,
                            fix = fixSolution,
                            phoneLatDeg = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else null,
                            phoneLonDeg = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else null
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            LegendDot("LOP", MaterialTheme.colorScheme.primary)
                            LegendDot("Celestial Fix △", MaterialTheme.colorScheme.secondary)
                            LegendDot("Phone GPS +", MaterialTheme.colorScheme.tertiary)
                            LegendDot("DR ○", MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Sight Database Header
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Sight Database (${sightsList.size} logged)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "20+ Sights Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Sights List State
            when (sightsState) {
                is SightsUiState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                is SightsUiState.Error -> {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = sightsState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                is SightsUiState.Success -> {
                    if (sightsState.sights.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                        RoundedCornerShape(16.dp)
                                    )
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Explore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text(
                                        text = "No Sights Recorded Yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Use the Camera Sextant tab to shoot dampened sights, or tap Log above. Each entry records body, Alt (Hs/Ho), Az, Almanac GHA/Dec, and your phone's GPS Lat & Lon.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(sightsState.sights, key = { it.id.ifBlank { it.observedAtEpochMs.toString() } }) { sight ->
                            SightRecordCard(
                                sight = sight,
                                formattedTime = utcFmt.format(Date(sight.observedAtEpochMs)),
                                onToggleInFix = { onToggleSightInFix(sight) },
                                onEditNotes = { editingSight = sight },
                                onDelete = { onDeleteSight(sight.id) }
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showManualDialog) {
        ManualSightDialog(
            standard = liveState.settings.almanacStandard,
            defaultBody = liveState.selectedBody,
            defaultAlt = liveState.altitudeCorrection.sextantAltDeg,
            defaultAz = liveState.sensor.azimuthDeg,
            onDismiss = { showManualDialog = false },
            onSave = { body, limb, alt, az, notes ->
                onLogManualSight(body, limb, alt, az, notes)
                showManualDialog = false
            }
        )
    }

    val currentEdit = editingSight
    if (currentEdit != null) {
        EditSightNotesDialog(
            sight = currentEdit,
            onDismiss = { editingSight = null },
            onSave = { newNotes ->
                onUpdateSightNotes(currentEdit.id, newNotes)
                editingSight = null
            }
        )
    }
}

@Composable
private fun SightRecordCard(
    sight: SightRecord,
    formattedTime: String,
    onToggleInFix: () -> Unit,
    onEditNotes: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (sight.includedInFix) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .testTag("sight_card_${sight.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = sight.includedInFix,
                        onCheckedChange = { onToggleInFix() },
                        modifier = Modifier.testTag("sight_fix_toggle_${sight.id}")
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${sight.bodyName} (${sight.limb})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = sight.almanacStandard,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row {
                    IconButton(onClick = onEditNotes) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = "Edit sight notes",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_sight_${sight.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Delete sight",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Core Sight Data: Alt (Hs & Ho), Azimuth, Almanac GHA/Dec
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DataCell("Alt (Ho)", AlmanacEngine.formatDegMin(sight.observedAltDeg))
                DataCell("Hs Raw", AlmanacEngine.formatDegMin(sight.sextantAltDeg))
                DataCell("Azimuth", String.format(Locale.US, "%05.1f°", sight.azimuthDeg))
                DataCell("Damp τ", String.format(Locale.US, "%.1fs", sight.dampingTauSec))
            }

            // Recorded Phone Latitude & Longitude at time of sight
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GpsFixed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (sight.phoneLocationAvailable) "PHONE GPS" else "PHONE / DR",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Text(
                    text = "${AlmanacEngine.formatLat(sight.phoneLat)}  •  ${AlmanacEngine.formatLon(sight.phoneLon)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (sight.notes.isNotBlank()) {
                Text(
                    text = "Note: ${sight.notes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DataCell(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualSightDialog(
    standard: AlmanacStandard,
    defaultBody: CelestialBody,
    defaultAlt: Double,
    defaultAz: Double,
    onDismiss: () -> Unit,
    onSave: (CelestialBody, ObservedLimb, Double, Double, String) -> Unit
) {
    var selectedBody by remember { mutableStateOf(defaultBody) }
    var expanded by remember { mutableStateOf(false) }
    var altText by remember { mutableStateOf(String.format(Locale.US, "%.2f", defaultAlt.coerceIn(0.0, 89.0))) }
    var azText by remember { mutableStateOf(String.format(Locale.US, "%.1f", defaultAz)) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Celestial Sight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = selectedBody.displayName(standard),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Celestial Body") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        AlmanacEngine.catalog.forEach { body ->
                            DropdownMenuItem(
                                text = { Text(body.displayName(standard)) },
                                onClick = {
                                    selectedBody = body
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = altText,
                    onValueChange = { altText = it },
                    label = { Text("Sextant Altitude Hs (deg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = azText,
                    onValueChange = { azText = it },
                    label = { Text("Azimuth Az (0–360°)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(200) },
                    label = { Text("Observation Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val alt = altText.toDoubleOrNull()?.coerceIn(0.0, 90.0) ?: 0.0
                    val az = azText.toDoubleOrNull() ?: 0.0
                    val limb = if (selectedBody.hasDiskLimb) ObservedLimb.LOWER else ObservedLimb.CENTER
                    onSave(selectedBody, limb, alt, az, notes)
                },
                modifier = Modifier.testTag("confirm_manual_sight_button")
            ) {
                Text("Save Sight")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditSightNotesDialog(
    sight: SightRecord,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var notes by remember { mutableStateOf(sight.notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notes — ${sight.bodyName}") },
        text = {
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it.take(200) },
                label = { Text("Navigator Notes") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onSave(notes) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun haversineNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val rNm = 3440.065
    val dLat = (lat2 - lat1) * PI / 180.0
    val dLon = (lon2 - lon1) * PI / 180.0
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) * sin(dLon / 2) * sin(dLon / 2)
    val c = 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    return rNm * c
}
