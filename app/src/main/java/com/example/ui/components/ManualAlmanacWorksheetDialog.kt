package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import com.example.navigation.ManualAlmanacInputs
import com.example.navigation.ManualAlmanacResult
import com.example.navigation.ManualAlmanacWorksheet
import java.util.Locale
import kotlin.math.abs

/**
 * Popup form where you can type in numbers from a paper Nautical Almanac book.
 * Only the body name and Almanac table values can be changed.
 * The saved time, GPS/guess spot, Ha, Ho, and compass direction stay locked on purpose!
 */
@Composable
fun ManualAlmanacWorksheetDialog(
    sight: SightRecord,
    assumedLatDeg: Double,
    assumedLonDeg: Double,
    onDismiss: () -> Unit,
    onApply: (ManualAlmanacInputs, ManualAlmanacResult) -> Unit
) {
    val standard = remember(sight.almanacStandard) {
        AlmanacStandard.fromCode(sight.almanacStandard)
    }
    val locked = remember(
        sight.id,
        sight.observedAtEpochMs,
        sight.phoneLocationAvailable,
        sight.phoneLat,
        sight.phoneLon,
        sight.sextantAltDeg,
        sight.observedAltDeg,
        sight.azimuthDeg,
        assumedLatDeg,
        assumedLonDeg
    ) {
        ManualAlmanacWorksheet.lockedContextFromSight(sight, assumedLatDeg, assumedLonDeg)
    }
    val initial = remember(sight.id, sight.manualAlmanac) {
        ManualAlmanacWorksheet.fromSight(sight)
    }

    // Quick helpers to format decimals cleanly for the text boxes.
    fun fmt1(v: Double) = String.format(Locale.US, "%.1f", v)
    fun fmt2(v: Double) = String.format(Locale.US, "%.2f", v)

    var selectedBodyId by remember(sight.id) { mutableStateOf(initial.bodyId) }
    var bodyNameText by remember(sight.id) { mutableStateOf(initial.bodyName) }
    var bodyMenuExpanded by remember(sight.id) { mutableStateOf(false) }
    var limb by remember(sight.id) { mutableStateOf(initial.limb) }

    var useStarSha by remember(sight.id) { mutableStateOf(initial.useStarSha) }
    var shaDegText by remember(sight.id) { mutableStateOf(initial.shaDeg.toString()) }
    var shaMinText by remember(sight.id) { mutableStateOf(fmt1(initial.shaMin)) }
    var ghaAriesDegText by remember(sight.id) { mutableStateOf(initial.ghaAriesDeg.toString()) }
    var ghaAriesMinText by remember(sight.id) { mutableStateOf(fmt1(initial.ghaAriesMin)) }
    var ghaTableDegText by remember(sight.id) { mutableStateOf(initial.ghaTableDeg.toString()) }
    var ghaTableMinText by remember(sight.id) { mutableStateOf(fmt1(initial.ghaTableMin)) }
    var vText by remember(sight.id) { mutableStateOf(fmt2(initial.vArcMin)) }

    var decIsSouth by remember(sight.id) { mutableStateOf(initial.decIsSouth) }
    var decDegText by remember(sight.id) { mutableStateOf(initial.decTableAbsDeg.toString()) }
    var decMinText by remember(sight.id) { mutableStateOf(fmt1(initial.decTableMin)) }
    var dText by remember(sight.id) { mutableStateOf(fmt2(initial.dArcMin)) }

    var corrGhaDegText by remember(sight.id) { mutableStateOf(initial.corrGhaDeg.toString()) }
    var corrGhaMinText by remember(sight.id) { mutableStateOf(fmt1(initial.corrGhaMin)) }
    var corrVText by remember(sight.id) { mutableStateOf(fmt2(initial.corrVArcMin)) }
    var corrDText by remember(sight.id) { mutableStateOf(fmt2(initial.corrDArcMin)) }

    val selectedBody = remember(selectedBodyId) { AlmanacEngine.bodyById(selectedBodyId) }

    // Pack whatever the user typed into one bundle and re-run the sight math right away.
    val inputs = ManualAlmanacInputs(
        bodyId = selectedBodyId,
        bodyName = bodyNameText.trim().take(60).ifBlank { sight.bodyName },
        limb = if (selectedBody.hasDiskLimb) limb else ObservedLimb.CENTER,
        useStarSha = useStarSha,
        shaDeg = shaDegText.toIntOrNull()?.coerceIn(0, 360) ?: 0,
        shaMin = shaMinText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0,
        ghaAriesDeg = ghaAriesDegText.toIntOrNull()?.coerceIn(0, 360) ?: 0,
        ghaAriesMin = ghaAriesMinText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0,
        ghaTableDeg = ghaTableDegText.toIntOrNull()?.coerceIn(0, 360) ?: 0,
        ghaTableMin = ghaTableMinText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0,
        vArcMin = vText.toDoubleOrNull()?.coerceIn(-60.0, 60.0) ?: 0.0,
        decIsSouth = decIsSouth,
        decTableAbsDeg = decDegText.toIntOrNull()?.coerceIn(0, 90) ?: 0,
        decTableMin = decMinText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0,
        dArcMin = dText.toDoubleOrNull()?.coerceIn(-60.0, 60.0) ?: 0.0,
        corrGhaDeg = corrGhaDegText.toIntOrNull()?.coerceIn(0, 360) ?: 0,
        corrGhaMin = corrGhaMinText.toDoubleOrNull()?.coerceIn(0.0, 60.0) ?: 0.0,
        corrVArcMin = corrVText.toDoubleOrNull()?.coerceIn(-60.0, 60.0) ?: 0.0,
        corrDArcMin = corrDText.toDoubleOrNull()?.coerceIn(-60.0, 60.0) ?: 0.0
    )
    val result = ManualAlmanacWorksheet.calculate(inputs, locked)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .widthIn(max = 620.dp)
                .heightIn(max = 760.dp)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    RoundedCornerShape(20.dp)
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Top title bar with a close X button.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manual Almanac Data",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Body name & Almanac values only — captured sight stays locked",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_almanac_form_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close Almanac form"
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Scrollable body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Locked card showing the original captured sight facts (read-only).
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Captured Sight (Read-Only)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "UTC %04d-%02d-%02d  %02d:%02d:%02d",
                                    locked.utYear,
                                    locked.utMonth,
                                    locked.utDay,
                                    locked.utHour,
                                    locked.utMin,
                                    locked.utSec
                                ),
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${if (locked.hasPhoneGps) "GPS" else "DR"}: ${
                                    AlmanacEngine.formatLat(locked.latDeg)
                                }  •  ${AlmanacEngine.formatLon(locked.lonDeg)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Ha ${AlmanacEngine.formatDegMin(locked.haDeg)}  •  Ho ${
                                    AlmanacEngine.formatDegMin(locked.hoDeg)
                                }  •  Az ${String.format(Locale.US, "%05.1f°", locked.capturedAzDeg)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Editable part 1: pick or rename the star, planet, Sun, or Moon.
                    WorksheetSection("Celestial Body") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = bodyNameText,
                                onValueChange = { bodyNameText = it.take(60) },
                                label = { Text("Body Name") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("almanac_body_name_input")
                            )
                            Box {
                                OutlinedButton(
                                    onClick = { bodyMenuExpanded = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("almanac_pick_body_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = "Choose body from catalog",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pick")
                                }
                                DropdownMenu(
                                    expanded = bodyMenuExpanded,
                                    onDismissRequest = { bodyMenuExpanded = false },
                                    modifier = Modifier.heightIn(max = 320.dp)
                                ) {
                                    AlmanacEngine.catalog.forEach { candidate ->
                                        DropdownMenuItem(
                                            text = { Text(candidate.displayName(standard)) },
                                            onClick = {
                                                selectedBodyId = candidate.id
                                                bodyNameText = candidate.displayName(standard)
                                                useStarSha = !candidate.hasDiskLimb && candidate.almanacNumber != null
                                                limb = if (candidate.hasDiskLimb) limb else ObservedLimb.CENTER
                                                bodyMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedBody.hasDiskLimb) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Limb:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ObservedLimb.entries.forEach { option ->
                                    FilterChip(
                                        selected = limb == option,
                                        onClick = { limb = option },
                                        label = { Text(option.label(standard)) },
                                        modifier = Modifier.testTag("almanac_limb_${option.code}")
                                    )
                                }
                            }
                        }
                    }

                    // Editable part 2: type the whole-hour GHA, DEC, v, and d from the Almanac book.
                    WorksheetSection(
                        String.format(Locale.US, "Almanac Tabular Data (at %02d h UTC)", locked.utHour)
                    ) {
                        FilterChip(
                            selected = useStarSha,
                            onClick = { useStarSha = !useStarSha },
                            label = { Text("Star mode: GHA table = SHA + GHA Aries") },
                            modifier = Modifier.testTag("almanac_star_sha_chip")
                        )

                        if (useStarSha) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NumField("SHA deg", shaDegText, { shaDegText = it }, Modifier.weight(1f), signed = false)
                                NumField("SHA min", shaMinText, { shaMinText = it }, Modifier.weight(1f), signed = false)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NumField("GHA ♈ deg", ghaAriesDegText, { ghaAriesDegText = it }, Modifier.weight(1f), signed = false)
                                NumField("GHA ♈ min", ghaAriesMinText, { ghaAriesMinText = it }, Modifier.weight(1f), signed = false)
                            }
                            FormulaResultRow(
                                label = "GHA table = SHA + GHA ♈",
                                value = AlmanacEngine.formatDegMin(result.effectiveGhaTableDeg)
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NumField("GHA tbl deg", ghaTableDegText, { ghaTableDegText = it }, Modifier.weight(1f), signed = false, testTag = "almanac_gha_deg_input")
                                NumField("GHA tbl min", ghaTableMinText, { ghaTableMinText = it }, Modifier.weight(1f), signed = false, testTag = "almanac_gha_min_input")
                            }
                        }

                        NumField("ν variation (')", vText, { vText = it }, Modifier.fillMaxWidth(), signed = true, testTag = "almanac_v_input")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = !decIsSouth,
                                onClick = { decIsSouth = false },
                                label = { Text("N (+)") },
                                modifier = Modifier.testTag("almanac_dec_north_chip")
                            )
                            FilterChip(
                                selected = decIsSouth,
                                onClick = { decIsSouth = true },
                                label = { Text("S (−)") },
                                modifier = Modifier.testTag("almanac_dec_south_chip")
                            )
                            NumField("DEC deg", decDegText, { decDegText = it }, Modifier.weight(1f), signed = false, testTag = "almanac_dec_deg_input")
                            NumField("DEC min", decMinText, { decMinText = it }, Modifier.weight(1.1f), signed = false, testTag = "almanac_dec_min_input")
                        }

                        NumField("d rate (')  — careful of the sign", dText, { dText = it }, Modifier.fillMaxWidth(), signed = true, testTag = "almanac_d_input")
                    }

                    // Editable part 3: minute & second catch-up numbers (with an auto-fill shortcut).
                    WorksheetSection(
                        String.format(Locale.US, "Increments (%02d m %02d s)", locked.utMin, locked.utSec)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val (incPair, cV, cD) = ManualAlmanacWorksheet.computeIncrements(
                                    bodyId = selectedBodyId,
                                    useStarSha = useStarSha,
                                    utMin = locked.utMin,
                                    utSec = locked.utSec,
                                    vArcMin = inputs.vArcMin,
                                    dArcMin = inputs.dArcMin
                                )
                                corrGhaDegText = incPair.first.toString()
                                corrGhaMinText = fmt1(incPair.second)
                                corrVText = fmt2(cV)
                                corrDText = fmt2(cD)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("almanac_autofill_increments_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Auto-fill Increments from m, s, ν, d")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NumField("CorrGHA deg", corrGhaDegText, { corrGhaDegText = it }, Modifier.weight(1f), signed = false)
                            NumField("CorrGHA min", corrGhaMinText, { corrGhaMinText = it }, Modifier.weight(1f), signed = false)
                        }
                        NumField("Corrν (')", corrVText, { corrVText = it }, Modifier.fillMaxWidth(), signed = true)
                        FormulaResultRow(
                            label = "GHA = GHA tbl + CorrGHA + Corrν",
                            value = AlmanacEngine.formatDegMin(result.ghaTotalDeg),
                            highlight = true
                        )

                        NumField("Corrd (')  — sign matches d", corrDText, { corrDText = it }, Modifier.fillMaxWidth(), signed = true)
                        val decHem = if (result.decTotalDeg < 0) "S" else "N"
                        FormulaResultRow(
                            label = "DEC = DEC tbl + Corrd",
                            value = "$decHem ${AlmanacEngine.formatDegMin(abs(result.decTotalDeg))}",
                            highlight = true
                        )
                    }

                    // Live read-only preview showing how the new Almanac numbers change LHA, Hc, offset, and Zn.
                    WorksheetSection("Sight Reduction Preview (Read-Only)") {
                        FormulaResultRow(
                            label = "LHA = GHA + Lon",
                            value = AlmanacEngine.formatDegMin(result.lhaDeg)
                        )
                        FormulaResultRow(
                            label = "Hc (using locked Lat/Lon & new GHA/DEC)",
                            value = AlmanacEngine.formatDegMin(result.hcDeg)
                        )
                        val direction = if (result.isToward) "Toward" else "Away"
                        FormulaResultRow(
                            label = "Ho − Hc = ${String.format(Locale.US, "%+.4f°", result.hoMinusHcDeg)} × 60",
                            value = String.format(Locale.US, "%.1f nm %s", abs(result.dOffsetNm), direction),
                            highlight = true
                        )
                        val znRule = if (result.isPreMeridian) "Zn = Zo" else "Zn = 360° − Zo"
                        FormulaResultRow(
                            label = "Zo ${String.format(Locale.US, "%.1f°", result.zoDeg)}  •  $znRule",
                            value = String.format(Locale.US, "%05.1f°", result.znDeg),
                            highlight = true
                        )
                        Text(
                            text = "Notes: (1) North +, South −, East +, West −.  (2) For a star, GHA table = SHA + GHA Aries.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Bottom buttons: Cancel or save the new Almanac values onto the sight.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("cancel_almanac_form_button")
                    ) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onApply(inputs, result) },
                        modifier = Modifier.testTag("apply_almanac_form_button")
                    ) {
                        Text("Apply to Sight")
                    }
                }
            }
        }
    }
}

// Reusable soft rounded card box for each group of inputs inside the form.
@Composable
private fun WorksheetSection(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
                RoundedCornerShape(12.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

// Compact number text box. Uses Text keyboard when negative signs (-) are allowed.
@Composable
private fun NumField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
    testTag: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (signed) KeyboardType.Text else KeyboardType.Decimal
        ),
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        modifier = if (testTag != null) modifier.testTag(testTag) else modifier
    )
}

// Shows a formula name on the left and its live answer on the right.
@Composable
private fun FormulaResultRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    val bg = if (highlight) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}
