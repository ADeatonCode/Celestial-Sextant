package com.example.ui.capture

import com.example.almanac.AlmanacEngine
import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.data.SextantSettings
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import com.example.sensors.BackCameraOrientationMath
import com.example.sensors.BurstEvaluationResult
import com.example.sensors.BurstImuSample
import com.example.sensors.LifeboatAccuracyMath
import com.example.sensors.OpticalLockState
import com.example.sensors.SensorTelemetry
import com.example.sensors.SightConfidenceTier
import com.example.sensors.StillnessGateConfig
import com.example.ui.AveragedSightResult
import com.example.ui.BurstCaptureState
import com.example.ui.SextantViewModel
import com.example.ui.ThreeSightAverageHelper
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Pure Kotlin capture math and burst sampling use-case extracted from [SextantViewModel]
 * so optical lock filtering, stillness-gated bursts, trimmed averaging, and sight record
 * construction can be unit-tested directly without an Android ViewModel or sensors.
 */
object SightCaptureMath {
    const val MAX_OPTICAL_LOCK_AGE_MS = 350L
    const val MIN_OPTICAL_LOCK_CONFIDENCE = 0.2f

    fun isOpticalLockFrameUsable(
        lock: OpticalLockState,
        nowMs: Long,
        lastFrameTsMs: Long
    ): Boolean {
        val isFresh = (nowMs - lock.timestampMs) in 0L..MAX_OPTICAL_LOCK_AGE_MS
        val limbOk = if (lock.lockedBodyId.equals("SUN", true) || lock.lockedBodyId.equals("MOON", true)) {
            lock.limbDetected && (lock.chosenLimb == "LOWER" || lock.chosenLimb == "UPPER")
        } else {
            true
        }
        return lock.enabled &&
            lock.isLocked &&
            isFresh &&
            !lock.frameRejectedFastMotion &&
            lock.confidence >= MIN_OPTICAL_LOCK_CONFIDENCE &&
            lock.timestampMs > lastFrameTsMs &&
            limbOk
    }

    // Drops the highest and lowest trimFraction of readings so a single bump can't ruin a sight.
    fun trimmedMean(values: List<Double>, trimFraction: Double = 0.2): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val trim = if (sorted.size >= 5) (sorted.size * trimFraction).toInt().coerceAtLeast(1) else 0
        val kept = sorted.subList(trim, sorted.size - trim)
        return kept.average()
    }

    // Spike-proof circular average for compass directions (handles 359° -> 1° wrap-around cleanly).
    fun trimmedCircularMeanDeg(anglesDeg: List<Double>, trimFraction: Double = 0.2): Double {
        if (anglesDeg.isEmpty()) return 0.0
        val rad = PI / 180.0
        val roughMeanDeg = AlmanacEngine.normalizeDegrees(
            atan2(anglesDeg.map { sin(it * rad) }.average(), anglesDeg.map { cos(it * rad) }.average()) / rad
        )
        val sortedOffsets = anglesDeg.map { BackCameraOrientationMath.wrapSignedDegrees(it - roughMeanDeg) }.sorted()
        val trim = if (sortedOffsets.size >= 5) (sortedOffsets.size * trimFraction).toInt().coerceAtLeast(1) else 0
        val keptOffsets = sortedOffsets.subList(trim, sortedOffsets.size - trim)
        return AlmanacEngine.normalizeDegrees(roughMeanDeg + keptOffsets.average())
    }

    fun buildAutoSightRecord(
        userId: String,
        fixId: String,
        lockedBody: CelestialBody,
        lockedLimb: ObservedLimb,
        prefs: SextantSettings,
        avg: AveragedSightResult,
        readingSigmaArcMin: Double,
        liveFusedAzimuthDeg: Double,
        isUnidentified: Boolean,
        notes: String
    ): SightRecord {
        val spreadTag = String.format(
            Locale.US,
            if (isUnidentified) "NEEDS ID • Auto 3-reading avg (spread %.1f')" else "Auto 3-reading avg (spread %.1f')",
            avg.spreadArcMin
        )
        val lockTag = when {
            avg.totalOpticalFrames >= 9 -> " • Optical Lock"
            avg.anySensorFallback -> " • Sensor fallback"
            else -> ""
        }
        val combinedNote = if (notes.isBlank()) "$spreadTag$lockTag" else "$notes • $spreadTag$lockTag"

        if (isUnidentified) {
            val liveAz = BackCameraOrientationMath.normalizeAzimuth(liveFusedAzimuthDeg + prefs.azimuthBiasDeg)
            val altClamped = avg.meanRawHsDeg.coerceIn(-10.0, 95.0)
            return SightRecord(
                userId = userId,
                fixId = fixId,
                bodyId = SextantViewModel.UNIDENTIFIED_BODY_ID,
                bodyName = SextantViewModel.UNIDENTIFIED_BODY_NAME,
                limb = ObservedLimb.CENTER.code,
                almanacStandard = prefs.almanacStandard.code,
                observedAtEpochMs = avg.meanEpochMs,
                sextantAltDeg = altClamped,
                observedAltDeg = altClamped,
                azimuthDeg = liveAz,
                phoneLat = avg.refLat,
                phoneLon = avg.refLon,
                phoneLocationAvailable = avg.phoneLocationAvailable,
                ghaDeg = 0.0,
                decDeg = 0.0,
                dampingTauSec = prefs.dampingTauSec,
                jitterArcMin = avg.meanJitterArcMin,
                includedInFix = false,
                notes = combinedNote.take(200),
                captureMode = "SINGLE",
                confidenceTier = SightConfidenceTier.LOW.code,
                sigmaArcMin = maxOf(readingSigmaArcMin, avg.meanJitterArcMin),
                tMidEpochMs = avg.meanEpochMs
            )
        }

        val ephemeris = AlmanacEngine.computeEphemeris(lockedBody, avg.meanEpochMs, prefs.almanacStandard)
        val (_, _, calcZnDeg) = CelestialFixSolver.computeHcAndZn(
            latDeg = avg.refLat,
            lonDeg = avg.refLon,
            ghaDeg = ephemeris.ghaDeg,
            decDeg = ephemeris.decDeg
        )
        val correction = AlmanacEngine.correctAltitude(
            sextantAltDeg = avg.meanRawHsDeg,
            limb = lockedLimb,
            ephemeris = ephemeris,
            standard = prefs.almanacStandard,
            indexErrorArcMin = prefs.effectiveIndexErrorArcMin(calcZnDeg),
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = prefs.temperatureCelsius,
            pressureHpa = prefs.pressureHpa,
            observerLatDeg = avg.refLat,
            observerElevationMeters = prefs.observerElevationMeters
        )
        return SightRecord(
            userId = userId,
            fixId = fixId,
            bodyId = lockedBody.id,
            bodyName = lockedBody.displayName(prefs.almanacStandard),
            limb = lockedLimb.code,
            almanacStandard = prefs.almanacStandard.code,
            observedAtEpochMs = avg.meanEpochMs,
            sextantAltDeg = correction.apparentAltDeg,
            observedAltDeg = correction.observedAltDeg,
            azimuthDeg = calcZnDeg,
            phoneLat = avg.refLat,
            phoneLon = avg.refLon,
            phoneLocationAvailable = avg.phoneLocationAvailable,
            ghaDeg = ephemeris.ghaDeg,
            decDeg = ephemeris.decDeg,
            dampingTauSec = prefs.dampingTauSec,
            jitterArcMin = avg.meanJitterArcMin,
            includedInFix = true,
            notes = combinedNote,
            captureMode = "SINGLE",
            confidenceTier = SightConfidenceTier.LOW.code,
            sigmaArcMin = maxOf(readingSigmaArcMin, avg.meanJitterArcMin),
            tMidEpochMs = avg.meanEpochMs
        )
    }
}

/**
 * Orchestrates stillness-gated multi-sample and multi-reading bursts using injected
 * sensor/optical readers and clocks so tests can verify sampling logic deterministically.
 */
class BurstCaptureUseCase(
    private val readOpticalLock: () -> OpticalLockState,
    private val readTelemetry: () -> SensorTelemetry,
    private val readCurrentBurstSample: () -> BurstImuSample,
    private val readMicrometerTrimDeg: () -> Double,
    private val onProgress: (BurstCaptureState) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val nowNs: () -> Long = { System.nanoTime() },
    private val sleepMs: suspend (Long) -> Unit = { delay(it) }
) {
    @Volatile
    var lastBurstSamples: List<BurstImuSample> = emptyList()
        private set
    private val collectedBurstSamples = mutableListOf<BurstImuSample>()

    suspend fun runThreeReadingStillnessBurst(
        config: StillnessGateConfig,
        labelPrefix: String,
        readingCount: Int = ThreeSightAverageHelper.REQUIRED_SHOTS
    ): BurstEvaluationResult {
        val totalReadings = readingCount.coerceAtLeast(1)
        val results = mutableListOf<BurstEvaluationResult>()
        collectedBurstSamples.clear()
        lastBurstSamples = emptyList()
        for (readingIdx in 1..totalReadings) {
            val reading = runStillnessGatedBurst(
                config = config,
                labelPrefix = labelPrefix,
                readingIndex = readingIdx,
                totalReadings = totalReadings
            )
            results += reading
            if (!reading.passed) {
                return LifeboatAccuracyMath.averageBurstEvaluations(
                    evaluations = results,
                    failedReadingIndex = readingIdx - 1
                )
            }
        }
        return LifeboatAccuracyMath.averageBurstEvaluations(results)
    }

    suspend fun runStillnessGatedBurst(
        config: StillnessGateConfig,
        labelPrefix: String,
        readingIndex: Int = 1,
        totalReadings: Int = 1
    ): BurstEvaluationResult {
        if (readingIndex <= 1) {
            collectedBurstSamples.clear()
            lastBurstSamples = emptyList()
        }
        val samples = mutableListOf<BurstImuSample>()
        val targetCount = config.burstSampleCount.coerceIn(10, 30)
        val durationMs = config.burstDurationMs.coerceIn(1000L, 10000L)
        val sampleIntervalMs = (durationMs / targetCount.toLong()).coerceIn(35L, 350L)
        val useOptical = readOpticalLock().enabled
        val startMs = nowMs()
        var lastOpticalTs = -1L
        var nextOpticalSampleMs = startMs
        val phaseTag = if (totalReadings > 1) " $readingIndex/$totalReadings" else ""
        val denom = totalReadings.coerceAtLeast(1).toFloat()

        if (useOptical) {
            val deadlineMs = startMs + maxOf(1600L, durationMs + 1000L)
            while (samples.size < targetCount && nowMs() < deadlineMs) {
                val tNow = nowMs()
                val lock = readOpticalLock()
                val snap = readTelemetry()
                if (tNow >= nextOpticalSampleMs && SightCaptureMath.isOpticalLockFrameUsable(lock, tNow, lastOpticalTs)) {
                    lastOpticalTs = lock.timestampMs
                    nextOpticalSampleMs = tNow + sampleIntervalMs
                    samples += BurstImuSample(
                        timestampNs = if (snap.latestTimestampNs > 0L) snap.latestTimestampNs else nowNs(),
                        // compensatedAltDeg already includes live micrometerTrimDeg from SextantCameraScreen.
                        altitudeDeg = lock.compensatedAltDeg.coerceIn(-89.5, 89.5),
                        azimuthDeg = lock.compensatedAzDeg,
                        opticalRollDeg = snap.opticalRollDeg,
                        accelNormMps2 = snap.accelNormMps2,
                        gyroNormRadPerSec = snap.gyroNormRadPerSec,
                        hasAccel = snap.hasAccelerometer,
                        hasGyro = snap.hasGyroscope,
                        fromOpticalLock = true
                    )
                    val subProgress = samples.size.toFloat() / targetCount.toFloat()
                    onProgress(
                        BurstCaptureState(
                            capturing = true,
                            progress = ((readingIndex - 1) + subProgress) / denom,
                            sampleCount = (readingIndex - 1) * targetCount + samples.size,
                            label = "$labelPrefix$phaseTag (Locked ${samples.size}/$targetCount)…"
                        )
                    )
                }
                sleepMs(40L)
            }
        }

        val diskBody = readOpticalLock().lockedBodyId.let {
            it.equals("SUN", true) || it.equals("MOON", true)
        }
        if (samples.size < config.minQuietSamples && diskBody) {
            collectedBurstSamples.addAll(samples)
            lastBurstSamples = collectedBurstSamples.toList()
            return LifeboatAccuracyMath.evaluateBurstStillness(samples, config).copy(
                passed = false,
                failureReason = readOpticalLock().limbRejectReason
                    ?: "${readOpticalLock().lockedBodyId ?: "Sun/Moon"} limb not found: re-center / adjust zoom / check filter."
            )
        }

        if (samples.size < config.minQuietSamples) {
            samples.clear()
            for (i in 1..targetCount) {
                val base = readCurrentBurstSample()
                samples += base.copy(
                    altitudeDeg = (base.altitudeDeg + readMicrometerTrimDeg()).coerceIn(-89.5, 89.5)
                )
                val subProgress = i.toFloat() / targetCount.toFloat()
                onProgress(
                    BurstCaptureState(
                        capturing = true,
                        progress = ((readingIndex - 1) + subProgress) / denom,
                        sampleCount = (readingIndex - 1) * targetCount + i,
                        label = "$labelPrefix$phaseTag ($i/$targetCount)…"
                    )
                )
                sleepMs(sampleIntervalMs)
            }
        }

        collectedBurstSamples.addAll(samples)
        lastBurstSamples = collectedBurstSamples.toList()
        return LifeboatAccuracyMath.evaluateBurstStillness(samples, config)
    }
}
