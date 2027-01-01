package com.example.navigation

import com.example.almanac.CelestialBody
import com.example.almanac.ObservedLimb
import com.example.sensors.PhoneLocationState
import com.example.sensors.SeaStateProfile
import com.example.sensors.STANDARD_GRAVITY_MPS2
import kotlin.math.abs

/**
 * Pure decision rules for the simplified sextant: no user switches.
 * GPS, measured motion, sun altitude, and Optical Lock decide the rest.
 */
object SextantAutomation {
    const val STANDARD_TEMP_C = 10.0
    const val STANDARD_PRESSURE_HPA = 1010.0
    const val LEGACY_SF_LAT = 37.7749
    const val LEGACY_SF_LON = -122.4194
    const val STATIONARY_SPEED_KT = 0.5
    const val NIGHT_SUN_ALT_DEG = 0.0

    data class AssumedPosition(
        val latDeg: Double,
        val lonDeg: Double,
        val source: String
    )

    data class ClockCorrection(
        val correctionMs: Long,
        val source: String
    )

    data class VesselMotion(
        val runningFix: Boolean,
        val speedKnots: Double,
        val trueCourseDeg: Double,
        val source: String
    )

    fun isLegacySanFranciscoDefault(latDeg: Double, lonDeg: Double): Boolean {
        return abs(latDeg - LEGACY_SF_LAT) < 1e-4 && abs(lonDeg - LEGACY_SF_LON) < 1e-4
    }

    /**
     * GPS wins. Otherwise a typed assumed position is required.
     * The old San Francisco default is never used unless the navigator typed it.
     */
    fun resolveAssumedPosition(
        phoneLoc: PhoneLocationState,
        typedLatDeg: Double?,
        typedLonDeg: Double?,
        typedPositionSet: Boolean
    ): AssumedPosition? {
        if (phoneLoc.available) {
            return AssumedPosition(phoneLoc.latitude, phoneLoc.longitude, "gps")
        }
        if (!typedPositionSet || typedLatDeg == null || typedLonDeg == null) return null
        if (!typedLatDeg.isFinite() || !typedLonDeg.isFinite()) return null
        return AssumedPosition(
            typedLatDeg.coerceIn(-89.9, 89.9),
            typedLonDeg.coerceIn(-180.0, 180.0),
            "typed"
        )
    }

    fun resolveClockCorrection(
        phoneLoc: PhoneLocationState,
        manualClockErrorSec: Double
    ): ClockCorrection {
        if (phoneLoc.available && phoneLoc.gpsTimeMs > 0L) {
            return ClockCorrection(phoneLoc.clockOffsetMs, "gps")
        }
        val ms = (manualClockErrorSec * 1000.0).toLong()
        return ClockCorrection(ms, "manual")
    }

    fun applyClockCorrection(systemEpochMs: Long, correctionMs: Long): Long {
        return (systemEpochMs + correctionMs).coerceAtLeast(1_000L)
    }

    fun nightVisionFromSunAltitude(sunAltitudeDeg: Double?, localHour: Int): Boolean {
        if (sunAltitudeDeg != null && sunAltitudeDeg.isFinite()) {
            return sunAltitudeDeg < NIGHT_SUN_ALT_DEG
        }
        return localHour < 6 || localHour >= 18
    }

    fun cameraLimbFromLock(body: CelestialBody, chosenLimbCode: String?): ObservedLimb? {
        if (!body.hasDiskLimb) return ObservedLimb.CENTER
        return when (chosenLimbCode?.uppercase()) {
            "LOWER" -> ObservedLimb.LOWER
            "UPPER" -> ObservedLimb.UPPER
            else -> null
        }
    }

    fun limbRejectMessage(bodyId: String, detail: String? = null): String {
        val name = if (bodyId.equals("MOON", true)) "Moon" else "Sun"
        val extra = detail?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        return "$name limb not found: re-center / adjust zoom / check filter.$extra"
    }

    fun selectSeaState(accelNormMps2: Double, gyroNormRadPerSec: Double): SeaStateProfile {
        val accelErr = abs(accelNormMps2 - STANDARD_GRAVITY_MPS2)
        return when {
            accelErr <= SeaStateProfile.CALM_ASHORE.accelThresholdMps2 &&
                gyroNormRadPerSec <= SeaStateProfile.CALM_ASHORE.gyroThresholdRadPerSec ->
                SeaStateProfile.CALM_ASHORE
            accelErr <= SeaStateProfile.MODERATE_SWELL.accelThresholdMps2 &&
                gyroNormRadPerSec <= SeaStateProfile.MODERATE_SWELL.gyroThresholdRadPerSec ->
                SeaStateProfile.MODERATE_SWELL
            else -> SeaStateProfile.ROUGH_SEAS
        }
    }

    fun dampingTauFromMotion(isSlewing: Boolean, accelNormMps2: Double, gyroNormRadPerSec: Double): Double {
        if (isSlewing) return 0.35
        val accelErr = abs(accelNormMps2 - STANDARD_GRAVITY_MPS2)
        return when {
            accelErr <= 0.08 && gyroNormRadPerSec <= 0.02 -> 2.60
            accelErr <= 0.35 && gyroNormRadPerSec <= 0.08 -> 1.20
            else -> 0.35
        }
    }

    fun observerElevationMeters(phoneLoc: PhoneLocationState): Double {
        return if (phoneLoc.available && phoneLoc.hasAltitude) {
            phoneLoc.altitudeMeters.coerceIn(0.0, 9000.0)
        } else {
            0.0
        }
    }

    fun resolveVesselMotion(
        phoneLoc: PhoneLocationState,
        manualRunning: Boolean,
        manualSpeedKnots: Double,
        manualCourseDeg: Double
    ): VesselMotion {
        if (phoneLoc.available && phoneLoc.hasSpeed) {
            val speedKt = phoneLoc.speedKnots.coerceIn(0.0, 60.0)
            val course = if (phoneLoc.hasBearing) phoneLoc.bearingDeg else manualCourseDeg
            val running = speedKt >= STATIONARY_SPEED_KT
            return VesselMotion(running, if (running) speedKt else 0.0, course, "gps")
        }
        return VesselMotion(
            runningFix = manualRunning,
            speedKnots = manualSpeedKnots.coerceIn(0.0, 60.0),
            trueCourseDeg = manualCourseDeg,
            source = "manual"
        )
    }

    fun showArLabels(isSlewing: Boolean, opticalLocked: Boolean, capturing: Boolean): Boolean {
        return isSlewing && !opticalLocked && !capturing
    }

    fun aeLockForTarget(bodyId: String?, abaInProgress: Boolean, abaBodyId: String?): Boolean {
        val id = if (abaInProgress) abaBodyId else bodyId
        return id.equals("SUN", ignoreCase = true)
    }
}
