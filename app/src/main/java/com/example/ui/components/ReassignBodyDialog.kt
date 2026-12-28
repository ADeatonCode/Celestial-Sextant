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
import kotlin.math.sin

// One star or planet option with how close it was to where the camera pointed.
private data class ReassignBodyCandidate(
    val body: CelestialBody,
    val hcDeg: Double,
    val znDeg: Double,
    val angularSepDeg: Double,
    val deltaAltDeg: Double
)

// Popup that lets you switch a saved sight to a different star or planet.
// It sorts the whole sky list so the closest match at that exact time appears at the top!
@Composable
fun ReassignBodyDialog(
    sight: SightRecord,
    assumedLatDeg: Double,
    assumedLonDeg: Double,
    onDismiss: () -> Unit,
    onConfirm: (CelestialBody, ObservedLimb) -> Unit,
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
    // and sort from closest to farthest from where you pointed.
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
        AlmanacEngine.catalog.map { body ->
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
        }.sortedBy { it.angularSepDeg }
    }

    val bestCandidateId = rankedCandidates.firstOrNull()?.body?.id
    val isUnidentified = sight.bodyId.equals("UNIDENTIFIED", ignoreCase = true)
    var selectedBody by remember(sight.id) {
        mutableStateOf(
            if (isUnidentified) {
                rankedCandidates.firstOrNull()?.body ?: AlmanacEngine.catalog.first()
            } else {
                AlmanacEngine.bodyById(sight.bodyId)
            }
        )
    }
    var selectedLimb by remember(sight.id) {
        mutableStateOf(ObservedLimb.fromCode(sight.limb))
    }
    var searchQuery by remember(sight.id) { mutableStateOf("") }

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
                    } • Ranked by sky match at sight UTC",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        .height(270.dp)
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
        },
        confirmButton = {
            Button(
                onClick = {
                    val effectiveLimb = if (selectedBody.hasDiskLimb) selectedLimb else ObservedLimb.CENTER
                    onConfirm(selectedBody, effectiveLimb)
                },
                modifier = Modifier.testTag("confirm_reassign_body_button")
            ) {
                Text(confirmButtonText)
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
