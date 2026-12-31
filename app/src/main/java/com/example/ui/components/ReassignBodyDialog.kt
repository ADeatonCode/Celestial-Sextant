package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// One star or planet option with how close it was to where the camera pointed.
internal data class ReassignBodyCandidate(
    val body: CelestialBody,
    val hcDeg: Double,
    val znDeg: Double,
    val angularSepDeg: Double,
    val deltaAltDeg: Double
) {
    val isAboveHorizon: Boolean get() = hcDeg >= -1.0
}

/**
 * Validated manual entry for a custom object outside the 64-body CN catalog.
 */
data class ManualSightEntry(
    val bodyName: String,
    val ghaDeg: Double,
    val decDeg: Double
)

/**
 * Sorts above-horizon candidates ahead of below-horizon ones so a below-horizon body
 * can never steal the "Closest" badge from a genuinely visible star or planet.
 */
internal fun sortReassignCandidates(candidates: List<ReassignBodyCandidate>): List<ReassignBodyCandidate> =
    candidates.sortedWith(
        compareBy<ReassignBodyCandidate>(
            { if (it.isAboveHorizon) 0 else 1 },
            { it.angularSepDeg }
        )
    )

/**
 * Parses and validates manual Name + GHA (° / ′) + Dec (N/S ° / ′) inputs.
 * Returns either a valid [ManualSightEntry] or an error message string.
 */
internal fun parseManualSightEntry(
    name: String,
    ghaDegText: String,
    ghaMinText: String,
    decDegText: String,
    decMinText: String,
    decIsSouth: Boolean
): Pair<ManualSightEntry?, String?> {
    val trimmedName = name.trim().take(60)
    if (trimmedName.isEmpty()) return null to "Enter an object name (e.g. Mercury)."

    val ghaDeg = ghaDegText.trim().toIntOrNull()
        ?: return null to "Enter whole GHA degrees (0–359)."
    if (ghaDeg !in 0..359) return null to "GHA degrees must be 0–359."

    val ghaMin = ghaMinText.trim().ifEmpty { "0" }.toDoubleOrNull()
        ?: return null to "Enter valid GHA minutes (0–59.9)."
    if (ghaMin < 0.0 || ghaMin >= 60.0) return null to "GHA minutes must be 0–59.9."

    val decAbsDeg = decDegText.trim().toIntOrNull()
        ?: return null to "Enter whole Dec degrees (0–90)."
    if (decAbsDeg !in 0..90) return null to "Dec degrees must be 0–90."

    val decMin = decMinText.trim().ifEmpty { "0" }.toDoubleOrNull()
        ?: return null to "Enter valid Dec minutes (0–59.9)."
    if (decMin < 0.0 || decMin >= 60.0) return null to "Dec minutes must be 0–59.9."
    if (decAbsDeg == 90 && decMin > 0.0) return null to "Dec cannot exceed 90°."

    val totalGha = AlmanacEngine.normalizeDegrees(ghaDeg + ghaMin / 60.0)
    val absDec = (decAbsDeg + decMin / 60.0).coerceIn(0.0, 90.0)
    val signedDec = if (decIsSouth) -absDec else absDec
    return ManualSightEntry(
        bodyName = trimmedName,
        ghaDeg = totalGha,
        decDeg = signedDec
    ) to null
}

// Popup that lets you switch a saved sight to a different star/planet OR enter custom GHA/Dec manually.
// Above-horizon bodies are always ranked ahead of below-horizon bodies at that exact sight UTC.
@Composable
fun ReassignBodyDialog(
    sight: SightRecord,
    assumedLatDeg: Double,
    assumedLonDeg: Double,
    onDismiss: () -> Unit,
    onConfirm: (CelestialBody, ObservedLimb) -> Unit,
    onConfirmManual: ((ManualSightEntry, ObservedLimb) -> Unit)? = null,
    titleText: String = "Change Sight Body",
    confirmButtonText: String = "Reassign & Re-Reduce",
    dismissButtonText: String = "Cancel"
) {
    val standard = remember(sight.almanacStandard) {
        AlmanacStandard.fromCode(sight.almanacStandard)
    }
    val refLat = if (sight.phoneLocationAvailable) sight.phoneLat else assumedLatDeg
    val refLon = if (sight.phoneLocationAvailable) sight.phoneLon else assumedLonDeg

    // Check where every star/planet in the catalog was at the sight's exact UTC time,
    // sorting visible (above-horizon) bodies first from closest to farthest.
    val rankedCandidates = remember(
        sight.id,
        sight.observedAtEpochMs,
        sight.sextantAltDeg,
        sight.azimuthDeg,
        refLat,
        refLon,
        standard
    ) {
        val alt1 = sight.sextantAltDeg * PI / 180.0
        val raw = AlmanacEngine.catalog.map { body ->
            val ephem = AlmanacEngine.computeEphemeris(body, sight.observedAtEpochMs, standard)
            val (_, hcDeg, znDeg) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg
            )
            val apparentAltDeg = AlmanacEngine.apparentSkyAltitudeDeg(hcDeg, ephem, standard)
            val alt2 = apparentAltDeg * PI / 180.0
            val dAz = (znDeg - sight.azimuthDeg) * PI / 180.0
            val cosSep = (sin(alt1) * sin(alt2) + cos(alt1) * cos(alt2) * cos(dAz))
                .coerceIn(-1.0, 1.0)
            val sepDeg = acos(cosSep) * 180.0 / PI
            ReassignBodyCandidate(
                body = body,
                hcDeg = hcDeg,
                znDeg = znDeg,
                angularSepDeg = sepDeg,
                deltaAltDeg = abs(apparentAltDeg - sight.sextantAltDeg)
            )
        }
        sortReassignCandidates(raw)
    }

    val bestCandidateId = rankedCandidates.firstOrNull { it.isAboveHorizon }?.body?.id
    val isUnidentified = sight.bodyId.equals("UNIDENTIFIED", ignoreCase = true)
    var useManualEntry by remember(sight.id) {
        mutableStateOf(onConfirmManual != null && sight.bodyId.equals("CUSTOM", ignoreCase = true))
    }
    var selectedBody by remember(sight.id) {
        mutableStateOf(
            if (isUnidentified) {
                rankedCandidates.firstOrNull { it.isAboveHorizon }?.body
                    ?: rankedCandidates.firstOrNull()?.body
                    ?: AlmanacEngine.catalog.first()
            } else {
                AlmanacEngine.bodyById(sight.bodyId)
            }
        )
    }
    var selectedLimb by remember(sight.id) {
        mutableStateOf(ObservedLimb.fromCode(sight.limb))
    }
    var searchQuery by remember(sight.id) { mutableStateOf("") }

    // Manual GHA/Dec entry state (pre-filled when editing an already-identified/custom sight).
    val initGhaDeg = floor(AlmanacEngine.normalizeDegrees(sight.ghaDeg)).toInt()
    val initGhaMin = (AlmanacEngine.normalizeDegrees(sight.ghaDeg) - initGhaDeg) * 60.0
    val initDecIsSouth = sight.decDeg < 0.0
    val initDecAbs = abs(sight.decDeg)
    val initDecDeg = floor(initDecAbs).toInt()
    val initDecMin = (initDecAbs - initDecDeg) * 60.0
    var manualName by remember(sight.id) {
        mutableStateOf(if (isUnidentified) "" else sight.bodyName)
    }
    var manualGhaDeg by remember(sight.id) {
        mutableStateOf(if (isUnidentified) "" else initGhaDeg.toString())
    }
    var manualGhaMin by remember(sight.id) {
        mutableStateOf(if (isUnidentified) "" else String.format(Locale.US, "%.1f", initGhaMin))
    }
    var manualDecDeg by remember(sight.id) {
        mutableStateOf(if (isUnidentified) "" else initDecDeg.toString())
    }
    var manualDecMin by remember(sight.id) {
        mutableStateOf(if (isUnidentified) "" else String.format(Locale.US, "%.1f", initDecMin))
    }
    var manualDecIsSouth by remember(sight.id) {
        mutableStateOf(if (isUnidentified) false else initDecIsSouth)
    }

    val (parsedManual, manualError) = remember(
        manualName, manualGhaDeg, manualGhaMin, manualDecDeg, manualDecMin, manualDecIsSouth
    ) {
        parseManualSightEntry(
            name = manualName,
            ghaDegText = manualGhaDeg,
            ghaMinText = manualGhaMin,
            decDegText = manualDecDeg,
            decMinText = manualDecMin,
            decIsSouth = manualDecIsSouth
        )
    }

    val manualPreview = remember(parsedManual, refLat, refLon, sight.observedAltDeg) {
        parsedManual?.let { entry ->
            val (_, hcDeg, znDeg) = CelestialFixSolver.computeHcAndZn(
                latDeg = refLat,
                lonDeg = refLon,
                ghaDeg = entry.ghaDeg,
                decDeg = entry.decDeg
            )
            val interceptNm = (sight.observedAltDeg - hcDeg) * 60.0
            Triple(hcDeg, znDeg, interceptNm)
        }
    }

    // Filter the sorted list as the user types a name, nickname, or star number.
    val filteredCandidates = remember(rankedCandidates, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            rankedCandidates
        } else {
            val cleanedNum = q.removePrefix("#")
            rankedCandidates.filter { c ->
                c.body.englishName.contains(q, ignoreCase = true) ||
                    c.body.frenchName.contains(q, ignoreCase = true) ||
                    c.body.bayerName.contains(q, ignoreCase = true) ||
                    c.body.id.contains(q, ignoreCase = true) ||
                    (c.body.almanacNumber != null && c.body.almanacNumber.toString() == cleanedNum)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Recorded Ha ${AlmanacEngine.formatDegMin(sight.sextantAltDeg)} • Zn ${
                        String.format(Locale.US, "%05.1f°", sight.azimuthDeg)
                    } • At sight UTC",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onConfirmManual != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !useManualEntry,
                            onClick = { useManualEntry = false },
                            label = { Text("Search CN (${AlmanacEngine.catalog.size})") },
                            modifier = Modifier.testTag("reassign_mode_catalog")
                        )
                        FilterChip(
                            selected = useManualEntry,
                            onClick = { useManualEntry = true },
                            label = { Text("Manual Entry") },
                            modifier = Modifier.testTag("reassign_mode_manual")
                        )
                    }
                }

                if (useManualEntry && onConfirmManual != null) {
                    Text(
                        text = "Enter Almanac GHA & Dec for objects outside the 64 CN bodies (e.g. Mercury or a comet).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("Object name") },
                        placeholder = { Text("Mercury, Comet, Star...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_entry_name_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualGhaDeg,
                            onValueChange = { manualGhaDeg = it.filter { ch -> ch.isDigit() } },
                            label = { Text("GHA °") },
                            placeholder = { Text("0–359") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_entry_gha_deg")
                        )
                        OutlinedTextField(
                            value = manualGhaMin,
                            onValueChange = { manualGhaMin = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("GHA ′") },
                            placeholder = { Text("0.0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_entry_gha_min")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !manualDecIsSouth,
                            onClick = { manualDecIsSouth = false },
                            label = { Text("N") },
                            modifier = Modifier.testTag("manual_entry_dec_n")
                        )
                        FilterChip(
                            selected = manualDecIsSouth,
                            onClick = { manualDecIsSouth = true },
                            label = { Text("S") },
                            modifier = Modifier.testTag("manual_entry_dec_s")
                        )
                        OutlinedTextField(
                            value = manualDecDeg,
                            onValueChange = { manualDecDeg = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Dec °") },
                            placeholder = { Text("0–90") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_entry_dec_deg")
                        )
                        OutlinedTextField(
                            value = manualDecMin,
                            onValueChange = { manualDecMin = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Dec ′") },
                            placeholder = { Text("0.0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_entry_dec_min")
                        )
                    }
                    if (manualError != null && (manualName.isNotEmpty() || manualGhaDeg.isNotEmpty() || manualDecDeg.isNotEmpty())) {
                        Text(
                            text = manualError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (manualPreview != null) {
                        val (hc, zn, interceptNm) = manualPreview
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Preview: Hc ${AlmanacEngine.formatDegMin(hc)} • Zn ${
                                    String.format(Locale.US, "%05.1f°", zn)
                                } • Ho−Hc ${String.format(Locale.US, "%+.1f nm", interceptNm)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search Jupiter, Sirius, #25...") },
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Search celestial bodies",
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("clear_reassign_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear search",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reassign_body_search_input")
                    )

                    if (selectedBody.hasDiskLimb) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Limb:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ObservedLimb.entries.forEach { limb ->
                                FilterChip(
                                    selected = selectedLimb == limb,
                                    onClick = { selectedLimb = limb },
                                    label = { Text(limb.label(standard)) },
                                    modifier = Modifier.testTag("reassign_limb_${limb.code}")
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .testTag("reassign_body_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(
                            items = filteredCandidates,
                            key = { _, item -> item.body.id }
                        ) { _, candidate ->
                            val isSelected = selectedBody.id == candidate.body.id
                            val isCurrent = sight.bodyId.equals(candidate.body.id, ignoreCase = true)
                            val isBestMatch = candidate.body.id == bestCandidateId

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                    }
                                ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    selectedBody = candidate.body
                                    selectedLimb = if (candidate.body.hasDiskLimb) {
                                        if (sight.bodyId.equals(candidate.body.id, ignoreCase = true)) {
                                            ObservedLimb.fromCode(sight.limb)
                                        } else {
                                            ObservedLimb.LOWER
                                        }
                                    } else {
                                        ObservedLimb.CENTER
                                    }
                                }
                                .testTag("reassign_candidate_${candidate.body.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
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
                                            text = candidate.body.displayName(standard),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected || isBestMatch) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Medium
                                            },
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isBestMatch && candidate.hcDeg >= -1.0) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "Closest",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (isCurrent) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "Current",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    val subtitle = buildString {
                                        if (candidate.body.category == BodyCategory.SOLAR_SYSTEM) {
                                            append("Solar System")
                                        } else if (candidate.body.almanacNumber != null) {
                                            append("#${candidate.body.almanacNumber} ${candidate.body.bayerName}")
                                        } else {
                                            append(candidate.body.bayerName)
                                        }
                                        append(" • Hc ")
                                        append(AlmanacEngine.formatDegMin(candidate.hcDeg))
                                        append(" • Zn ")
                                        append(String.format(Locale.US, "%03.0f°", candidate.znDeg))
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.size(6.dp))

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (candidate.hcDeg < -1.0) {
                                            "Below"
                                        } else {
                                            String.format(Locale.US, "%.1f°", candidate.angularSepDeg)
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when {
                                            candidate.hcDeg < -1.0 -> MaterialTheme.colorScheme.outline
                                            candidate.angularSepDeg <= 5.0 -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Text(
                                        text = String.format(Locale.US, "Δh %.1f°", candidate.deltaAltDeg),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (useManualEntry && onConfirmManual != null) {
                        val entry = parsedManual ?: return@Button
                        onConfirmManual(entry, ObservedLimb.CENTER)
                    } else {
                        val effectiveLimb = if (selectedBody.hasDiskLimb) selectedLimb else ObservedLimb.CENTER
                        onConfirm(selectedBody, effectiveLimb)
                    }
                },
                enabled = if (useManualEntry && onConfirmManual != null) parsedManual != null else true,
                modifier = Modifier.testTag("confirm_reassign_body_button")
            ) {
                Text(if (useManualEntry && onConfirmManual != null) "Save Manual" else confirmButtonText)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_reassign_body_button")
            ) {
                Text(dismissButtonText)
            }
        }
    )
}
