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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.data.FixSessionRecord
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import com.example.navigation.ManualAlmanacInputs
import com.example.navigation.ManualAlmanacResult
import com.example.navigation.ThreeBodyBiasFixSolution
import com.example.sensors.SightConfidenceTier
import com.example.ui.components.FarleyMotionControlCard
import com.example.ui.components.FarleyWorksheetCard
import com.example.ui.components.FixSessionDialog
import com.example.ui.components.PlottingSheetCanvas
import com.example.ui.components.ManualSightEntry
import com.example.ui.components.ReassignBodyDialog
import com.example.ui.theme.lopColorForIndex
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// The map & logbook screen! Shows your saved fix folders, draws your star lines
// crossing on a compass map, and lists every sight you took so you can edit or delete it.
@Composable
fun FixAndLogScreen(
    liveState: LiveSextantUiState,
    sightsState: SightsUiState,
    activeFixState: ActiveFixUiState,
    onSelectFixSession: (String) -> Unit,
    onCreateFixSession: (String, Boolean, Double, Double, Double, Double, String) -> Unit,
    onUpdateFixSession: (String, String, Boolean, Double, Double, Double, Double, String) -> Unit,
    onDeleteFixSession: (String) -> Unit,
    onApplyActiveFixMotion: (Boolean, Double, Double, Double, Double) -> Unit,
    onSyncActiveFixAssumedFromGps: () -> Unit,
    onToggleSightInFix: (SightRecord) -> Unit,
    onAssignSightToFix: (String, String) -> Unit,
    onUpdateSightNotes: (String, String) -> Unit,
    onReassignSightBody: (SightRecord, CelestialBody, ObservedLimb) -> Unit,
    onReassignSightCustomBody: (SightRecord, ManualSightEntry, ObservedLimb) -> Unit = { _, _, _ -> },
    onUpdateSightManualAlmanac: (SightRecord, ManualAlmanacInputs, ManualAlmanacResult) -> Unit,
    onDeleteSight: (String) -> Unit,
    onLogManualSight: (CelestialBody, ObservedLimb, Double, Double, String, Double) -> Unit
) {
    var showManualDialog by remember { mutableStateOf(false) }
    var showNewFixDialog by remember { mutableStateOf(false) }
    var editingFixSession by remember { mutableStateOf<FixSessionRecord?>(null) }
    var editingSight by remember { mutableStateOf<SightRecord?>(null) }
    var reassigningSight by remember { mutableStateOf<SightRecord?>(null) }

    val utcFmt = remember {
        SimpleDateFormat("MMM dd • HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    val fixSolution = activeFixState.fixSolution
    val sightsInActiveFix = activeFixState.sightsInActiveFix
    val activeCount = sightsInActiveFix.count { it.includedInFix }
    // Give each star line in the current fix its own matching color on the map and card list.
    val nightVisionRed = liveState.settings.nightVisionRed
    val lopColorBySightId = remember(fixSolution, nightVisionRed) {
        buildMap {
            fixSolution?.reductionsAtFix?.forEachIndexed { idx, red ->
                val key = red.sight.id.ifBlank { red.sight.observedAtEpochMs.toString() }
                put(key, lopColorForIndex(idx, nightVisionRed))
            }
        }
    }
    val activeAssumedLat = activeFixState.assumedLatDeg
    val activeAssumedLon = activeFixState.assumedLonDeg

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
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Celestial Fix & Logbook",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Farley \"Teacup\" Fix • Unlimited Cloud Fixes & Sights",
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

            // Scrollable row of saved Fix Session folders (plus a button to start a new one).
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (activeFixState.sessions.isEmpty()) {
                                "FIX SESSIONS (UNLIMITED)"
                            } else {
                                "FIX SESSIONS (${activeFixState.sessions.size} SAVED)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val currentSession = activeFixState.activeSession
                        if (currentSession != null) {
                            TextButton(
                                onClick = { editingFixSession = currentSession },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.testTag("edit_active_fix_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "Edit active fix session",
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit Fix", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "new_fix_button") {
                            AssistChip(
                                onClick = { showNewFixDialog = true },
                                label = { Text("New Fix") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Create new fix session",
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("new_fix_session_button")
                            )
                        }

                        items(activeFixState.sessions, key = { it.id }) { session ->
                            val count = activeFixState.sightCountByFixId[session.id] ?: 0
                            val runTag = if (session.runningFix && session.speedKnots > 0.0) " • Run" else ""
                            FilterChip(
                                selected = activeFixState.selectedFixId == session.id,
                                onClick = { onSelectFixSession(session.id) },
                                label = { Text("${session.name}$runTag ($count)") },
                                modifier = Modifier.testTag("fix_chip_${session.id}")
                            )
                        }

                        if (activeFixState.sessions.isEmpty() || activeFixState.unassignedSightCount > 0) {
                            item(key = "unassigned_fix_chip") {
                                val label = if (activeFixState.sessions.isEmpty()) {
                                    "Default Fix (${activeFixState.unassignedSightCount})"
                                } else {
                                    "Unassigned (${activeFixState.unassignedSightCount})"
                                }
                                FilterChip(
                                    selected = activeFixState.selectedFixId.isBlank(),
                                    onClick = { onSelectFixSession("") },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("fix_chip_unassigned")
                                )
                            }
                        }
                    }
                }
            }

            // Big hero card showing your solved Latitude & Longitude plus the compass plotting map.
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fixSolution?.methodLabel ?: "Awaiting Sights for Fix",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val sessionName = activeFixState.activeSession?.name ?: "Default Fix"
                                val modeInfo = if (activeFixState.runningFix && activeFixState.speedKnots > 0.0) {
                                    String.format(
                                        Locale.US,
                                        "%s • Running %.1f kt @ %05.1f°T",
                                        sessionName,
                                        activeFixState.speedKnots,
                                        activeFixState.trueCourseDeg
                                    )
                                } else {
                                    "$sessionName • Stationary"
                                }
                                Text(
                                    text = modeInfo,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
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
                                        text = "IMPROVED LATITUDE (LAT_I)",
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
                                        text = "IMPROVED LONGITUDE (LON_I)",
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
                                text = "Shoot 1 sight for a Line of Position (or Polaris latitude), or shoot 2–6+ bodies (stationary or while running) to solve Latitude & Longitude with Farley's equations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        PlottingSheetCanvas(
                            drLatDeg = activeFixState.assumedLatDeg,
                            drLonDeg = activeFixState.assumedLonDeg,
                            fix = fixSolution,
                            phoneLatDeg = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else null,
                            phoneLonDeg = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else null,
                            nightVisionRed = nightVisionRed
                        )

                        if (fixSolution != null && fixSolution.reductionsAtFix.isNotEmpty()) {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                itemsIndexed(fixSolution.reductionsAtFix) { idx, red ->
                                    val lopColor = lopColorForIndex(idx, nightVisionRed)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(lopColor, CircleShape)
                                        )
                                        Text(
                                            text = com.example.navigation.LimbDisplay.bodyTitle(
                                                bodyName = red.sight.bodyName.ifBlank { red.sight.bodyId },
                                                bodyId = red.sight.bodyId,
                                                limbCode = red.sight.limb,
                                                captureMode = red.sight.captureMode
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = lopColor
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            LegendDot("LOP ⟂→Body", MaterialTheme.colorScheme.primary)
                            LegendDot("Fix △", MaterialTheme.colorScheme.secondary)
                            LegendDot("GPS +", MaterialTheme.colorScheme.tertiary)
                            LegendDot("AP ○", MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Controls for standing still vs. sailing along (Running Fix) and your starting guess spot.
            item {
                FarleyMotionControlCard(
                    runningFix = activeFixState.runningFix,
                    speedKnots = activeFixState.speedKnots,
                    trueCourseDeg = activeFixState.trueCourseDeg,
                    assumedLatDeg = activeFixState.assumedLatDeg,
                    assumedLonDeg = activeFixState.assumedLonDeg,
                    phoneGpsAvailable = liveState.phoneLocation.available,
                    onApplyMotion = onApplyActiveFixMotion,
                    onUseGpsForAssumed = onSyncActiveFixAssumedFromGps
                )
            }

            // Optional 3-Body Simultaneous Bias-Solve hook (ΔLat, ΔLon, Δb) when 3+ sights are logged.
            val threeBodySol = activeFixState.threeBodyBiasSolution
            if (threeBodySol != null) {
                item {
                    ThreeBodyBiasCard(solution = threeBodySol)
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
                                text = "Sights in Fix (${sightsInActiveFix.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${activeFixState.totalSightCount} total • Unlimited",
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
                    if (sightsInActiveFix.isEmpty()) {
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
                                        text = "No Sights in This Fix Yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Shoot dampened sights from the Sextant tab or tap Log above — new sights are automatically saved to this active Fix Session.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            sightsInActiveFix,
                            key = { it.id.ifBlank { it.observedAtEpochMs.toString() } }
                        ) { sight ->
                            val reduction = remember(
                                sight.id,
                                sight.observedAltDeg,
                                sight.ghaDeg,
                                sight.decDeg,
                                activeAssumedLat,
                                activeAssumedLon
                            ) {
                                CelestialFixSolver.reduceSight(
                                    sight = sight,
                                    assumedLatDeg = activeAssumedLat,
                                    assumedLonDeg = activeAssumedLon
                                )
                            }
                            val sightKey = sight.id.ifBlank { sight.observedAtEpochMs.toString() }
                            SightRecordCard(
                                sight = sight,
                                formattedTime = utcFmt.format(Date(sight.observedAtEpochMs)),
                                tMidFormatted = sight.tMidEpochMs?.let { utcFmt.format(Date(it)) },
                                nightVisionRed = nightVisionRed,
                                offsetNm = reduction.interceptNm,
                                calculatedZnDeg = reduction.trueAzimuthDeg,
                                lopColor = lopColorBySightId[sightKey],
                                availableSessions = activeFixState.sessions,
                                onToggleInFix = { onToggleSightInFix(sight) },
                                onAssignToFix = { targetFixId -> onAssignSightToFix(sight.id, targetFixId) },
                                onReassignBody = { reassigningSight = sight },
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

    if (showNewFixDialog) {
        val nextNum = activeFixState.sessions.size + 1
        val defaultLat = if (liveState.phoneLocation.available) {
            liveState.phoneLocation.latitude
        } else {
            liveState.settings.drLatDeg
        }
        val defaultLon = if (liveState.phoneLocation.available) {
            liveState.phoneLocation.longitude
        } else {
            liveState.settings.drLonDeg
        }
        FixSessionDialog(
            existingSession = null,
            defaultName = "Fix #$nextNum",
            defaultLatDeg = defaultLat,
            defaultLonDeg = defaultLon,
            onDismiss = { showNewFixDialog = false },
            onSave = { name, running, spd, crs, lat, lon, notes ->
                onCreateFixSession(name, running, spd, crs, lat, lon, notes)
                showNewFixDialog = false
            }
        )
    }

    val sessionToEdit = editingFixSession
    if (sessionToEdit != null) {
        FixSessionDialog(
            existingSession = sessionToEdit,
            defaultName = sessionToEdit.name,
            defaultLatDeg = sessionToEdit.assumedLatDeg,
            defaultLonDeg = sessionToEdit.assumedLonDeg,
            onDismiss = { editingFixSession = null },
            onDelete = {
                onDeleteFixSession(sessionToEdit.id)
                editingFixSession = null
            },
            onSave = { name, running, spd, crs, lat, lon, notes ->
                onUpdateFixSession(sessionToEdit.id, name, running, spd, crs, lat, lon, notes)
                editingFixSession = null
            }
        )
    }

    if (showManualDialog) {
        ManualSightDialog(
            standard = liveState.settings.almanacStandard,
            defaultBody = liveState.selectedBody,
            defaultAlt = liveState.altitudeCorrection.sextantAltDeg,
            defaultAz = liveState.calibratedDampedAzimuthDeg,
            onDismiss = { showManualDialog = false },
            onSave = { body, limb, alt, az, notes, minsAgo ->
                onLogManualSight(body, limb, alt, az, notes, minsAgo)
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

    val currentReassign = reassigningSight
    if (currentReassign != null) {
        ReassignBodyDialog(
            sight = currentReassign,
            assumedLatDeg = activeAssumedLat,
            assumedLonDeg = activeAssumedLon,
            onDismiss = { reassigningSight = null },
            onConfirm = { newBody, newLimb ->
                onReassignSightBody(currentReassign, newBody, newLimb)
                reassigningSight = null
            },
            onConfirmManual = { entry, limb ->
                onReassignSightCustomBody(currentReassign, entry, limb)
                reassigningSight = null
            }
        )
    }

}

// One saved star/planet sight card with quick buttons to check it in/out of the fix,
// move it, swap its body, open the Manual Almanac form, edit notes, or delete it.
@Composable
private fun SightRecordCard(
    sight: SightRecord,
    formattedTime: String,
    tMidFormatted: String?,
    nightVisionRed: Boolean,
    offsetNm: Double,
    calculatedZnDeg: Double,
    lopColor: androidx.compose.ui.graphics.Color?,
    availableSessions: List<FixSessionRecord>,
    onToggleInFix: () -> Unit,
    onAssignToFix: (String) -> Unit,
    onReassignBody: () -> Unit,
    onEditNotes: () -> Unit,
    onDelete: () -> Unit
) {
    var moveMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = when {
                    lopColor != null -> lopColor.copy(alpha = 0.65f)
                    sight.includedInFix -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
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
                            if (lopColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(lopColor, CircleShape)
                                )
                            }
                            Text(
                                text = com.example.navigation.LimbDisplay.bodyTitle(
                                    bodyName = sight.bodyName,
                                    bodyId = sight.bodyId,
                                    limbCode = sight.limb,
                                    captureMode = sight.captureMode
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("sight_limb_${sight.id}")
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
                            if (sight.bodyId.equals(SextantViewModel.UNIDENTIFIED_BODY_ID, ignoreCase = true)) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.border(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.75f),
                                        RoundedCornerShape(6.dp)
                                    )
                                ) {
                                    Text(
                                        text = "NEEDS ID",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("needs_id_badge_${sight.id}")
                                    )
                                }
                            }
                            if (sight.manualAlmanac.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "MANUAL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            // Lifeboat-Grade confidence badge (HIGH / MEDIUM / LOW / RE-SHOOT).
                            val tier = SightConfidenceTier.fromCode(sight.confidenceTier)
                                ?: SightConfidenceTier.LOW
                            val badgeColor = confidenceBadgeColor(tier, nightVisionRed)
                            Surface(
                                color = badgeColor.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.border(
                                    0.8.dp,
                                    badgeColor.copy(alpha = 0.65f),
                                    RoundedCornerShape(6.dp)
                                )
                            ) {
                                Text(
                                    text = if (sight.confidenceTier.isNotBlank()) tier.displayLabel else "UNVERIFIED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("confidence_badge_${sight.id}")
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
                    if (availableSessions.isNotEmpty()) {
                        Box {
                            IconButton(
                                onClick = { moveMenuExpanded = true },
                                modifier = Modifier.testTag("move_sight_${sight.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DriveFileMove,
                                    contentDescription = "Move sight to another fix",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = moveMenuExpanded,
                                onDismissRequest = { moveMenuExpanded = false }
                            ) {
                                availableSessions.forEach { session ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (sight.fixId == session.id) "✓ ${session.name}" else session.name
                                            )
                                        },
                                        onClick = {
                                            onAssignToFix(session.id)
                                            moveMenuExpanded = false
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (sight.fixId.isBlank()) "✓ Unassigned" else "Unassigned"
                                        )
                                    },
                                    onClick = {
                                        onAssignToFix("")
                                        moveMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onReassignBody,
                        modifier = Modifier.testTag("reassign_body_${sight.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapHoriz,
                            contentDescription = "Change celestial body",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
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

            // Core Sight Data: Alt (Ho), Alt (Ha), Azimuth, Offset (nm from AP)
            val offsetLabel = if (abs(offsetNm) >= 1000.0) {
                String.format(Locale.US, "%+.0f nm", offsetNm)
            } else {
                String.format(Locale.US, "%+.1f nm", offsetNm)
            }
            val offsetColor = when {
                abs(offsetNm) > 60.0 -> MaterialTheme.colorScheme.error
                abs(offsetNm) <= 15.0 -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            }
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
                DataCell("Alt (Ha)", AlmanacEngine.formatDegMin(sight.sextantAltDeg))
                DataCell("Zn (Calc)", String.format(Locale.US, "%05.1f°", calculatedZnDeg))
                val sightLimb = com.example.navigation.LimbDisplay.savedSightLabel(
                    bodyId = sight.bodyId,
                    limbCode = sight.limb,
                    captureMode = sight.captureMode
                )
                if (sightLimb != null) {
                    DataCell("Limb", sightLimb)
                }
                DataCell("Offset", offsetLabel, valueColor = offsetColor)
            }

            // Lifeboat-Grade A–B–A diagnostics readout (θA, θB, θA', Δflip, drift_AA, σ, t_mid UTC).
            if (sight.thetaADeg != null || sight.sigmaArcMin != null || sight.captureMode.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val modeText = when {
                            sight.captureMode == "ABA" && sight.thetaAPrimeDeg == null -> "A–B 2-PT"
                            sight.captureMode == "ABA" -> "A–B–A 3-PT"
                            else -> sight.captureMode.ifBlank { "LEGACY" }
                        }
                        val sigmaText = sight.sigmaArcMin?.let { String.format(Locale.US, "σ %.1f'", it) } ?: "σ —"
                        val quietText = sight.quietSamples?.let { " • $it quiet" } ?: ""
                        Text(
                            text = "$modeText • $sigmaText$quietText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (sight.thetaADeg != null && sight.thetaBDeg != null && sight.thetaAPrimeDeg != null) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "θA %.2f° • θB %.2f° • θA' %.2f° • Δflip %+.1f' • drift %+.1f'",
                                    sight.thetaADeg,
                                    sight.thetaBDeg,
                                    sight.thetaAPrimeDeg,
                                    sight.deltaFlipArcMin ?: 0.0,
                                    sight.driftAAArcMin ?: 0.0
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (sight.thetaADeg != null && sight.thetaBDeg != null) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "θA %.2f° • θB %.2f° • Δflip %+.1f' • (no A' drift check)",
                                    sight.thetaADeg,
                                    sight.thetaBDeg,
                                    sight.deltaFlipArcMin ?: 0.0
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (tMidFormatted != null) {
                            Text(
                                text = "t_mid: $tMidFormatted",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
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

// Small label + value block inside each sight card.
@Composable
private fun DataCell(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor
        )
    }
}

// Displays the 3-body simultaneous linearized least-squares solve for (ΔLat, ΔLon, Δb).
@Composable
private fun ThreeBodyBiasCard(solution: ThreeBodyBiasFixSolution) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                RoundedCornerShape(14.dp)
            )
            .testTag("three_body_bias_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "3-Body Simultaneous Bias Solve",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = if (solution.converged) "CONVERGED" else "STANDBY",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (solution.converged) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = solution.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (solution.converged) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DataCell("Δb (Bias)", String.format(Locale.US, "%+.1f'", solution.deltaBiasArcMin), MaterialTheme.colorScheme.primary)
                    DataCell("ΔLat", String.format(Locale.US, "%+.1f'", solution.deltaLatDeg * 60.0))
                    DataCell("ΔLon", String.format(Locale.US, "%+.1f'", solution.deltaLonDeg * 60.0))
                    DataCell("RMS", String.format(Locale.US, "%.1f'", solution.rmsResidualArcMin))
                }
            }
        }
    }
}

private fun confidenceBadgeColor(
    tier: SightConfidenceTier,
    nightVisionRed: Boolean
): androidx.compose.ui.graphics.Color = when {
    nightVisionRed -> when (tier) {
        SightConfidenceTier.HIGH -> androidx.compose.ui.graphics.Color(0xFFFF8A65)
        SightConfidenceTier.MEDIUM -> androidx.compose.ui.graphics.Color(0xFFFF5247)
        SightConfidenceTier.LOW -> androidx.compose.ui.graphics.Color(0xFFD92B20)
    }
    else -> when (tier) {
        SightConfidenceTier.HIGH -> androidx.compose.ui.graphics.Color(0xFF34D399)
        SightConfidenceTier.MEDIUM -> androidx.compose.ui.graphics.Color(0xFFF2B84B)
        SightConfidenceTier.LOW -> androidx.compose.ui.graphics.Color(0xFFFF6B5B)
    }
}

// Small colored key word shown under the compass plotting map.
@Composable
private fun LegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color
    )
}

// Popup box for typing in a sight by hand (for example from a real brass sextant).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualSightDialog(
    standard: AlmanacStandard,
    defaultBody: CelestialBody,
    defaultAlt: Double,
    defaultAz: Double,
    onDismiss: () -> Unit,
    onSave: (CelestialBody, ObservedLimb, Double, Double, String, Double) -> Unit
) {
    var selectedBody by remember { mutableStateOf(defaultBody) }
    var expanded by remember { mutableStateOf(false) }
    var altText by remember { mutableStateOf(String.format(Locale.US, "%.2f", defaultAlt.coerceIn(0.0, 89.0))) }
    var minsAgoText by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }
    var selectedLimb by remember { mutableStateOf(if (defaultBody.hasDiskLimb) ObservedLimb.LOWER else ObservedLimb.CENTER) }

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
                if (selectedBody.hasDiskLimb) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ObservedLimb.entries.forEach { limb ->
                            FilterChip(
                                selected = selectedLimb == limb,
                                onClick = { selectedLimb = limb },
                                label = { Text(limb.label(standard)) },
                                modifier = Modifier.testTag("manual_limb_${limb.code.lowercase()}")
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = altText,
                    onValueChange = { altText = it },
                    label = { Text("Apparent Altitude Ha (deg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Zn is calculated automatically from the body, UTC time, and your assumed position.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = minsAgoText,
                    onValueChange = { minsAgoText = it },
                    label = { Text("Minutes Ago (0 = Now, for Running Fix)") },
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
                    val minsAgo = minsAgoText.toDoubleOrNull()?.coerceIn(0.0, 1440.0) ?: 0.0
                    val limb = if (selectedBody.hasDiskLimb) selectedLimb else ObservedLimb.CENTER
                    onSave(selectedBody, limb, alt, defaultAz, notes, minsAgo)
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

// Simple popup box to add or edit your own notes on a saved sight.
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

// Finds the shortest distance in nautical miles between two spots on a round Earth.
private fun haversineNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val rNm = 3440.065
    val dLat = (lat2 - lat1) * PI / 180.0
    val dLon = (lon2 - lon1) * PI / 180.0
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) * sin(dLon / 2) * sin(dLon / 2)
    val c = 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    return rNm * c
}
