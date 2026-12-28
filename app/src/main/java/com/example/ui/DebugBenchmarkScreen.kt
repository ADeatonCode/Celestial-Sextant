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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sensors.AbaReductionResult
import com.example.sensors.AbaShotResult
import com.example.sensors.AbaStep
import com.example.sensors.BurstEvaluationResult
import com.example.sensors.BurstImuSample
import com.example.sensors.LifeboatAccuracyMath
import com.example.sensors.STANDARD_GRAVITY_MPS2
import com.example.sensors.SightConfidenceTier
import com.example.sensors.StaticDriftTestResult
import com.example.sensors.StillnessGateConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lightweight Developer / Backyard Benchmark screen used to verify sensor accuracy
 * without needing stars or external hardware:
 * 1. A 60-second flat-surface static drift test (stillness pass rate & tilt sigma).
 * 2. A single terrestrial A–B–A (0° → 180° → 0°) target test showing live Δflip, drift_AA, and σ.
 * 3. A complete SensorManager & Camera2 hardware capability readout.
 */
@Composable
fun DebugBenchmarkScreen(
    liveState: LiveSextantUiState,
    onSampleBurst: suspend (StillnessGateConfig, String) -> BurstEvaluationResult,
    onCurrentBurstSample: () -> BurstImuSample,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings = liveState.settings

    // Build stillness & timing config from the navigator's current calibration settings.
    val config = remember(settings) {
        StillnessGateConfig(
            burstSampleCount = settings.burstSampleCount,
            accelThresholdMps2 = settings.stillnessAccelThresholdMps2,
            gyroThresholdRadPerSec = settings.stillnessGyroThresholdRadPerSec,
            minQuietSamples = 5,
            abaWindowSec = settings.abaWindowSec,
            burstDurationMs = settings.burstDurationMs
        )
    }

    val utcFmt = remember {
        SimpleDateFormat("HH:mm:ss.SSS 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    // --- 60s flat-surface static drift test state ---
    val staticSamples = remember { mutableStateListOf<BurstImuSample>() }
    var staticRunning by remember { mutableStateOf(false) }
    var staticSecondsLeft by remember { mutableIntStateOf(60) }
    var staticResult by remember { mutableStateOf<StaticDriftTestResult?>(null) }

    LaunchedEffect(staticRunning) {
        if (!staticRunning) return@LaunchedEffect
        staticSamples.clear()
        staticResult = null
        staticSecondsLeft = 60
        val startMs = System.currentTimeMillis()
        val endMs = startMs + 60_000L
        // Poll the IMU every ~200 ms for 60 s (~300 samples) to measure real stillness pass rate & tilt drift.
        while (System.currentTimeMillis() < endMs && staticRunning) {
            val sample = onCurrentBurstSample()
            staticSamples += sample
            val remainMs = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
            staticSecondsLeft = ((remainMs + 999L) / 1000L).toInt()
            delay(200L)
        }
        staticResult = LifeboatAccuracyMath.evaluateStaticDriftTest(staticSamples.toList(), config)
        staticRunning = false
        staticSecondsLeft = 0
    }

    // --- Terrestrial A–B–A test state ---
    var abaStep by remember { mutableStateOf(AbaStep.SHOT_A) }
    var abaShotA by remember { mutableStateOf<AbaShotResult?>(null) }
    var abaShotB by remember { mutableStateOf<AbaShotResult?>(null) }
    var abaReduction by remember { mutableStateOf<AbaReductionResult?>(null) }
    var abaBurstBusy by remember { mutableStateOf(false) }
    var abaMessage by remember { mutableStateOf<String?>(null) }
    var lastBurstSigma by remember { mutableDoubleStateOf(0.0) }

    val liveSensor = liveState.sensor
    val liveAccelErr = abs(liveSensor.accelNormMps2 - STANDARD_GRAVITY_MPS2)
    val liveIsStill = (!liveSensor.hasAccelerometer || liveAccelErr <= config.accelThresholdMps2) &&
        (!liveSensor.hasGyroscope || liveSensor.gyroNormRadPerSec <= config.gyroThresholdRadPerSec)
    val rollErrorDeg = LifeboatAccuracyMath.rollErrorFromTargetDeg(
        opticalRollDeg = liveSensor.opticalRollDeg,
        targetRollDeg = abaStep.targetRollDeg
    )
    val rollAligned = LifeboatAccuracyMath.isRollAligned(
        opticalRollDeg = liveSensor.opticalRollDeg,
        step = abaStep,
        toleranceDeg = config.rollToleranceDeg
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("debug_benchmark_screen"),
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
            // Top back navigation bar
            item(key = "back_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            staticRunning = false
                            onBack()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("debug_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Back to Calibrate")
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "DEBUG / BENCHMARK",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Backyard Accuracy Benchmark",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Verify sensor noise floor, 180° roll-flip repeatability, and Camera2/IMU hardware readiness indoors or on a flat table.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Card 1: 60-second flat-surface static drift test
            item(key = "static_drift_card") {
                BenchmarkCard(
                    icon = Icons.Outlined.Speed,
                    title = "1. 60-Second Static Drift Test",
                    subtitle = "Place the phone flat on a steady table and start to measure stillness pass rate and tilt σ."
                ) {
                    // Live IMU stillness indicator strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = String.format(Locale.US, "|Δa| = %.3f m/s²  (≤ %.2f)", liveAccelErr, config.accelThresholdMps2),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = String.format(Locale.US, "|ω| = %.3f rad/s  (≤ %.3f)", liveSensor.gyroNormRadPerSec, config.gyroThresholdRadPerSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = if (liveIsStill) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (liveIsStill) "STILL" else "MOVING",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (liveIsStill) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (staticRunning) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (60 - staticSecondsLeft) / 60f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Recording… ${staticSecondsLeft}s remaining (${staticSamples.size} samples collected)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            if (staticRunning) {
                                // Stopping early evaluates whatever samples were already collected.
                                staticRunning = false
                                if (staticSamples.isNotEmpty()) {
                                    staticResult = LifeboatAccuracyMath.evaluateStaticDriftTest(
                                        staticSamples.toList(),
                                        config
                                    )
                                }
                            } else {
                                staticRunning = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("debug_static_test_button")
                    ) {
                        Text(
                            if (staticRunning) "Stop & Evaluate (${staticSecondsLeft}s left)"
                            else "Start 60s Flat-Surface Test"
                        )
                    }

                    val res = staticResult
                    if (res != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    MetricItem(
                                        label = "Pass Rate",
                                        value = String.format(Locale.US, "%.1f%%", res.stillnessPassRate * 100.0),
                                        accent = if (res.stillnessPassRate >= 0.8) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                    )
                                    MetricItem(
                                        label = "Tilt σ",
                                        value = String.format(Locale.US, "%.2f'", res.tiltSigmaArcMin),
                                        accent = if (res.tiltSigmaArcMin < 3.0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                    )
                                    MetricItem(
                                        label = "Elev Drift",
                                        value = String.format(Locale.US, "%+.2f'", res.altitudeDriftArcMin)
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%d/%d quiet samples over %.1fs • mean |Δa| %.3f m/s² • mean |ω| %.4f rad/s",
                                        res.quietSamples,
                                        res.totalSamples,
                                        res.durationSec,
                                        res.meanAccelErrorMps2,
                                        res.meanGyroNormRadPerSec
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Card 2: Single terrestrial A–B–A target test
            item(key = "terrestrial_aba_card") {
                BenchmarkCard(
                    icon = Icons.Outlined.SwapVert,
                    title = "2. Terrestrial A–B–A Target Test",
                    subtitle = "Aim at a distant roof edge or flagpole. Each phase auto-averages 3 stillness-gated readings: A (0°), B (180°), then A' (0°)."
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Next: ${abaStep.promptLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Live alt %.3f° • roll %+.1f° (err %+.1f°)",
                                    liveState.calibratedTrackingAltDeg,
                                    liveSensor.opticalRollDeg,
                                    rollErrorDeg
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            color = if (rollAligned) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (rollAligned) "ROLL OK" else "ALIGN ROLL",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (rollAligned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (abaBurstBusy) return@Button
                                val stepToRun = abaStep
                                abaBurstBusy = true
                                abaMessage = null
                                scope.launch {
                                    val burst = onSampleBurst(config, "Test ${stepToRun.shortLabel}")
                                    lastBurstSigma = burst.sigmaArcMin
                                    if (!burst.passed) {
                                        abaMessage = "REJECTED ${stepToRun.shortLabel}: ${burst.failureReason}"
                                    } else {
                                        val shot = AbaShotResult(
                                            step = stepToRun,
                                            bodyId = "BENCHMARK",
                                            limbCode = "CENTER",
                                            utcEpochMs = System.currentTimeMillis(),
                                            monotonicTimestampNs = burst.medianTimestampNs,
                                            thetaDeg = burst.meanAltitudeDeg,
                                            azimuthDeg = burst.meanAzimuthDeg,
                                            opticalRollDeg = burst.meanOpticalRollDeg,
                                            sigmaArcMin = burst.sigmaArcMin,
                                            quietSamples = burst.quietSamples,
                                            totalSamples = burst.totalSamples,
                                            usedOpticalFrames = burst.usedOpticalFrames,
                                            passedStillness = true
                                        )
                                        when (stepToRun) {
                                            AbaStep.SHOT_A -> {
                                                abaShotA = shot
                                                abaShotB = null
                                                abaReduction = null
                                                abaStep = AbaStep.SHOT_B
                                                abaMessage = String.format(
                                                    Locale.US,
                                                    "Shot A 3× avg saved: %.3f° • σ %.2f' • spread %.1f' (%d/%d quiet). Flip 180° for Shot B.",
                                                    shot.thetaDeg, shot.sigmaArcMin, burst.spreadArcMin, shot.quietSamples, shot.totalSamples
                                                )
                                            }
                                            AbaStep.SHOT_B -> {
                                                abaShotB = shot
                                                abaStep = AbaStep.SHOT_A_PRIME
                                                abaMessage = String.format(
                                                    Locale.US,
                                                    "Shot B 3× avg saved: %.3f° • σ %.2f' • spread %.1f' (%d/%d quiet). Return upright for Shot A'.",
                                                    shot.thetaDeg, shot.sigmaArcMin, burst.spreadArcMin, shot.quietSamples, shot.totalSamples
                                                )
                                            }
                                            AbaStep.SHOT_A_PRIME -> {
                                                val sA = abaShotA
                                                val sB = abaShotB
                                                if (sA != null && sB != null) {
                                                    val red = LifeboatAccuracyMath.reduceAbaSequence(
                                                        shotA = sA,
                                                        shotB = sB,
                                                        shotAPrime = shot,
                                                        windowSec = config.abaWindowSec
                                                    )
                                                    abaReduction = red
                                                    abaMessage = "Sequence complete: ${red.confidenceTier.displayLabel} — ${red.qualityReason}"
                                                }
                                                abaStep = AbaStep.SHOT_A
                                            }
                                        }
                                    }
                                    abaBurstBusy = false
                                }
                            },
                            enabled = !abaBurstBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("debug_aba_shoot_button")
                        ) {
                            Text(
                                if (abaBurstBusy) "Sampling 3×…" else "Shoot ${abaStep.shortLabel}"
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                abaStep = AbaStep.SHOT_A
                                abaShotA = null
                                abaShotB = null
                                abaReduction = null
                                abaMessage = null
                                lastBurstSigma = 0.0
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("debug_aba_reset_button")
                        ) {
                            Text("Reset")
                        }
                    }

                    if (abaMessage != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = abaMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (abaMessage.orEmpty().startsWith("REJECTED")) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }

                    // Live partial progress pills
                    val sA = abaShotA
                    val sB = abaShotB
                    if (sA != null || sB != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (sA != null) {
                                SmallShotPill(
                                    label = String.format(Locale.US, "A: %.3f° (σ %.1f')", sA.thetaDeg, sA.sigmaArcMin),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (sB != null) {
                                SmallShotPill(
                                    label = String.format(Locale.US, "B: %.3f° (σ %.1f')", sB.thetaDeg, sB.sigmaArcMin),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Final A–B–A reduction summary
                    val red = abaReduction
                    if (red != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val badgeColor = tierColor(red.confidenceTier, settings.nightVisionRed)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, badgeColor.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "θ_mid = %.4f°", red.thetaMidDeg),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Surface(
                                        color = badgeColor.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = red.confidenceTier.displayLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeColor,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    MetricItem("Δflip", String.format(Locale.US, "%+.2f'", red.deltaFlipArcMin))
                                    MetricItem("drift_AA", String.format(Locale.US, "%+.2f'", red.driftAAArcMin))
                                    MetricItem("Burst σ", String.format(Locale.US, "%.2f'", red.combinedSigmaArcMin))
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "θA %.3f° • θB %.3f° • θA' %.3f° • %.1fs • %d quiet\nt_mid: %s",
                                        red.shotA.thetaDeg,
                                        red.shotB.thetaDeg,
                                        red.shotAPrime.thetaDeg,
                                        red.durationSec,
                                        red.totalQuietSamples,
                                        utcFmt.format(Date(red.tMidEpochMs))
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (lastBurstSigma > 0.0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = String.format(Locale.US, "Last burst σ = %.2f'", lastBurstSigma),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Card 3: Full SensorManager & Camera2 hardware capability readout
            item(key = "capabilities_card") {
                val report = liveState.deviceCapabilities
                BenchmarkCard(
                    icon = Icons.Outlined.Memory,
                    title = "3. SensorManager & Camera2 Capabilities",
                    subtitle = "${report.deviceModel} • ${report.androidVersion}"
                ) {
                    if (!report.probed) {
                        Text(
                            text = "Hardware capability probe has not completed yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "IMU SENSORS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        report.sensors.forEach { sensor ->
                            CapabilityRow(
                                label = sensor.typeName.removePrefix("TYPE_"),
                                value = if (sensor.present) {
                                    String.format(Locale.US, "OK • %.0f Hz", sensor.maxRateHz)
                                } else {
                                    "MISSING"
                                },
                                ok = sensor.present
                            )
                            if (sensor.present) {
                                Text(
                                    text = "${sensor.sensorName} (${sensor.vendor}) • res ${sensor.resolution}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        Spacer(modifier = Modifier.height(8.dp))

                        val cam = report.camera
                        Text(
                            text = "REAR CAMERA2 (ID ${cam.cameraId})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        CapabilityRow("Hardware Level", cam.hardwareLevelLabel, cam.available)
                        CapabilityRow(
                            "OIS Status",
                            when {
                                !cam.oisSupported -> "Not present (good)"
                                cam.oisCanDisable -> "Supported • Can disable"
                                else -> "Locked ON (bias risk)"
                            },
                            !cam.oisSupported || cam.oisCanDisable
                        )
                        CapabilityRow("Manual AF Infinity", if (cam.manualFocusInfinitySupported) "Supported" else "Unavailable", cam.manualFocusInfinitySupported)
                        CapabilityRow("AE Lock", if (cam.aeLockSupported) "Supported" else "Unavailable", cam.aeLockSupported)
                        CapabilityRow("Manual Exposure", if (cam.manualExposureSupported) "Supported" else "Unavailable", cam.manualExposureSupported)
                        CapabilityRow("ISO Range", cam.isoRangeLabel, cam.isoRangeLabel != "N/A")
                        CapabilityRow("Exposure Range", cam.exposureRangeLabel, cam.exposureRangeLabel != "N/A")
                        CapabilityRow("Intrinsic Cal", cam.intrinsicSummary, cam.intrinsicCalibrationAvailable)
                        CapabilityRow("Lens Distortion", if (cam.distortionAvailable) "Available" else "Unavailable", cam.distortionAvailable)
                        CapabilityRow("Lens Pose", if (cam.lensPoseAvailable) "Available" else "Unavailable", cam.lensPoseAvailable)
                        CapabilityRow(
                            "Timestamp Source",
                            cam.sensorTimestampSourceLabel,
                            cam.sensorTimestampSourceLabel.startsWith("REALTIME")
                        )
                    }
                }
            }

            item(key = "bottom_space") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun BenchmarkCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun MetricItem(
    label: String,
    value: String,
    accent: Color = MaterialTheme.colorScheme.onSurface
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, color = accent, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SmallShotPill(label: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun CapabilityRow(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// Theme-safe badge color helper keeping Night-Vision Red strictly red-spectrum.
private fun tierColor(tier: SightConfidenceTier, nightVisionRed: Boolean): Color = when {
    nightVisionRed -> when (tier) {
        SightConfidenceTier.HIGH -> Color(0xFFFF8A65)
        SightConfidenceTier.MEDIUM -> Color(0xFFFF5247)
        SightConfidenceTier.LOW -> Color(0xFFD92B20)
    }
    else -> when (tier) {
        SightConfidenceTier.HIGH -> Color(0xFF34D399)
        SightConfidenceTier.MEDIUM -> Color(0xFFF2B84B)
        SightConfidenceTier.LOW -> Color(0xFFFF6B5B)
    }
}
