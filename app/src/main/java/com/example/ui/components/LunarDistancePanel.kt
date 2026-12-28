package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.data.SightRecord
import com.example.navigation.LunarDistanceSolver
import com.example.navigation.LunarLimb
import com.example.ui.LiveSextantUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Interactive Lunar Distance (Lunars) planner, distance clearer, and GMT/watch-error solver
 * embedded inside the Almanac tab so all 6 bottom navigation tabs stay clean.
 */
@Composable
fun LunarDistancePanel(
    liveState: LiveSextantUiState,
    activeFixSights: List<SightRecord> = emptyList(),
    onAimBody: (com.example.almanac.CelestialBody) -> Unit
) {
    val standard = liveState.settings.almanacStandard
    val refLat = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else liveState.settings.drLatDeg
    val refLon = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else liveState.settings.drLonDeg
    val epochBucket = liveState.utcEpochMs / 10_000L // refresh predictions every 10 seconds

    val candidates = remember(epochBucket, standard, refLat, refLon) {
        LunarDistanceSolver.rankLunarCandidates(
            utcEpochMs = liveState.utcEpochMs,
            standard = standard,
            observerLatDeg = refLat,
            observerLonDeg = refLon,
            temperatureCelsius = liveState.settings.temperatureCelsius,
            pressureHpa = liveState.settings.pressureHpa,
            observerElevationMeters = liveState.settings.observerElevationMeters,
            maxResults = 16
        )
    }

    var selectedCompanionId by remember { mutableStateOf(candidates.firstOrNull()?.body?.id ?: "SUN") }
    val selectedCandidate = remember(candidates, selectedCompanionId) {
        candidates.firstOrNull { it.body.id == selectedCompanionId } ?: candidates.firstOrNull()
    }
    val selectedCompanion = remember(selectedCandidate, selectedCompanionId) {
        selectedCandidate?.body ?: AlmanacEngine.bodyById(selectedCompanionId)
    }

    var moonLimb by remember { mutableStateOf(LunarLimb.NEAR) }
    var companionLimb by remember { mutableStateOf(LunarLimb.NEAR) }
    var measuredDsText by remember { mutableStateOf("") }
    var moonHaText by remember { mutableStateOf("") }
    var compHaText by remember { mutableStateOf("") }
    var lockedEpochMs by remember { mutableStateOf<Long?>(null) }
    var hasInitializedInputs by remember { mutableStateOf(false) }

    val bestPair = remember(activeFixSights) {
        LunarDistanceSolver.findBestSightPair(activeFixSights)
    }

    val livePrediction = remember(epochBucket, selectedCompanion.id, standard, refLat, refLon, moonLimb, companionLimb) {
        val (appCenterLd, moonHa, compHa) = LunarDistanceSolver.computeApparentLunarDistanceDeg(
            companion = selectedCompanion,
            utcEpochMs = liveState.utcEpochMs,
            standard = standard,
            observerLatDeg = refLat,
            observerLonDeg = refLon,
            temperatureCelsius = liveState.settings.temperatureCelsius,
            pressureHpa = liveState.settings.pressureHpa,
            observerElevationMeters = liveState.settings.observerElevationMeters
        )
        val moonEphem = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MOON"), liveState.utcEpochMs, standard)
        val compEphem = AlmanacEngine.computeEphemeris(selectedCompanion, liveState.utcEpochMs, standard)
        val moonSdDeg = AlmanacEngine.computeMoonSemiDiameterDeg(moonEphem.horizontalParallaxArcMin / 60.0, moonHa)
        val compSdDeg = if (selectedCompanion.hasDiskLimb) compEphem.semiDiameterArcMin / 60.0 else 0.0
        val effectiveCompLimb = if (selectedCompanion.hasDiskLimb) companionLimb else LunarLimb.CENTER
        val predictedLimbLd = (appCenterLd - moonLimb.sign * moonSdDeg - effectiveCompLimb.sign * compSdDeg)
            .coerceIn(0.0, 180.0)
        Triple(predictedLimbLd, moonHa, compHa)
    }

    LaunchedEffect(selectedCompanion.id) {
        if (!selectedCompanion.hasDiskLimb) {
            companionLimb = LunarLimb.CENTER
        } else if (companionLimb == LunarLimb.CENTER) {
            companionLimb = LunarLimb.NEAR
        }
    }

    LaunchedEffect(candidates.isNotEmpty()) {
        if (!hasInitializedInputs && candidates.isNotEmpty()) {
            hasInitializedInputs = true
            measuredDsText = String.format(Locale.US, "%.3f", livePrediction.first)
            moonHaText = String.format(Locale.US, "%.2f", livePrediction.second.coerceAtLeast(0.0))
            compHaText = String.format(Locale.US, "%.2f", livePrediction.third.coerceAtLeast(0.0))
        }
    }

    val effectiveEpochMs = lockedEpochMs ?: liveState.utcEpochMs
    val parsedDs = measuredDsText.toDoubleOrNull()
    val parsedMoonHa = moonHaText.toDoubleOrNull()
    val parsedCompHa = compHaText.toDoubleOrNull()

    val reduction = remember(
        selectedCompanion.id,
        effectiveEpochMs / 1000L,
        parsedDs,
        parsedMoonHa,
        parsedCompHa,
        moonLimb,
        companionLimb,
        standard,
        refLat
    ) {
        if (parsedDs != null && parsedMoonHa != null && parsedCompHa != null && parsedDs in 0.1..179.9) {
            LunarDistanceSolver.reduceLunarDistance(
                companion = selectedCompanion,
                observedUtcEpochMs = effectiveEpochMs,
                measuredLimbDistanceDeg = parsedDs,
                moonApparentAltDeg = parsedMoonHa,
                companionApparentAltDeg = parsedCompHa,
                moonLimb = moonLimb,
                companionLimb = companionLimb,
                standard = standard,
                observerLatDeg = refLat,
                temperatureCelsius = liveState.settings.temperatureCelsius,
                pressureHpa = liveState.settings.pressureHpa,
                observerElevationMeters = liveState.settings.observerElevationMeters
            )
        } else {
            null
        }
    }

    val utcFormatter = remember {
        SimpleDateFormat("HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lunar_distance_panel"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Overview & Quick actions
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    RoundedCornerShape(16.dp)
                )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Lunar Distance (GMT Check)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Clears observed limb-to-limb Moon distance (Ds) for refraction & parallax and solves true GMT / watch error. Sweet spot is 20°–120° with both bodies above the horizon.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            lockedEpochMs = liveState.utcEpochMs
                            measuredDsText = String.format(Locale.US, "%.3f", livePrediction.first)
                            moonHaText = String.format(Locale.US, "%.2f", livePrediction.second)
                            compHaText = String.format(Locale.US, "%.2f", livePrediction.third)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lunar_use_live_btn")
                    ) {
                        Text("Use Live Predicted", maxLines = 1)
                    }
                    if (bestPair != null) {
                        Button(
                            onClick = {
                                selectedCompanionId = bestPair.companionBody.id
                                lockedEpochMs = bestPair.averageEpochMs
                                moonLimb = LunarLimb.CENTER
                                companionLimb = LunarLimb.CENTER
                                measuredDsText = String.format(Locale.US, "%.3f", bestPair.estimatedApparentLdDeg)
                                moonHaText = String.format(Locale.US, "%.2f", bestPair.moonSight.sextantAltDeg)
                                compHaText = String.format(Locale.US, "%.2f", bestPair.companionSight.sextantAltDeg)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lunar_load_pair_btn")
                        ) {
                            Text("Load Fix Pair", maxLines = 1)
                        }
                    }
                }
                if (bestPair != null) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Fix pair ready: Moon + %s (Δt %.0fs • est. app LD %.2f°)",
                            bestPair.companionBody.displayName(standard),
                            bestPair.timeSpreadSec,
                            bestPair.estimatedApparentLdDeg
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Inputs & Limb selection
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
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
                    Column {
                        Text(
                            text = "Moon ↔ ${selectedCompanion.displayName(standard)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Clock: ${utcFormatter.format(Date(effectiveEpochMs))}" +
                                if (lockedEpochMs != null) " (locked)" else " (live)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { onAimBody(selectedCompanion) },
                        modifier = Modifier.testTag("lunar_aim_companion_btn")
                    ) {
                        Text("Aim")
                    }
                }

                // Moon limb
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Moon:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LunarLimb.entries.forEach { limb ->
                        FilterChip(
                            selected = moonLimb == limb,
                            onClick = { moonLimb = limb },
                            label = { Text(limb.label) }
                        )
                    }
                }

                if (selectedCompanion.hasDiskLimb) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedCompanion.displayName(standard)}:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LunarLimb.entries.forEach { limb ->
                            FilterChip(
                                selected = companionLimb == limb,
                                onClick = { companionLimb = limb },
                                label = { Text(limb.label) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = measuredDsText,
                    onValueChange = {
                        measuredDsText = it
                        if (lockedEpochMs == null) lockedEpochMs = liveState.utcEpochMs
                    },
                    label = { Text("Measured Lunar Distance Ds (°)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lunar_ds_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = moonHaText,
                        onValueChange = { moonHaText = it },
                        label = { Text("Ha Moon (°)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lunar_moon_ha_input")
                    )
                    OutlinedTextField(
                        value = compHaText,
                        onValueChange = { compHaText = it },
                        label = { Text("Ha ${selectedCompanion.displayName(standard)} (°)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lunar_comp_ha_input")
                    )
                }
            }
        }

        // Reduction Results
        if (reduction != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.5.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        RoundedCornerShape(16.dp)
                    )
                    .testTag("lunar_results_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Lunar Clearing & Watch Error",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LunarMetric("Cleared LD", LunarDistanceSolver.formatArcDegMin(reduction.clearedLdDeg))
                        LunarMetric("Predicted LD", LunarDistanceSolver.formatArcDegMin(reduction.predictedTrueLdDeg))
                        LunarMetric(
                            "LD Err",
                            String.format(Locale.US, "%+.2f'", reduction.ldErrorArcMin)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LunarMetric(
                            "Rate",
                            String.format(Locale.US, "%+.1f'/hr", reduction.rateArcMinPerHr)
                        )
                        LunarMetric(
                            "Watch Err",
                            reduction.watchErrorSec?.let { LunarDistanceSolver.formatWatchError(it) } ?: "—"
                        )
                        LunarMetric(
                            "ΔLon",
                            reduction.impliedLonShiftArcMin?.let { LunarDistanceSolver.formatLonShift(it) } ?: "—"
                        )
                    }
                    if (reduction.solvedUtcEpochMs != null) {
                        Text(
                            text = "Solved True GMT: ${utcFormatter.format(Date(reduction.solvedUtcEpochMs))}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    Text(
                        text = String.format(
                            Locale.US,
                            "Corrections: Moon SD %.1f' • R %+.1f' • PA %+.1f'  |  %s R %+.1f'",
                            reduction.moonSemiDiameterArcMin,
                            reduction.moonRefractionArcMin,
                            reduction.moonParallaxArcMin,
                            selectedCompanion.displayName(standard),
                            reduction.companionRefractionArcMin
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (reduction.warning != null) {
                        Text(
                            text = "⚠ ${reduction.warning}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Candidate Pairs List
        Text(
            text = "Best Lunar Companions Right Now",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        candidates.forEach { cand ->
            val isSelected = cand.body.id == selectedCompanion.id
            Surface(
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable {
                        selectedCompanionId = cand.body.id
                        moonLimb = cand.recommendedMoonLimb
                        companionLimb = cand.recommendedCompanionLimb
                        lockedEpochMs = null
                        val (appLd, moonHa, compHa) = LunarDistanceSolver.computeApparentLunarDistanceDeg(
                            companion = cand.body,
                            utcEpochMs = liveState.utcEpochMs,
                            standard = standard,
                            observerLatDeg = refLat,
                            observerLonDeg = refLon,
                            temperatureCelsius = liveState.settings.temperatureCelsius,
                            pressureHpa = liveState.settings.pressureHpa,
                            observerElevationMeters = liveState.settings.observerElevationMeters
                        )
                        measuredDsText = String.format(Locale.US, "%.3f", appLd)
                        moonHaText = String.format(Locale.US, "%.2f", moonHa.coerceAtLeast(0.0))
                        compHaText = String.format(Locale.US, "%.2f", compHa.coerceAtLeast(0.0))
                    }
                    .testTag("lunar_cand_${cand.body.id.lowercase()}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = cand.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                cand.bothAboveHorizon && cand.inSweetSpot -> "VISIBLE • SWEET SPOT"
                                cand.bothAboveHorizon -> "VISIBLE • ${if (cand.trueLdDeg < 20.0) "CLOSE" else "WIDE"}"
                                cand.inSweetSpot -> "SWEET SPOT • BELOW HORIZON"
                                else -> "BELOW HORIZON"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (cand.bothAboveHorizon && cand.inSweetSpot) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = LunarDistanceSolver.formatArcDegMin(cand.trueLdDeg),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%+.1f'/hr • %s",
                                cand.rateArcMinPerHr,
                                if (abs(cand.rateArcMinPerHr) >= 22.0) "Fast" else "Slow"
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun LunarMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
