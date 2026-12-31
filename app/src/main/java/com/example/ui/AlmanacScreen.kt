package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import com.example.ui.components.LunarDistancePanel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class AlmanacSection(val label: String) {
    ALMANAC("Almanac"),
    STAR_MAP("Star Map"),
    LUNARS("Lunars")
}

// The "pocket star book" screen showing all 64 stars, planets, the Sun, and the Moon,
// plus an interactive Lunar Distance (Lunars) planner & watch-error solver.
@Composable
fun AlmanacScreen(
    liveState: LiveSextantUiState,
    activeFixSights: List<SightRecord> = emptyList(),
    onSelectStandard: (AlmanacStandard) -> Unit,
    onSelectBody: (CelestialBody) -> Unit
) {
    val standard = liveState.settings.almanacStandard
    var section by remember { mutableStateOf(AlmanacSection.ALMANAC) }
    var query by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf<BodyCategory?>(null) }
    var aboveHorizonOnly by remember { mutableStateOf(false) }

    val utcDateFormatter = remember {
        SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    val sunEphem = remember(liveState.utcEpochMs / 1000L, standard) {
        AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), liveState.utcEpochMs, standard)
    }

    // Pick your GPS spot if we have one; otherwise use your backup guess spot (DR).
    val refLat = if (liveState.phoneLocation.available) liveState.phoneLocation.latitude else liveState.settings.drLatDeg
    val refLon = if (liveState.phoneLocation.available) liveState.phoneLocation.longitude else liveState.settings.drLonDeg

    // Remember which stars and planets are above the horizon right now.
    val aboveHorizonIds = remember(liveState.skyOverlayBodies) {
        liveState.skyOverlayBodies.filter { it.hcDeg > 0.0 }.map { it.id }.toSet()
    }

    // Filter the list based on the search box and whichever filter chip is turned on.
    val filteredBodies = remember(query, categoryFilter, aboveHorizonOnly, aboveHorizonIds, standard) {
        val cleanQuery = query.trim().removePrefix("#")
        AlmanacEngine.catalog.filter { body ->
            val matchesCat = categoryFilter == null || body.category == categoryFilter
            val matchesHoriz = !aboveHorizonOnly || body.id in aboveHorizonIds
            val matchesQuery = cleanQuery.isBlank() ||
                body.englishName.contains(cleanQuery, ignoreCase = true) ||
                body.frenchName.contains(cleanQuery, ignoreCase = true) ||
                body.bayerName.contains(cleanQuery, ignoreCase = true) ||
                (body.almanacNumber != null && body.almanacNumber.toString() == cleanQuery)
            matchesCat && matchesHoriz && matchesQuery
        }
    }

    if (section == AlmanacSection.STAR_MAP) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("almanac_section_selector")
            ) {
                AlmanacSection.entries.forEachIndexed { idx, entry ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = AlmanacSection.entries.size
                        ),
                        selected = section == entry,
                        onClick = { section = entry },
                        modifier = Modifier.testTag("almanac_section_${entry.name.lowercase()}")
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
            StarMapScreen(
                liveState = liveState,
                onLockBodyForSight = onSelectBody,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
        return
    }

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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = standard.fullName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = standard.authority,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Switch between Almanac tables and Lunar Distance (Lunars) calculator.
            item {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("almanac_section_selector")
                ) {
                    AlmanacSection.entries.forEachIndexed { idx, entry ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = AlmanacSection.entries.size
                            ),
                            selected = section == entry,
                            onClick = { section = entry },
                            modifier = Modifier.testTag("almanac_section_${entry.name.lowercase()}")
                        ) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Switch between US (USNO) and French (IMCCE) almanac naming styles.
            item {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("almanac_standard_selector")
                ) {
                    AlmanacStandard.entries.forEachIndexed { idx, std ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = AlmanacStandard.entries.size
                            ),
                            selected = standard == std,
                            onClick = { onSelectStandard(std) },
                            modifier = Modifier.testTag("almanac_btn_${std.code.lowercase()}")
                        ) {
                            Text(
                                text = if (std == AlmanacStandard.USNO) "USNO Almanac" else "IMCCE (France)",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            if (section == AlmanacSection.LUNARS) {
                item {
                    LunarDistancePanel(
                        liveState = liveState,
                        activeFixSights = activeFixSights,
                        onAimBody = onSelectBody
                    )
                }
            } else {

            // Today's quick summary card (UTC clock, Aries angle, Sun size, etc.).
            item {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${utcDateFormatter.format(Date(liveState.utcEpochMs))} ${standard.timeLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = String.format(Locale.US, "JD %.4f", sunEphem.julianDate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            AlmanacStat(
                                label = standard.ariesLabel,
                                value = AlmanacEngine.formatDegMin(sunEphem.ghaAriesDeg)
                            )
                            AlmanacStat(
                                label = "Eq. Time",
                                value = String.format(Locale.US, "%+.2fm", sunEphem.equationOfTimeMin ?: 0.0)
                            )
                            AlmanacStat(
                                label = "Sun ${standard.sdLabel}",
                                value = String.format(Locale.US, "%.1f'", sunEphem.semiDiameterArcMin)
                            )
                        }
                    }
                }
            }

            // Search bar and quick filter chips.
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        placeholder = { Text("Search Sun, Moon, planets, or 57 stars (#1–#57)…") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("almanac_search_input")
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = aboveHorizonOnly,
                            onClick = { aboveHorizonOnly = !aboveHorizonOnly },
                            label = { Text("Visible (${aboveHorizonIds.size})") },
                            modifier = Modifier.testTag("almanac_filter_visible")
                        )
                        FilterChip(
                            selected = categoryFilter == null,
                            onClick = { categoryFilter = null },
                            label = { Text("All (${AlmanacEngine.catalog.size})") }
                        )
                        FilterChip(
                            selected = categoryFilter == BodyCategory.SOLAR_SYSTEM,
                            onClick = { categoryFilter = BodyCategory.SOLAR_SYSTEM },
                            label = { Text("Sun/Moon/Planets (6)") }
                        )
                        FilterChip(
                            selected = categoryFilter == BodyCategory.NAVIGATIONAL_STAR,
                            onClick = { categoryFilter = BodyCategory.NAVIGATIONAL_STAR },
                            label = { Text("57 Stars + Polaris") }
                        )
                    }
                }
            }

            // One card for every matching star, planet, Sun, or Moon.
            items(filteredBodies, key = { it.id }) { body ->
                val ephem = remember(body.id, liveState.utcEpochMs / 1000L, standard) {
                    AlmanacEngine.computeEphemeris(body, liveState.utcEpochMs, standard)
                }
                val (_, hcDeg, znDeg) = remember(ephem.ghaDeg, ephem.decDeg, refLat, refLon) {
                    CelestialFixSolver.computeHcAndZn(refLat, refLon, ephem.ghaDeg, ephem.decDeg)
                }
                val isSelected = body.id == liveState.selectedBody.id

                Surface(
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectBody(body) }
                        .testTag("almanac_row_${body.id.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                val starPrefix = body.almanacNumber?.let { "#$it " } ?: ""
                                Text(
                                    text = "$starPrefix${body.displayName(standard)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (body.bayerName.isNotBlank()) {
                                    Text(
                                        text = body.bayerName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = "Selected target",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Text(
                                text = if (hcDeg > 0.0) {
                                    "ABOVE HORIZON • Hc ${AlmanacEngine.formatDegMin(hcDeg)}"
                                } else {
                                    "BELOW HORIZON"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hcDeg > 0.0) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            AlmanacStat(standard.ghaLabel, AlmanacEngine.formatDegMin(ephem.ghaDeg))
                            AlmanacStat(standard.decLabel, AlmanacEngine.formatDec(ephem.decDeg))
                            AlmanacStat("Zn", String.format(Locale.US, "%05.1f°", znDeg))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (ephem.shaDeg != null) {
                                Text(
                                    text = "${standard.shaLabel}: ${AlmanacEngine.formatDegMin(ephem.shaDeg)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "v %+.1f'  d %+.1f'",
                                        ephem.vCorrectionArcMinPerHr,
                                        ephem.dCorrectionArcMinPerHr
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (ephem.semiDiameterArcMin > 0.0 || ephem.horizontalParallaxArcMin > 0.0) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%s %.1f'  %s %.1f'",
                                        standard.sdLabel,
                                        ephem.semiDiameterArcMin,
                                        standard.hpLabel,
                                        ephem.horizontalParallaxArcMin
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Text(
                                    text = String.format(Locale.US, "Mag %.1f", body.magnitude),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

// Tiny reusable label + value pair inside each star card.
@Composable
private fun AlmanacStat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
