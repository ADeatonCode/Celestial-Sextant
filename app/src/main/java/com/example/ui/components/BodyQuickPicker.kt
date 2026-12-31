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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.ui.SkyOverlayBody
import java.util.Locale

const val TOP_VISIBLE_BODY_LIMIT = 15

// Above this Sun altitude, faint stars/planets are washed out; only Sun, Moon, and (briefly) Venus remain.
private const val LOW_SUN_VENUS_WINDOW_DEG = 12.0

/**
 * Returns up to [limit] brightest Almanac bodies actually sightable right now:
 * 1. Strictly above the horizon (`Hc > 0°`) — set Sun, unrisen Moon, and below-horizon stars
 *    NEVER appear, even if one happens to be the default [includeSelectedId].
 * 2. Respects daylight sky brightness based on the Sun's altitude:
 *    - Night / twilight (`Sun Hc <= 0°`): Sun is hidden; up to 15 brightest risen bodies appear.
 *    - Low Sun (`0° < Sun Hc <= 12°`): Sun, risen Moon, and risen Venus (dawn/dusk window).
 *    - Bright day (`Sun Hc > 12°`): Sun and risen Moon only.
 * 3. If [includeSelectedId] was explicitly loaded from the Almanac tab OR picked via Search
 *    and is above the horizon, it is kept at the front once so the active target button remains visible.
 */
fun topBrightestVisibleBodies(
    catalog: List<CelestialBody>,
    visibleHcById: Map<String, Double>,
    limit: Int = TOP_VISIBLE_BODY_LIMIT,
    includeSelectedId: String? = null
): List<CelestialBody> {
    val sunHcDeg = visibleHcById["SUN"] ?: -90.0

    val aboveHorizon = catalog.filter { (visibleHcById[it.id] ?: -90.0) > 0.0 }
    val skyFiltered = when {
        sunHcDeg > LOW_SUN_VENUS_WINDOW_DEG -> aboveHorizon.filter {
            it.id == "SUN" || it.id == "MOON"
        }
        sunHcDeg > 0.0 -> aboveHorizon.filter {
            it.id == "SUN" || it.id == "MOON" || it.id == "VENUS"
        }
        else -> aboveHorizon
    }

    val topVisible = skyFiltered
        .sortedBy { it.magnitude }
        .take(limit)

    val selected = includeSelectedId?.let { id ->
        aboveHorizon.firstOrNull { it.id == id }
    }
    return if (selected != null && topVisible.none { it.id == selected.id }) {
        listOf(selected) + topVisible
    } else {
        topVisible
    }
}

/**
 * Pure filter/sort helper for the full 64-body CN catalog search dialog.
 */
internal fun filterAndSortCatalogBodies(
    catalog: List<CelestialBody>,
    visibleHcById: Map<String, Double>,
    overlayById: Map<String, SkyOverlayBody>,
    query: String,
    includeBelowHorizon: Boolean,
    sortByClosest: Boolean
): List<CelestialBody> {
    val q = query.trim()
    val cleanedNum = q.removePrefix("#")
    val filtered = catalog.filter { body ->
        val hc = visibleHcById[body.id] ?: overlayById[body.id]?.hcDeg ?: -90.0
        val horizonOk = includeBelowHorizon || q.isNotEmpty() || hc > 0.0
        val queryOk = q.isEmpty() ||
            body.englishName.contains(q, ignoreCase = true) ||
            body.frenchName.contains(q, ignoreCase = true) ||
            body.bayerName.contains(q, ignoreCase = true) ||
            body.id.contains(q, ignoreCase = true) ||
            (body.almanacNumber != null && body.almanacNumber.toString() == cleanedNum)
        horizonOk && queryOk
    }
    return filtered.sortedWith(
        compareBy<CelestialBody>(
            { body ->
                val hc = visibleHcById[body.id] ?: overlayById[body.id]?.hcDeg ?: -90.0
                if (hc > 0.0) 0 else 1
            },
            { body ->
                if (sortByClosest) {
                    overlayById[body.id]?.angularDistanceDeg ?: 999.0
                } else {
                    body.magnitude
                }
            },
            { it.magnitude }
        )
    )
}

/**
 * Clean, single-row target picker with a pinned Closest/Nearest chip, a 1-tap Search button
 * opening all 64 official CN objects, and the brightest currently visible bodies for quick selection.
 */
@Composable
fun BodyQuickPicker(
    standard: AlmanacStandard,
    selectedBodyId: String?,
    visibleHcById: Map<String, Double>,
    autoChipLabel: String,
    autoChipSelected: Boolean,
    autoChipEnabled: Boolean = true,
    onToggleAutoChip: () -> Unit,
    onSelectBody: (CelestialBody) -> Unit,
    autoChipTestTag: String,
    bodyChipTestTagPrefix: String,
    modifier: Modifier = Modifier,
    skyOverlayBodies: List<SkyOverlayBody> = emptyList(),
    onOpenStarMap: (() -> Unit)? = null
) {
    val listState = rememberLazyListState()
    var showSearchDialog by remember { mutableStateOf(false) }

    val visibleBodies = remember(visibleHcById, selectedBodyId, autoChipSelected) {
        topBrightestVisibleBodies(
            catalog = AlmanacEngine.catalog,
            visibleHcById = visibleHcById,
            limit = TOP_VISIBLE_BODY_LIMIT,
            includeSelectedId = if (!autoChipSelected) selectedBodyId else null
        )
    }

    // Keep the currently selected button scrolled into view when changed from Search or Almanac.
    LaunchedEffect(selectedBodyId, visibleBodies.size) {
        if (selectedBodyId.isNullOrBlank()) return@LaunchedEffect
        val idx = visibleBodies.indexOfFirst { it.id == selectedBodyId }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = autoChipSelected,
            enabled = autoChipEnabled,
            onClick = onToggleAutoChip,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.GpsFixed,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = autoChipLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.secondary,
                selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
            ),
            modifier = Modifier.testTag(autoChipTestTag)
        )

        IconButton(
            onClick = { showSearchDialog = true },
            enabled = autoChipEnabled,
            modifier = Modifier.testTag("${bodyChipTestTagPrefix}search_all")
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Search all 64 CN objects",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }

        if (onOpenStarMap != null) {
            IconButton(
                onClick = onOpenStarMap,
                enabled = autoChipEnabled,
                modifier = Modifier.testTag("${bodyChipTestTagPrefix}star_map")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = "Open constellation star map",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (visibleBodies.isEmpty()) {
            Text(
                text = "Tap search for all 64 CN objects",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            LazyRow(
                state = listState,
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(visibleBodies, key = { it.id }) { body ->
                    val isSelected = !autoChipSelected && body.id == selectedBodyId
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectBody(body) },
                        label = {
                            Text(
                                text = body.displayName(standard),
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("${bodyChipTestTagPrefix}${body.id.lowercase()}")
                    )
                }
            }
        }
    }

    if (showSearchDialog) {
        CatalogSearchDialog(
            standard = standard,
            selectedBodyId = selectedBodyId,
            visibleHcById = visibleHcById,
            skyOverlayBodies = skyOverlayBodies,
            onDismiss = { showSearchDialog = false },
            onSelectBody = { body ->
                onSelectBody(body)
                showSearchDialog = false
            }
        )
    }
}

@Composable
fun CatalogSearchDialog(
    standard: AlmanacStandard,
    selectedBodyId: String?,
    visibleHcById: Map<String, Double>,
    skyOverlayBodies: List<SkyOverlayBody>,
    onDismiss: () -> Unit,
    onSelectBody: (CelestialBody) -> Unit
) {
    val overlayById = remember(skyOverlayBodies) {
        skyOverlayBodies.associateBy { it.id }
    }
    var searchQuery by remember { mutableStateOf("") }
    var includeBelowHorizon by remember { mutableStateOf(false) }
    var sortByClosest by remember { mutableStateOf(skyOverlayBodies.isNotEmpty()) }

    val aboveCount = remember(visibleHcById, overlayById) {
        AlmanacEngine.catalog.count { body ->
            (visibleHcById[body.id] ?: overlayById[body.id]?.hcDeg ?: -90.0) > 0.0
        }
    }
    val matches = remember(
        visibleHcById,
        overlayById,
        searchQuery,
        includeBelowHorizon,
        sortByClosest
    ) {
        filterAndSortCatalogBodies(
            catalog = AlmanacEngine.catalog,
            visibleHcById = visibleHcById,
            overlayById = overlayById,
            query = searchQuery,
            includeBelowHorizon = includeBelowHorizon,
            sortByClosest = sortByClosest
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "All CN Objects (${AlmanacEngine.catalog.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "$aboveCount above horizon now • Search by name, Bayer, or #",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Polaris, Vega, #18...") },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Search objects",
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("clear_catalog_search_button")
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
                        .testTag("catalog_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = includeBelowHorizon,
                        onClick = { includeBelowHorizon = !includeBelowHorizon },
                        label = { Text(if (includeBelowHorizon) "All 64" else "In Sky ($aboveCount)") },
                        modifier = Modifier.testTag("catalog_toggle_horizon")
                    )
                    if (skyOverlayBodies.isNotEmpty()) {
                        FilterChip(
                            selected = sortByClosest,
                            onClick = { sortByClosest = !sortByClosest },
                            label = { Text(if (sortByClosest) "Closest" else "Brightest") },
                            modifier = Modifier.testTag("catalog_toggle_sort")
                        )
                    }
                }

                if (matches.isEmpty()) {
                    Text(
                        text = "No matching CN object. Shoot anytime and use Manual Entry afterward.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .testTag("catalog_search_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(matches, key = { it.id }) { body ->
                            val overlay = overlayById[body.id]
                            val hc = visibleHcById[body.id] ?: overlay?.hcDeg
                            val isAbove = (hc ?: -90.0) > 0.0
                            val isSelected = body.id == selectedBodyId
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
                                    .clickable { onSelectBody(body) }
                                    .testTag("catalog_item_${body.id}")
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
                                        Text(
                                            text = body.displayName(standard),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subtitle = buildString {
                                            if (body.category == BodyCategory.SOLAR_SYSTEM) {
                                                append("Solar System")
                                            } else if (body.almanacNumber != null) {
                                                append("#${body.almanacNumber} ${body.bayerName}")
                                            } else {
                                                append(body.bayerName)
                                            }
                                            append(" • mag ")
                                            append(String.format(Locale.US, "%.1f", body.magnitude))
                                            if (overlay != null && isAbove) {
                                                append(" • Hc ")
                                                append(AlmanacEngine.formatDegMin(overlay.hcDeg))
                                                append(" • Zn ")
                                                append(String.format(Locale.US, "%03.0f°", overlay.znDeg))
                                            }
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
                                    Text(
                                        text = when {
                                            !isAbove -> "Below"
                                            overlay != null -> String.format(Locale.US, "%.1f°", overlay.angularDistanceDeg)
                                            hc != null -> AlmanacEngine.formatDegMin(hc)
                                            else -> ""
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isAbove) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_catalog_search_button")
            ) {
                Text("Close")
            }
        }
    )
}

