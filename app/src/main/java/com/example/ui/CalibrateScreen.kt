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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.almanac.AlmanacEngine
import com.example.data.SextantSettings
import java.util.Locale

// Instrument page: index error, assumed position, optional clock error, Help, and diagnostics export.
@Composable
fun CalibrateScreen(
    liveState: LiveSextantUiState,
    userEmail: String?,
    onUpdateCalibration: ((SextantSettings) -> SextantSettings) -> Unit,
    onResetOpticalCalibration: () -> Unit,
    onOpenHelp: () -> Unit,
    onExportDiagnostics: () -> Unit = {},
    isOfflineMode: Boolean = false,
    onOpenSignIn: () -> Unit = {},
    onSignOut: () -> Unit = {}
) {
    val settings = liveState.settings
    var drLatInput by remember(settings.drLatDeg, settings.assumedPositionSet) {
        mutableStateOf(
            if (settings.assumedPositionSet) String.format(Locale.US, "%.4f", settings.drLatDeg) else ""
        )
    }
    var drLonInput by remember(settings.drLonDeg, settings.assumedPositionSet) {
        mutableStateOf(
            if (settings.assumedPositionSet) String.format(Locale.US, "%.4f", settings.drLonDeg) else ""
        )
    }
    var clockErrorInput by remember(settings.manualClockErrorSec) {
        mutableStateOf(String.format(Locale.US, "%.1f", settings.manualClockErrorSec))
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Instrument",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Index error and, when GPS is absent, assumed position and clock error.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                CalibrationCard(title = "Index Error") {
                    Text(
                        text = String.format(
                            Locale.US,
                            "IE %+.1f'  •  tilt N%+.1f' E%+.1f'  •  AR %+.1f°",
                            settings.indexErrorArcMin,
                            settings.tiltNorthArcMin,
                            settings.tiltEastArcMin,
                            settings.azimuthBiasDeg
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Altitude Index Error (IE)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = String.format(Locale.US, "%+.1f'", settings.indexErrorArcMin),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = settings.indexErrorArcMin.toFloat().coerceIn(-180f, 180f),
                        onValueChange = { v -> onUpdateCalibration { it.copy(indexErrorArcMin = v.toDouble()) } },
                        valueRange = -180f..180f,
                        modifier = Modifier.testTag("calibration_ie_slider")
                    )
                    OutlinedButton(
                        onClick = onResetOpticalCalibration,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibration_reset_optical_button")
                    ) {
                        Text("Reset Optical Offsets (IE 0.0' • Tilt 0.0' • AR 0.0°)")
                    }
                }
            }

            item {
                CalibrationCard(title = "Assumed Position") {
                    if (liveState.phoneLocation.available) {
                        Text(
                            text = "GPS is in use: ${AlmanacEngine.formatLat(liveState.phoneLocation.latitude)}, ${AlmanacEngine.formatLon(liveState.phoneLocation.longitude)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    } else {
                        Text(
                            text = if (settings.assumedPositionSet) {
                                "No GPS. Using typed assumed position ${AlmanacEngine.formatLat(settings.drLatDeg)}, ${AlmanacEngine.formatLon(settings.drLonDeg)}."
                            } else {
                                "No GPS. Type an assumed latitude and longitude before reducing a sight."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = drLatInput,
                                onValueChange = { drLatInput = it },
                                label = { Text("DR Lat (+N/-S)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("calibration_dr_lat")
                            )
                            OutlinedTextField(
                                value = drLonInput,
                                onValueChange = { drLonInput = it },
                                label = { Text("DR Lon (+E/-W)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("calibration_dr_lon")
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val lat = drLatInput.toDoubleOrNull()?.coerceIn(-89.9, 89.9)
                                val lon = drLonInput.toDoubleOrNull()?.coerceIn(-180.0, 180.0)
                                if (lat != null && lon != null) {
                                    onUpdateCalibration {
                                        it.copy(drLatDeg = lat, drLonDeg = lon, assumedPositionSet = true)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("calibration_apply_dr")
                        ) {
                            Text("Apply assumed position")
                        }
                    }
                }
            }

            if (!liveState.phoneLocation.available) {
                item {
                    CalibrationCard(title = "Clock Error") {
                        Text(
                            text = "Seconds to add to the phone clock to get UTC. Used only when GPS time is unavailable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = clockErrorInput,
                            onValueChange = { clockErrorInput = it },
                            label = { Text("Clock error (seconds)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("calibration_clock_error")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val sec = clockErrorInput.toDoubleOrNull()?.coerceIn(-120.0, 120.0)
                                if (sec != null) {
                                    onUpdateCalibration { it.copy(manualClockErrorSec = sec) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Apply clock error")
                        }
                    }
                }
            } else {
                item {
                    CalibrationCard(title = "Clock") {
                        Text(
                            text = String.format(
                                Locale.US,
                                "GPS time correction %+d ms (GPS minus phone clock).",
                                liveState.clockCorrectionMs
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gravity_horizon_warning_note")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "Wave heave, boat turns, and lateral acceleration tilt a gravity-referenced artificial horizon even when averaged over wave periods. Shoot on a steady course when possible and cross-check with multiple sights.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            item {
                CalibrationCard(title = "Field Manual") {
                    FilledTonalButton(
                        onClick = onOpenHelp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibrate_open_help_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.open_help_manual_button))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onExportDiagnostics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibrate_export_diagnostics_button")
                    ) {
                        Icon(Icons.Outlined.IosShare, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export diagnostics")
                    }
                }
            }

            item {
                CalibrationCard(title = "Cloud logbook (optional)") {
                    if (isOfflineMode) {
                        Text(
                            text = "Working offline. Sign in only if you want the logbook copied to the cloud.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onOpenSignIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_sign_in_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign in with Google")
                        }
                    } else {
                        Text(
                            text = "Signed in as ${userEmail ?: "navigator"}. Local sights sync automatically.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Celestial Sextant v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 16.dp)
                        .testTag("app_version_label")
                )
            }
        }
    }
}

@Composable
private fun CalibrationCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}
