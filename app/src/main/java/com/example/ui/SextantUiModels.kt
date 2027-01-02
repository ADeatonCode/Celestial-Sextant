package com.example.ui

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.AltitudeCorrectionBreakdown
import com.example.almanac.CelestialBody
import com.example.almanac.EphemerisData
import com.example.almanac.ObservedLimb
import com.example.data.FixSessionRecord
import com.example.data.SextantSettings
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolution
import com.example.navigation.ThreeBodyBiasFixSolution
import com.example.sensors.AbaReductionResult
import com.example.sensors.AbaShotResult
import com.example.sensors.AbaStep
import com.example.sensors.AlignStarObservation
import com.example.sensors.DeviceCapabilityReport
import com.example.sensors.OneBodyAlignSolution
import com.example.sensors.OpticalLockState
import com.example.sensors.PhoneLocationState
import com.example.sensors.SensorTelemetry
import com.example.sensors.ThreeStarAlignSolution
import com.example.sensors.TwoBodyAlignSolution

// Loading / Ready / Oops states for the saved sight logbook.
sealed interface SightsUiState {
    data object Loading : SightsUiState
    data class Success(val sights: List<SightRecord>) : SightsUiState
    data class Error(val message: String) : SightsUiState
}

// Loading / Ready / Oops states for the list of Fix Session folders.
sealed interface FixSessionsUiState {
    data object Loading : FixSessionsUiState
    data class Success(val sessions: List<FixSessionRecord>) : FixSessionsUiState
    data class Error(val message: String) : FixSessionsUiState
}

// Remembers boat speed/course when you are looking at unassigned sights.
data class UnassignedMotionParams(
    val runningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0
)

// Everything the Fix & Log screen needs in one tidy bundle.
data class ActiveFixUiState(
    val sessions: List<FixSessionRecord> = emptyList(),
    val selectedFixId: String = "",
    val activeSession: FixSessionRecord? = null,
    val sightsInActiveFix: List<SightRecord> = emptyList(),
    val sightCountByFixId: Map<String, Int> = emptyMap(),
    val unassignedSightCount: Int = 0,
    val totalSightCount: Int = 0,
    val runningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0,
    val assumedLatDeg: Double = 37.7749,
    val assumedLonDeg: Double = -122.4194,
    val fixSolution: CelestialFixSolution? = null,
    val threeBodyBiasSolution: ThreeBodyBiasFixSolution? = null
)

// Progress state for the guided 3-point A–B–A (standard) or 2-point A–B (alternate) roll-flip bracket.
data class AbaSequenceUiState(
    val nextStep: AbaStep = AbaStep.SHOT_A,
    val targetPoints: Int = 3,
    val lockedBodyId: String? = null,
    val lockedBodyName: String? = null,
    val lockedLimb: ObservedLimb? = null,
    val shotA: AbaShotResult? = null,
    val shotB: AbaShotResult? = null,
    val startedAtEpochMs: Long = 0L,
    val lastReduction: AbaReductionResult? = null,
    val lastRejectionMessage: String? = null,
    val pendingRollPrompt: AbaStep? = null,
    val isUnidentified: Boolean = false,
    val recentDeltaFlipHistoryArcMin: List<Double> = emptyList()
) {
    val inProgress: Boolean get() = shotA != null
}

// Progress info shown while taking a multi-sample sight or aligning on a star.
data class BurstCaptureState(
    val capturing: Boolean = false,
    val progress: Float = 0f,
    val sampleCount: Int = 0,
    val label: String = ""
)

// One captured shot waiting to be averaged with 2 more shots on the same target.
data class PendingSightSample(
    val bodyId: String,
    val limb: ObservedLimb,
    val epochMs: Long,
    val rawHsDeg: Double,
    val jitterArcMin: Double,
    val usedOpticalFrames: Int,
    val deltaAltAvgDeg: Double?,
    val fellBackToSensors: Boolean,
    val refLat: Double,
    val refLon: Double,
    val phoneLocationAvailable: Boolean,
    val notes: String
)

// Combined result created once 3 consecutive sights on the same target are averaged.
data class AveragedSightResult(
    val meanEpochMs: Long,
    val meanRawHsDeg: Double,
    val spreadArcMin: Double,
    val meanJitterArcMin: Double,
    val totalOpticalFrames: Int,
    val meanDeltaAltDeg: Double?,
    val anySensorFallback: Boolean,
    val refLat: Double,
    val refLon: Double,
    val phoneLocationAvailable: Boolean
)

// Pure math and grouping helper for rolling 1-to-3 consecutive sights within a 2-minute window.
object ThreeSightAverageHelper {
    const val REQUIRED_SHOTS = 3
    const val MERGE_WINDOW_MS = 120_000L
    // Allows slight sub-second clock jitter while blocking large backward jumps.
    private const val MAX_BACKWARD_CLOCK_SKEW_MS = 5_000L

    // Returns true only when the new shot can roll into the current 1- or 2-shot saved average:
    // same body, same limb, same Fix Session, fewer than 3 shots so far, and within 2 minutes of the last shot.
    fun canMergeIntoGroup(
        existing: List<PendingSightSample>,
        existingFixId: String?,
        bodyId: String,
        limb: ObservedLimb,
        fixId: String,
        epochMs: Long
    ): Boolean {
        if (existing.isEmpty() || existing.size >= REQUIRED_SHOTS) return false
        if (existingFixId != fixId) return false
        val first = existing.first()
        if (first.bodyId != bodyId || first.limb != limb) return false
        val last = existing.last()
        val deltaMs = epochMs - last.epochMs
        return deltaMs in -MAX_BACKWARD_CLOCK_SKEW_MS..MERGE_WINDOW_MS
    }

    fun average(samples: List<PendingSightSample>): AveragedSightResult {
        require(samples.isNotEmpty()) { "Need at least one sight sample to average" }
        val baseEpoch = samples.first().epochMs
        val meanDeltaMs = samples.map { it.epochMs - baseEpoch }.average().toLong()
        val hsValues = samples.map { it.rawHsDeg }
        val spreadArcMin = ((hsValues.maxOrNull() ?: 0.0) - (hsValues.minOrNull() ?: 0.0)) * 60.0
        val deltaAlts = samples.mapNotNull { it.deltaAltAvgDeg }
        val lastLoc = samples.last()
        return AveragedSightResult(
            meanEpochMs = baseEpoch + meanDeltaMs,
            meanRawHsDeg = hsValues.average(),
            spreadArcMin = spreadArcMin,
            meanJitterArcMin = samples.map { it.jitterArcMin }.average(),
            totalOpticalFrames = samples.sumOf { it.usedOpticalFrames },
            meanDeltaAltDeg = if (deltaAlts.isNotEmpty()) deltaAlts.average() else null,
            anySensorFallback = samples.any { it.fellBackToSensors },
            refLat = lastLoc.refLat,
            refLon = lastLoc.refLon,
            phoneLocationAvailable = lastLoc.phoneLocationAvailable
        )
    }
}

// One star, planet, Sun, or Moon ready to be drawn on the camera screen.
data class SkyOverlayBody(
    val id: String,
    val displayName: String,
    val hcDeg: Double,
    val apparentAltDeg: Double,
    val znDeg: Double,
    val magnitude: Double,
    val angularDiameterArcMin: Double,
    val isDisk: Boolean,
    val isSelectedTarget: Boolean,
    val angularDistanceDeg: Double = 180.0
)

// Live dashboard snapshot holding the clock, sensors, GPS, selected star, and math results.
data class LiveSextantUiState(
    val utcEpochMs: Long = System.currentTimeMillis(),
    val selectedBody: CelestialBody = AlmanacEngine.catalog.first(),
    val selectedLimb: ObservedLimb = ObservedLimb.CENTER,
    val micrometerTrimDeg: Double = 0.0,
    val hasAssumedPosition: Boolean = false,
    val assumedLatDeg: Double = 0.0,
    val assumedLonDeg: Double = 0.0,
    val clockCorrectionMs: Long = 0L,
    val clockCorrectionSource: String = "manual",
    val nightVisionRed: Boolean = false,
    val cameraVerticalFovDeg: Double = 54.0,
    val calibratedTrackingAltDeg: Double = 0.0,
    val calibratedTrackingAzimuthDeg: Double = 0.0,
    val calibratedDampedAzimuthDeg: Double = 0.0,
    val settings: SextantSettings = SextantSettings(),
    val sensor: SensorTelemetry = SensorTelemetry(),
    val phoneLocation: PhoneLocationState = PhoneLocationState(),
    val ephemeris: EphemerisData = EphemerisData(
        body = AlmanacEngine.catalog.first(),
        epochMs = 0L,
        standard = AlmanacStandard.USNO,
        julianDate = 2451545.0,
        ghaAriesDeg = 0.0,
        ghaDeg = 0.0,
        decDeg = 0.0,
        shaDeg = null,
        semiDiameterArcMin = 16.0,
        horizontalParallaxArcMin = 0.15,
        vCorrectionArcMinPerHr = 0.0,
        dCorrectionArcMinPerHr = 0.0,
        equationOfTimeMin = 0.0
    ),
    val altitudeCorrection: AltitudeCorrectionBreakdown = AltitudeCorrectionBreakdown(
        sextantAltDeg = 0.0,
        indexErrorArcMin = 0.0,
        dipArcMin = 0.0,
        apparentAltDeg = 0.0,
        refractionArcMin = 0.0,
        semiDiameterArcMin = 0.0,
        parallaxArcMin = 0.0,
        observedAltDeg = 0.0
    ),
    val fusedAltitudeCorrection: AltitudeCorrectionBreakdown = AltitudeCorrectionBreakdown(
        sextantAltDeg = 0.0,
        indexErrorArcMin = 0.0,
        dipArcMin = 0.0,
        apparentAltDeg = 0.0,
        refractionArcMin = 0.0,
        semiDiameterArcMin = 0.0,
        parallaxArcMin = 0.0,
        observedAltDeg = 0.0
    ),
    val predictedHcDeg: Double = 0.0,
    val predictedZnDeg: Double = 0.0,
    val skyOverlayBodies: List<SkyOverlayBody> = emptyList(),
    val opticalLock: OpticalLockState = OpticalLockState(),
    val burstCapture: BurstCaptureState = BurstCaptureState(),
    val autoSelectClosest: Boolean = true,
    val threeStarAlignPoints: List<AlignStarObservation> = emptyList(),
    val lastOneBodySolution: OneBodyAlignSolution? = null,
    val lastTwoBodySolution: TwoBodyAlignSolution? = null,
    val lastThreeStarSolution: ThreeStarAlignSolution? = null,
    val abaState: AbaSequenceUiState = AbaSequenceUiState(),
    val deviceCapabilities: DeviceCapabilityReport = DeviceCapabilityReport(),
    val unidentifiedFlashId: Long = 0L,
    val pendingIdentifySight: SightRecord? = null,
    val statusBanner: String? = null
)
