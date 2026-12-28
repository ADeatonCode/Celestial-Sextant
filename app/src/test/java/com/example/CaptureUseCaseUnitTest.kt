package com.example.ui.capture

import com.example.almanac.AlmanacEngine
import com.example.almanac.ObservedLimb
import com.example.data.SextantSettings
import com.example.sensors.BurstImuSample
import com.example.sensors.OpticalLockState
import com.example.sensors.STANDARD_GRAVITY_MPS2
import com.example.sensors.SensorTelemetry
import com.example.sensors.StillnessGateConfig
import com.example.ui.PendingSightSample
import com.example.ui.ThreeSightAverageHelper
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureUseCaseUnitTest {

    @Test
    fun opticalLockFrameUsabilityEnforcesFreshnessConfidenceAndMonotonicTimestamps() {
        val now = 10_000L
        val valid = OpticalLockState(
            enabled = true,
            isLocked = true,
            confidence = 0.5f,
            frameRejectedFastMotion = false,
            timestampMs = now - 100L
        )
        assertTrue(SightCaptureMath.isOpticalLockFrameUsable(valid, now, lastFrameTsMs = now - 200L))
        assertFalse(SightCaptureMath.isOpticalLockFrameUsable(valid, now, lastFrameTsMs = valid.timestampMs))
        assertFalse(SightCaptureMath.isOpticalLockFrameUsable(valid.copy(timestampMs = now - 400L), now, 0L))
        assertFalse(SightCaptureMath.isOpticalLockFrameUsable(valid.copy(confidence = 0.1f), now, 0L))
        assertFalse(SightCaptureMath.isOpticalLockFrameUsable(valid.copy(frameRejectedFastMotion = true), now, 0L))
    }

    @Test
    fun trimmedMeanAndCircularMeanDropOutliersAndWrapAcrossNorth() {
        val mean = SightCaptureMath.trimmedMean(listOf(10.0, 40.0, 40.1, 39.9, 40.0, 99.0))
        assertEquals(40.0, mean, 1e-6)

        val azMean = SightCaptureMath.trimmedCircularMeanDeg(listOf(359.0, 0.0, 1.0, 359.5, 0.5))
        assertTrue("Expected circular mean near 0°, got $azMean", azMean < 0.2 || azMean > 359.8)
    }

    @Test
    fun burstCaptureUseCaseAppliesTrimOnceOnOpticalAndSensorFallbackPaths() = runBlocking {
        var fakeTimeMs = 1_000L
        var opticalFrameTs = 990L
        val trimDeg = 0.25

        // Optical Lock path: compensatedAltDeg (40.25°) already includes trimDeg -> must NOT double-add!
        val opticalUseCase = BurstCaptureUseCase(
            readOpticalLock = {
                opticalFrameTs += 100L
                OpticalLockState(
                    enabled = true,
                    isLocked = true,
                    compensatedAltDeg = 40.25,
                    compensatedAzDeg = 180.0,
                    confidence = 0.8f,
                    timestampMs = fakeTimeMs
                )
            },
            readTelemetry = {
                SensorTelemetry(
                    latestTimestampNs = fakeTimeMs * 1_000_000L,
                    accelNormMps2 = STANDARD_GRAVITY_MPS2,
                    gyroNormRadPerSec = 0.0,
                    hasAccelerometer = true,
                    hasGyroscope = true
                )
            },
            readCurrentBurstSample = { error("Should not fall back to sensors when optical lock holds") },
            readMicrometerTrimDeg = { trimDeg },
            onProgress = {},
            nowMs = { fakeTimeMs },
            nowNs = { fakeTimeMs * 1_000_000L },
            sleepMs = { fakeTimeMs += it }
        )
        val optEval = opticalUseCase.runStillnessGatedBurst(
            config = StillnessGateConfig(burstSampleCount = 10, burstDurationMs = 1000L),
            labelPrefix = "Test"
        )
        assertTrue(optEval.passed)
        assertEquals(40.25, optEval.meanAltitudeDeg, 1e-6)

        // Sensor fallback path: base sample is raw (40.00°) -> adds trimDeg (0.25°) ONCE!
        val sensorUseCase = BurstCaptureUseCase(
            readOpticalLock = { OpticalLockState(enabled = false) },
            readTelemetry = { SensorTelemetry() },
            readCurrentBurstSample = {
                BurstImuSample(
                    timestampNs = fakeTimeMs * 1_000_000L,
                    altitudeDeg = 40.00,
                    azimuthDeg = 180.0,
                    opticalRollDeg = 0.0,
                    accelNormMps2 = STANDARD_GRAVITY_MPS2,
                    gyroNormRadPerSec = 0.0,
                    hasAccel = true,
                    hasGyro = true
                )
            },
            readMicrometerTrimDeg = { trimDeg },
            onProgress = {},
            nowMs = { fakeTimeMs },
            nowNs = { fakeTimeMs * 1_000_000L },
            sleepMs = { fakeTimeMs += it }
        )
        val sensorEval = sensorUseCase.runStillnessGatedBurst(
            config = StillnessGateConfig(burstSampleCount = 10, burstDurationMs = 1000L),
            labelPrefix = "Test"
        )
        assertTrue(sensorEval.passed)
        assertEquals(40.25, sensorEval.meanAltitudeDeg, 1e-6)
    }

    @Test
    fun buildAutoSightRecordCreatesReducedAndUnidentifiedRecords() {
        val epochMs = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()
        val samples = listOf(
            PendingSightSample("SIRIUS", ObservedLimb.CENTER, epochMs, 35.00, 1.0, 10, 0.0, false, 34.42, -119.70, true, ""),
            PendingSightSample("SIRIUS", ObservedLimb.CENTER, epochMs + 2000L, 35.02, 1.2, 10, 0.0, false, 34.42, -119.70, true, ""),
            PendingSightSample("SIRIUS", ObservedLimb.CENTER, epochMs + 4000L, 35.04, 1.1, 10, 0.0, false, 34.42, -119.70, true, "")
        )
        val avg = ThreeSightAverageHelper.average(samples)
        val identified = SightCaptureMath.buildAutoSightRecord(
            userId = "u1",
            fixId = "fix1",
            lockedBody = AlmanacEngine.bodyById("SIRIUS"),
            lockedLimb = ObservedLimb.CENTER,
            prefs = SextantSettings(),
            avg = avg,
            readingSigmaArcMin = 1.2,
            liveFusedAzimuthDeg = 90.0,
            isUnidentified = false,
            notes = ""
        )
        assertTrue(identified.includedInFix)
        assertEquals("SIRIUS", identified.bodyId)
        assertTrue(identified.notes.contains("Optical Lock"))

        val unidentified = SightCaptureMath.buildAutoSightRecord(
            userId = "u1",
            fixId = "fix1",
            lockedBody = AlmanacEngine.bodyById("SIRIUS"),
            lockedLimb = ObservedLimb.CENTER,
            prefs = SextantSettings(),
            avg = avg,
            readingSigmaArcMin = 1.2,
            liveFusedAzimuthDeg = 90.0,
            isUnidentified = true,
            notes = ""
        )
        assertFalse(unidentified.includedInFix)
        assertEquals("UNIDENTIFIED", unidentified.bodyId)
        assertTrue(unidentified.notes.contains("NEEDS ID"))
    }
}
