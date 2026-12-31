package com.example.sensors

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Standard Earth gravity used for the stillness gate: | |a| - g | <= threshold.
 */
const val STANDARD_GRAVITY_MPS2 = 9.80665

/**
 * Step indicator for the 3-shot surveyor Face-Left / Face-Right (A–B–A) capture bracket.
 * - Shot A: normal portrait (camera at top, optical roll ~ 0°).
 * - Shot B: upside-down portrait (rolled 180° around optical axis, |roll| ~ 180°).
 * - Shot A': returned to normal portrait (optical roll ~ 0°).
 */
enum class AbaStep(
    val shortLabel: String,
    val promptLabel: String,
    val targetRollDeg: Double
) {
    SHOT_A("A", "Shot A • Upright (0°)", 0.0),
    SHOT_B("B", "Shot B • Flip 180°", 180.0),
    SHOT_A_PRIME("A'", "Shot A' • Return Upright (0°)", 0.0);

    fun next(): AbaStep = when (this) {
        SHOT_A -> SHOT_B
        SHOT_B -> SHOT_A_PRIME
        SHOT_A_PRIME -> SHOT_A
    }
}

/**
 * Tiered quality badge saved alongside each reduced Ho in the logbook.
 */
enum class SightConfidenceTier(val code: String, val displayLabel: String) {
    HIGH("HIGH", "HIGH"),
    MEDIUM("MEDIUM", "MEDIUM"),
    LOW("LOW", "LOW / RE-SHOOT");

    companion object {
        fun fromCode(raw: String?): SightConfidenceTier? = when (raw?.uppercase(Locale.US)) {
            "HIGH" -> HIGH
            "MEDIUM" -> MEDIUM
            "LOW" -> LOW
            else -> null
        }
    }
}

/**
 * Single IMU or camera-synchronized sample captured during a short (~1s) burst.
 */
data class BurstImuSample(
    val timestampNs: Long,
    val altitudeDeg: Double,
    val azimuthDeg: Double,
    val opticalRollDeg: Double,
    val accelNormMps2: Double,
    val gyroNormRadPerSec: Double,
    val hasAccel: Boolean = true,
    val hasGyro: Boolean = true,
    val fromOpticalLock: Boolean = false
) {
    val accelErrorMps2: Double get() = abs(accelNormMps2 - STANDARD_GRAVITY_MPS2)

    fun isQuiet(accelThresholdMps2: Double, gyroThresholdRadPerSec: Double): Boolean {
        val accelOk = !hasAccel || accelErrorMps2 <= accelThresholdMps2
        val gyroOk = !hasGyro || gyroNormRadPerSec <= gyroThresholdRadPerSec
        return accelOk && gyroOk
    }
}

/**
 * Sea-state presets balancing stillness-gate acceptance against wave-period averaging.
 * Wider thresholds keep bursts from rejecting every sample on a moving boat while longer
 * windows average across swell periods.
 */
enum class SeaStateProfile(
    val code: String,
    val shortLabel: String,
    val displayName: String,
    val burstSampleCount: Int,
    val burstDurationMs: Long,
    val accelThresholdMps2: Double,
    val gyroThresholdRadPerSec: Double,
    val minAbaWindowSec: Int,
    val description: String
) {
    CALM_ASHORE(
        code = "CALM_ASHORE",
        shortLabel = "Calm",
        displayName = "Calm / Ashore",
        burstSampleCount = 18,
        burstDurationMs = 1000L,
        accelThresholdMps2 = 0.08,
        gyroThresholdRadPerSec = 0.020,
        minAbaWindowSec = 60,
        description = "Tight gate for ashore or glass-calm water (3 × 1 s bursts)."
    ),
    MODERATE_SWELL(
        code = "MODERATE_SWELL",
        shortLabel = "Swell",
        displayName = "Moderate Swell",
        burstSampleCount = 24,
        burstDurationMs = 4000L,
        accelThresholdMps2 = 0.35,
        gyroThresholdRadPerSec = 0.080,
        minAbaWindowSec = 90,
        description = "Wider gate & 4 s averaging across chop or light swell (2 × 4 s)."
    ),
    ROUGH_SEAS(
        code = "ROUGH_SEAS",
        shortLabel = "Rough",
        displayName = "Rough / Offshore",
        burstSampleCount = 30,
        burstDurationMs = 8000L,
        accelThresholdMps2 = 0.85,
        gyroThresholdRadPerSec = 0.160,
        minAbaWindowSec = 120,
        description = "Wide gate & 8 s averaging across a full ocean swell cycle (1 × 8 s)."
    );

    companion object {
        fun fromCode(code: String?): SeaStateProfile =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: CALM_ASHORE
    }
}

/**
 * Configurable stillness and bracket timing limits for the Lifeboat accuracy pipeline.
 */
data class StillnessGateConfig(
    val burstSampleCount: Int = 18,
    val accelThresholdMps2: Double = 0.08,
    val gyroThresholdRadPerSec: Double = 0.02,
    val minQuietSamples: Int = 5,
    val abaWindowSec: Int = 60,
    val rollToleranceDeg: Double = LifeboatAccuracyMath.DEFAULT_ABA_ROLL_TOLERANCE_DEG,
    val burstDurationMs: Long = 1000L
) {
    val recommendedReadingCount: Int
        get() = when {
            burstDurationMs >= 6000L -> 1
            burstDurationMs >= 2500L -> 2
            else -> 3
        }
}

/**
 * Result of applying the stillness gate to a single shot's burst samples.
 */
data class BurstEvaluationResult(
    val passed: Boolean,
    val totalSamples: Int,
    val quietSamples: Int,
    val meanAltitudeDeg: Double,
    val meanAzimuthDeg: Double,
    val meanOpticalRollDeg: Double,
    val sigmaArcMin: Double,
    val passRate: Double,
    val usedOpticalFrames: Int,
    val meanAccelErrorMps2: Double,
    val meanGyroNormRadPerSec: Double,
    val medianTimestampNs: Long,
    val failureReason: String? = null,
    val readingCount: Int = 1,
    val spreadArcMin: Double = 0.0
)

/**
 * One completed burst shot inside an A–B–A sequence (with exact UTC timestamp and quality stats).
 */
data class AbaShotResult(
    val step: AbaStep,
    val bodyId: String,
    val limbCode: String,
    val utcEpochMs: Long,
    val monotonicTimestampNs: Long,
    val thetaDeg: Double,
    val azimuthDeg: Double,
    val opticalRollDeg: Double,
    val sigmaArcMin: Double,
    val quietSamples: Int,
    val totalSamples: Int,
    val usedOpticalFrames: Int,
    val passedStillness: Boolean
)

/**
 * Linearly drift-compensated A–B–A midpoint solution cancelling perpendicular accelerometer bias
 * and camera-to-IMU pitch boresight offset.
 */
data class AbaReductionResult(
    val shotA: AbaShotResult,
    val shotB: AbaShotResult,
    val shotAPrime: AbaShotResult,
    val tMidEpochMs: Long,
    val durationSec: Double,
    val thetaAAInterpolatedDeg: Double,
    val thetaMidDeg: Double,
    val deltaFlipDeg: Double,
    val deltaFlipArcMin: Double,
    val driftAADeg: Double,
    val driftAAArcMin: Double,
    val combinedSigmaArcMin: Double,
    val totalQuietSamples: Int,
    val withinWindow: Boolean,
    val confidenceTier: SightConfidenceTier,
    val qualityReason: String,
    val flipConsistentWithHistory: Boolean? = null
)

/**
 * 2-point A–B (0° -> 180°) flip average cancelling perpendicular accelerometer bias and
 * camera-to-IMU pitch boresight offset without a return A' drift-check shot.
 */
data class AbReductionResult(
    val shotA: AbaShotResult,
    val shotB: AbaShotResult,
    val tMidEpochMs: Long,
    val durationSec: Double,
    val thetaMidDeg: Double,
    val deltaFlipDeg: Double,
    val deltaFlipArcMin: Double,
    val combinedSigmaArcMin: Double,
    val totalQuietSamples: Int,
    val withinWindow: Boolean,
    val confidenceTier: SightConfidenceTier,
    val qualityReason: String,
    val flipConsistentWithHistory: Boolean? = null
)

/**
 * Result of a 60-second flat-surface static drift test in Debug / Backyard Benchmark mode.
 */
data class StaticDriftTestResult(
    val durationSec: Double,
    val totalSamples: Int,
    val quietSamples: Int,
    val stillnessPassRate: Double,
    val meanAltitudeDeg: Double,
    val tiltSigmaArcMin: Double,
    val altitudeDriftArcMin: Double,
    val meanAccelErrorMps2: Double,
    val meanGyroNormRadPerSec: Double
)

/**
 * Pure math helpers for the Lifeboat-Grade A–B–A Roll-Flip Capture Pipeline:
 * - Full 180° optical-axis roll alignment check
 * - Monotonic stillness gating (accel norm & gyro norm)
 * - Linear drift-compensated midpoint elevation calculation
 * - Tiered confidence badge scoring (HIGH / MEDIUM / LOW)
 */
object LifeboatAccuracyMath {

    const val DEFAULT_ABA_ROLL_TOLERANCE_DEG = 20.0
    const val MAX_ALTITUDE_ROLL_TOLERANCE_DEG = 40.0

    /**
     * Gives you a little extra sideways tilt wiggle room when aiming high up in the sky.
     * Near the horizon it allows 20°. High up near straight overhead it grows up to 40°
     * because the phone's tilt sensor gets jittery when looking almost straight up.
     */
    fun effectiveRollToleranceDeg(
        altitudeDeg: Double,
        baseToleranceDeg: Double = DEFAULT_ABA_ROLL_TOLERANCE_DEG
    ): Double {
        val clampedBase = baseToleranceDeg.coerceIn(5.0, MAX_ALTITUDE_ROLL_TOLERANCE_DEG)
        val cosAlt = cos(altitudeDeg.coerceIn(-80.0, 80.0) * (PI / 180.0)).coerceAtLeast(0.25)
        val baseRad = clampedBase * (PI / 180.0)
        val scaledDeg = atan2(tan(baseRad), cosAlt) * (180.0 / PI)
        return scaledDeg.coerceIn(clampedBase, MAX_ALTITUDE_ROLL_TOLERANCE_DEG)
    }

    /**
     * Shortest signed angular gap in degrees between current [opticalRollDeg] and [targetRollDeg].
     * Handles wrap-around at ±180° cleanly (e.g. -179° is only +2° away from +179°).
     */
    fun rollErrorFromTargetDeg(opticalRollDeg: Double, targetRollDeg: Double): Double =
        BackCameraOrientationMath.wrapSignedDegrees(opticalRollDeg - targetRollDeg)

    fun isRollAligned(
        opticalRollDeg: Double,
        step: AbaStep,
        toleranceDeg: Double = DEFAULT_ABA_ROLL_TOLERANCE_DEG,
        altitudeDeg: Double = 0.0
    ): Boolean {
        val effTolerance = effectiveRollToleranceDeg(altitudeDeg, toleranceDeg)
        return abs(rollErrorFromTargetDeg(opticalRollDeg, step.targetRollDeg)) <= effTolerance
    }

    /**
     * Applies the stillness gate to [samples], rejecting any sample where accel deviates from
     * 9.80665 m/s² or gyro norm exceeds threshold. Requires at least [config.minQuietSamples]
     * quiet samples to survive; otherwise rejects and returns a clear re-shoot prompt.
     */
    fun evaluateBurstStillness(
        samples: List<BurstImuSample>,
        config: StillnessGateConfig = StillnessGateConfig()
    ): BurstEvaluationResult {
        if (samples.isEmpty()) {
            return BurstEvaluationResult(
                passed = false,
                totalSamples = 0,
                quietSamples = 0,
                meanAltitudeDeg = 0.0,
                meanAzimuthDeg = 0.0,
                meanOpticalRollDeg = 0.0,
                sigmaArcMin = 0.0,
                passRate = 0.0,
                usedOpticalFrames = 0,
                meanAccelErrorMps2 = 0.0,
                meanGyroNormRadPerSec = 0.0,
                medianTimestampNs = 0L,
                failureReason = "No sensor samples received."
            )
        }

        val quiet = samples.filter {
            it.isQuiet(config.accelThresholdMps2, config.gyroThresholdRadPerSec)
        }
        val total = samples.size
        val quietCount = quiet.size
        val passRate = quietCount.toDouble() / total.toDouble()
        val avgAccelErr = samples.map { it.accelErrorMps2 }.average()
        val avgGyro = samples.map { it.gyroNormRadPerSec }.average()
        val midNs = samples.map { it.timestampNs }.sorted()[total / 2]
        val pool = if (quiet.isNotEmpty()) quiet else samples

        val meanAlt = pool.map { it.altitudeDeg }.average()
        val sigmaArcMin = computeSampleStdDevArcMin(pool.map { it.altitudeDeg })
        val meanAz = circularMeanDeg(pool.map { it.azimuthDeg })
        val meanRoll = circularMeanSignedDeg(pool.map { it.opticalRollDeg })
        val opticalFrames = quiet.count { it.fromOpticalLock }
        val passed = quietCount >= config.minQuietSamples

        val reason = if (!passed) {
            String.format(
                Locale.US,
                "Only %d/%d quiet samples survived (need %d). Hold steady — |Δa| %.2f m/s², |ω| %.3f rad/s.",
                quietCount,
                total,
                config.minQuietSamples,
                avgAccelErr,
                avgGyro
            )
        } else null

        return BurstEvaluationResult(
            passed = passed,
            totalSamples = total,
            quietSamples = quietCount,
            meanAltitudeDeg = meanAlt,
            meanAzimuthDeg = meanAz,
            meanOpticalRollDeg = meanRoll,
            sigmaArcMin = sigmaArcMin,
            passRate = passRate,
            usedOpticalFrames = opticalFrames,
            meanAccelErrorMps2 = avgAccelErr,
            meanGyroNormRadPerSec = avgGyro,
            medianTimestampNs = midNs,
            failureReason = reason
        )
    }

    /**
     * Averages multiple stillness-gated burst readings (used for automatic 3-reading averaging
     * on each A–B–A 180° flip phase: Shot A, Shot B, and Shot A').
     * Fails immediately if the list is empty or any individual reading failed the stillness gate.
     * Uses max(RMS inner burst σ, inter-reading σ) so scatter between the 3 readings is never hidden.
     */
    fun averageBurstEvaluations(
        evaluations: List<BurstEvaluationResult>,
        failedReadingIndex: Int? = null
    ): BurstEvaluationResult {
        if (evaluations.isEmpty()) {
            return BurstEvaluationResult(
                passed = false,
                totalSamples = 0,
                quietSamples = 0,
                meanAltitudeDeg = 0.0,
                meanAzimuthDeg = 0.0,
                meanOpticalRollDeg = 0.0,
                sigmaArcMin = 0.0,
                passRate = 0.0,
                usedOpticalFrames = 0,
                meanAccelErrorMps2 = 0.0,
                meanGyroNormRadPerSec = 0.0,
                medianTimestampNs = 0L,
                failureReason = "No burst readings collected.",
                readingCount = 0,
                spreadArcMin = 0.0
            )
        }

        val failedIdx = failedReadingIndex
            ?: evaluations.indexOfFirst { !it.passed }.takeIf { it >= 0 }
        if (failedIdx != null) {
            val bad = evaluations.getOrNull(failedIdx) ?: evaluations.last()
            val detail = bad.failureReason ?: "Stillness gate failed."
            return bad.copy(
                passed = false,
                readingCount = evaluations.size,
                failureReason = "Reading ${failedIdx + 1}/${evaluations.size.coerceAtLeast(failedIdx + 1)} failed: $detail"
            )
        }

        val alts = evaluations.map { it.meanAltitudeDeg }
        val meanAlt = alts.average()
        val spreadArcMin = ((alts.maxOrNull() ?: meanAlt) - (alts.minOrNull() ?: meanAlt)) * 60.0
        val rmsInnerSigmaArcMin = sqrt(evaluations.map { it.sigmaArcMin * it.sigmaArcMin }.average())
        val interReadingSigmaArcMin = computeSampleStdDevArcMin(alts)
        val combinedSigmaArcMin = maxOf(rmsInnerSigmaArcMin, interReadingSigmaArcMin)

        val totalSamples = evaluations.sumOf { it.totalSamples }
        val quietSamples = evaluations.sumOf { it.quietSamples }
        val passRate = if (totalSamples > 0) quietSamples.toDouble() / totalSamples.toDouble() else 0.0
        val sortedTs = evaluations.map { it.medianTimestampNs }.sorted()

        return BurstEvaluationResult(
            passed = true,
            totalSamples = totalSamples,
            quietSamples = quietSamples,
            meanAltitudeDeg = meanAlt,
            meanAzimuthDeg = circularMeanDeg(evaluations.map { it.meanAzimuthDeg }),
            meanOpticalRollDeg = circularMeanSignedDeg(evaluations.map { it.meanOpticalRollDeg }),
            sigmaArcMin = combinedSigmaArcMin,
            passRate = passRate,
            usedOpticalFrames = evaluations.sumOf { it.usedOpticalFrames },
            meanAccelErrorMps2 = evaluations.map { it.meanAccelErrorMps2 }.average(),
            meanGyroNormRadPerSec = evaluations.map { it.meanGyroNormRadPerSec }.average(),
            medianTimestampNs = sortedTs[sortedTs.size / 2],
            failureReason = null,
            readingCount = evaluations.size,
            spreadArcMin = spreadArcMin
        )
    }

    /**
     * Combines Shot A (0°) and Shot B (180°) into a bias-cancelled 2-point average:
     * - Simple midpoint elevation `theta_mid = (theta_A + theta_B) / 2`
     * - Diagnostic flip residual `delta_flip = (theta_A - theta_B) / 2`
     * - Scores up to MEDIUM because no return A' drift check was captured.
     */
    fun reduceAbSequence(
        shotA: AbaShotResult,
        shotB: AbaShotResult,
        windowSec: Int = 60,
        recentDeltaFlipArcMinHistory: List<Double> = emptyList()
    ): AbReductionResult {
        val totalSpanMs = (shotB.utcEpochMs - shotA.utcEpochMs).coerceAtLeast(0L)
        val durationSec = totalSpanMs / 1000.0
        val withinWindow = durationSec <= windowSec.toDouble()
        val thetaMid = 0.5 * (shotA.thetaDeg + shotB.thetaDeg)
        val deltaFlipDeg = (shotA.thetaDeg - shotB.thetaDeg) / 2.0
        val deltaFlipArcMin = deltaFlipDeg * 60.0
        val combinedSigmaArcMin = sqrt(
            (shotA.sigmaArcMin * shotA.sigmaArcMin + shotB.sigmaArcMin * shotB.sigmaArcMin) / 2.0
        )
        val totalQuiet = shotA.quietSamples + shotB.quietSamples
        val allBurstsPassed = shotA.passedStillness && shotB.passedStillness

        val flipConsistent: Boolean? = if (recentDeltaFlipArcMinHistory.size >= 2) {
            val sorted = recentDeltaFlipArcMinHistory.map { abs(it) }.sorted()
            val median = sorted[sorted.size / 2]
            abs(abs(deltaFlipArcMin) - median) <= 10.0
        } else {
            null
        }

        val (tier, reason) = when {
            !allBurstsPassed -> SightConfidenceTier.LOW to "Stillness gate failed (<5 quiet samples)"
            !withinWindow -> SightConfidenceTier.LOW to "A–B exceeded time window"
            combinedSigmaArcMin > 10.0 -> SightConfidenceTier.LOW to String.format(
                Locale.US,
                "High burst noise (σ %.1f' > 10')",
                combinedSigmaArcMin
            )
            else -> {
                val notes = buildList {
                    add(String.format(Locale.US, "σ %.1f'", combinedSigmaArcMin))
                    if (flipConsistent == false) add("Δflip shifted")
                    add("no A' drift check")
                }
                SightConfidenceTier.MEDIUM to "A–B 2-pt (${notes.joinToString(", ")})"
            }
        }

        return AbReductionResult(
            shotA = shotA,
            shotB = shotB,
            tMidEpochMs = (shotA.utcEpochMs + shotB.utcEpochMs) / 2L,
            durationSec = durationSec,
            thetaMidDeg = thetaMid,
            deltaFlipDeg = deltaFlipDeg,
            deltaFlipArcMin = deltaFlipArcMin,
            combinedSigmaArcMin = combinedSigmaArcMin,
            totalQuietSamples = totalQuiet,
            withinWindow = withinWindow,
            confidenceTier = tier,
            qualityReason = reason,
            flipConsistentWithHistory = flipConsistent
        )
    }

    /**
     * Combines Shot A (0°), Shot B (180°), and Shot A' (0°) into a single bias-cancelled elevation:
     * - Linearly interpolates A and A' to Shot B's UTC timestamp `t_mid = t_B`
     * - Averages interpolated A/A' with B to cancel perpendicular accel bias & boresight offset
     * - Computes diagnostic `delta_flip = (theta_A - theta_B) / 2` and `drift_AA = theta_A' - theta_A`
     * - Assigns HIGH / MEDIUM / LOW confidence tier.
     */
    fun reduceAbaSequence(
        shotA: AbaShotResult,
        shotB: AbaShotResult,
        shotAPrime: AbaShotResult,
        windowSec: Int = 60,
        recentDeltaFlipArcMinHistory: List<Double> = emptyList()
    ): AbaReductionResult {
        val totalSpanMs = (shotAPrime.utcEpochMs - shotA.utcEpochMs).coerceAtLeast(0L)
        val durationSec = totalSpanMs / 1000.0
        val withinWindow = durationSec <= windowSec.toDouble()

        val alpha = if (shotAPrime.utcEpochMs > shotA.utcEpochMs) {
            ((shotB.utcEpochMs - shotA.utcEpochMs).toDouble() / totalSpanMs.toDouble())
                .coerceIn(0.0, 1.0)
        } else {
            0.5
        }

        val thetaAAInterp = shotA.thetaDeg + alpha * (shotAPrime.thetaDeg - shotA.thetaDeg)
        val thetaMid = 0.5 * (thetaAAInterp + shotB.thetaDeg)
        val deltaFlipDeg = (shotA.thetaDeg - shotB.thetaDeg) / 2.0
        val deltaFlipArcMin = deltaFlipDeg * 60.0
        val driftAADeg = shotAPrime.thetaDeg - shotA.thetaDeg
        val driftAAArcMin = driftAADeg * 60.0

        val combinedSigmaArcMin = sqrt(
            (shotA.sigmaArcMin * shotA.sigmaArcMin +
                shotB.sigmaArcMin * shotB.sigmaArcMin +
                shotAPrime.sigmaArcMin * shotAPrime.sigmaArcMin) / 3.0
        )
        val totalQuiet = shotA.quietSamples + shotB.quietSamples + shotAPrime.quietSamples
        val allBurstsPassed = shotA.passedStillness && shotB.passedStillness && shotAPrime.passedStillness

        // Compare |delta_flip| against the median of recent A–B–A pairs (if at least 2 exist).
        val flipConsistent: Boolean? = if (recentDeltaFlipArcMinHistory.size >= 2) {
            val sorted = recentDeltaFlipArcMinHistory.map { abs(it) }.sorted()
            val median = sorted[sorted.size / 2]
            abs(abs(deltaFlipArcMin) - median) <= 10.0
        } else {
            null
        }

        val (tier, reason) = evaluateConfidenceTier(
            isAbaComplete = true,
            allBurstsPassed = allBurstsPassed,
            withinWindow = withinWindow,
            sigmaArcMin = combinedSigmaArcMin,
            driftAAArcMin = driftAAArcMin,
            flipConsistentWithHistory = flipConsistent
        )

        return AbaReductionResult(
            shotA = shotA,
            shotB = shotB,
            shotAPrime = shotAPrime,
            tMidEpochMs = shotB.utcEpochMs,
            durationSec = durationSec,
            thetaAAInterpolatedDeg = thetaAAInterp,
            thetaMidDeg = thetaMid,
            deltaFlipDeg = deltaFlipDeg,
            deltaFlipArcMin = deltaFlipArcMin,
            driftAADeg = driftAADeg,
            driftAAArcMin = driftAAArcMin,
            combinedSigmaArcMin = combinedSigmaArcMin,
            totalQuietSamples = totalQuiet,
            withinWindow = withinWindow,
            confidenceTier = tier,
            qualityReason = reason,
            flipConsistentWithHistory = flipConsistent
        )
    }

    /**
     * Quality gate policy matching the Lifeboat specification:
     * - HIGH (Green): A–B–A complete, quiet bursts passed, sigma < 3', |drift_AA| < 5', consistent Δflip.
     * - MEDIUM (Amber): A–B–A complete, quiet bursts passed, sigma 3'–10' or moderate drift (5'–10') or Δflip shift.
     * - LOW (Red): Failed stillness gate, |drift_AA| > 10', sigma > 10', outside window, or single-shot fallback.
     */
    fun evaluateConfidenceTier(
        isAbaComplete: Boolean,
        allBurstsPassed: Boolean,
        withinWindow: Boolean,
        sigmaArcMin: Double,
        driftAAArcMin: Double,
        flipConsistentWithHistory: Boolean? = null
    ): Pair<SightConfidenceTier, String> {
        if (!isAbaComplete) {
            return SightConfidenceTier.LOW to "Single-shot fallback (no 180° flip)"
        }
        if (!allBurstsPassed) {
            return SightConfidenceTier.LOW to "Stillness gate failed (<5 quiet samples)"
        }
        if (!withinWindow) {
            return SightConfidenceTier.LOW to "A–B–A exceeded time window"
        }
        val absDrift = abs(driftAAArcMin)
        if (absDrift > 10.0) {
            return SightConfidenceTier.LOW to String.format(Locale.US, "Excessive drift (%.1f' > 10')", absDrift)
        }
        if (sigmaArcMin > 10.0) {
            return SightConfidenceTier.LOW to String.format(Locale.US, "High burst noise (σ %.1f' > 10')", sigmaArcMin)
        }
        val flipOk = flipConsistentWithHistory != false
        if (sigmaArcMin < 3.0 && absDrift < 5.0 && flipOk) {
            return SightConfidenceTier.HIGH to String.format(
                Locale.US,
                "Quiet A–B–A • σ %.1f' • drift %.1f'",
                sigmaArcMin,
                absDrift
            )
        }
        val reasonParts = buildList {
            if (sigmaArcMin >= 3.0) add(String.format(Locale.US, "σ %.1f'", sigmaArcMin))
            if (absDrift >= 5.0) add(String.format(Locale.US, "drift %.1f'", absDrift))
            if (!flipOk) add("Δflip shifted")
        }
        return SightConfidenceTier.MEDIUM to "A–B–A usable (${reasonParts.joinToString(", ")})"
    }

    /**
     * Evaluates a flat-surface static drift test log (typically 60 seconds).
     */
    fun evaluateStaticDriftTest(
        samples: List<BurstImuSample>,
        config: StillnessGateConfig = StillnessGateConfig()
    ): StaticDriftTestResult {
        if (samples.isEmpty()) {
            return StaticDriftTestResult(
                durationSec = 0.0,
                totalSamples = 0,
                quietSamples = 0,
                stillnessPassRate = 0.0,
                meanAltitudeDeg = 0.0,
                tiltSigmaArcMin = 0.0,
                altitudeDriftArcMin = 0.0,
                meanAccelErrorMps2 = 0.0,
                meanGyroNormRadPerSec = 0.0
            )
        }
        val sorted = samples.sortedBy { it.timestampNs }
        val durationSec = ((sorted.last().timestampNs - sorted.first().timestampNs).coerceAtLeast(0L)) / 1e9
        val quietCount = sorted.count { it.isQuiet(config.accelThresholdMps2, config.gyroThresholdRadPerSec) }
        val alts = sorted.map { it.altitudeDeg }
        val headCount = (sorted.size / 10).coerceIn(1, 20)
        val startMean = alts.take(headCount).average()
        val endMean = alts.takeLast(headCount).average()

        return StaticDriftTestResult(
            durationSec = durationSec,
            totalSamples = sorted.size,
            quietSamples = quietCount,
            stillnessPassRate = quietCount.toDouble() / sorted.size.toDouble(),
            meanAltitudeDeg = alts.average(),
            tiltSigmaArcMin = computeSampleStdDevArcMin(alts),
            altitudeDriftArcMin = (endMean - startMean) * 60.0,
            meanAccelErrorMps2 = sorted.map { it.accelErrorMps2 }.average(),
            meanGyroNormRadPerSec = sorted.map { it.gyroNormRadPerSec }.average()
        )
    }

    /**
     * Sample standard deviation (Bessel-corrected n-1) converted to arcminutes.
     */
    fun computeSampleStdDevArcMin(valuesDeg: List<Double>): Double {
        if (valuesDeg.size < 2) return 0.0
        val mean = valuesDeg.average()
        var sumSq = 0.0
        for (v in valuesDeg) {
            val d = v - mean
            sumSq += d * d
        }
        val variance = sumSq / (valuesDeg.size - 1)
        return sqrt(variance.coerceAtLeast(0.0)) * 60.0
    }

    private fun circularMeanDeg(anglesDeg: List<Double>): Double {
        if (anglesDeg.isEmpty()) return 0.0
        val rad = Math.PI / 180.0
        val sinSum = anglesDeg.sumOf { kotlin.math.sin(it * rad) }
        val cosSum = anglesDeg.sumOf { kotlin.math.cos(it * rad) }
        return BackCameraOrientationMath.normalizeAzimuth(kotlin.math.atan2(sinSum, cosSum) / rad)
    }

    private fun circularMeanSignedDeg(anglesDeg: List<Double>): Double {
        if (anglesDeg.isEmpty()) return 0.0
        val rad = Math.PI / 180.0
        val sinSum = anglesDeg.sumOf { kotlin.math.sin(it * rad) }
        val cosSum = anglesDeg.sumOf { kotlin.math.cos(it * rad) }
        return kotlin.math.atan2(sinSum, cosSum) / rad
    }
}
