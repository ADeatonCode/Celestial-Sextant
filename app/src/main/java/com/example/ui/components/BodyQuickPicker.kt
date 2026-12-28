package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.CelestialBody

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
 * 3. If [includeSelectedId] was explicitly loaded from the Almanac tab AND is above the horizon,
 *    it is kept at the front once so the active target button remains visible.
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

    // Never prepend a body that is below the horizon (e.g. default Sun at night) or washed out by daylight.
    val selected = includeSelectedId?.let { id ->
        skyFiltered.firstOrNull { it.id == id }
    }
    return if (selected != null && topVisible.none { it.id == selected.id }) {
        listOf(selected) + topVisible
    } else {
        topVisible
    }
}

/**
 * Clean, single-row target picker showing up to the 15 brightest sightable objects right now
 * alongside a pinned Closest/Nearest toggle chip. Used on both the Sextant and Align tabs.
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
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val visibleBodies = remember(visibleHcById, selectedBodyId, autoChipSelected) {
        topBrightestVisibleBodies(
            catalog = AlmanacEngine.catalog,
            visibleHcById = visibleHcById,
            limit = TOP_VISIBLE_BODY_LIMIT,
            includeSelectedId = if (!autoChipSelected) selectedBodyId else null
        )
    }

    // Keep the currently selected button scrolled into view when changed from the Almanac tab.
    LaunchedEffect(selectedBodyId, visibleBodies.size) {
        if (selectedBodyId.isNullOrBlank()) return@LaunchedEffect
        val idx = visibleBodies.indexOfFirst { it.id == selectedBodyId }
        if (idx >= 0) {
            listState.animateScrollToItem(idx)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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

        if (visibleBodies.isEmpty()) {
            Text(
                text = "No bodies above horizon",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
}
