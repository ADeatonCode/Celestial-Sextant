package com.example.navigation

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.CelestialBody
import com.example.data.SightRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Limb choice for measuring the angular distance between the Moon and a companion body.
 * NEAR = limb facing the other body (adds SD to recover center-to-center distance).
 * FAR = outer limb away from the other body (subtracts SD).
 * CENTER = center of disk (used for stars/planets or pre-centered measurements).
 */
enum class LunarLimb(val code: String, val label: String, val sign: Double) {
    NEAR("NEAR", "Near", 1.0),
    FAR("FAR", "Far", -1.0),
    CENTER("CENTER", "Center", 0.0)
}

data class LunarCandidate(
    val body: CelestialBody,
    val displayName: String,
    val moonHcDeg: Double,
    val companionHcDeg: Double,
    val trueLdDeg: Double,
    val apparentLdDeg: Double,
    val rateArcMinPerHr: Double,
    val inSweetSpot: Boolean,
    val bothAboveHorizon: Boolean,
    val recommendedMoonLimb: LunarLimb,
    val recommendedCompanionLimb: LunarLimb
)

data class LunarSightPair(
    val moonSight: SightRecord,
    val companionSight: SightRecord,
    val companionBody: CelestialBody,
    val estimatedApparentLdDeg: Double,
    val averageEpochMs: Long,
    val timeSpreadSec: Double
)

data class LunarReductionResult(
    val companionBody: CelestialBody,
    val observedEpochMs: Long,
    val measuredLimbDistanceDeg: Double,
    val apparentCenterDistanceDeg: Double,
    val clearedLdDeg: Double,
    val predictedTrueLdDeg: Double,
    val ldErrorArcMin: Double,
    val rateDegPerHr: Double,
    val rateArcMinPerHr: Double,
    val moonSemiDiameterArcMin: Double,
    val companionSemiDiameterArcMin: Double,
    val moonRefractionArcMin: Double,
    val moonParallaxArcMin: Double,
    val companionRefractionArcMin: Double,
    val companionParallaxArcMin: Double,
    val solvedUtcEpochMs: Long?,
    val watchErrorSec: Double?,
    val impliedLonShiftArcMin: Double?,
    val warning: String? = null
)

/**
 * Pure Celestial Navigation Lunar Distance (Lunars) engine.
 * Computes true geocentric lunar distances, apparent limb-to-limb predictions,
 * exact spherical clearing of the distance, instantaneous rate of change,
 * and inverse GMT / watch-error solving against AlmanacEngine.
 */
object LunarDistanceSolver {
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val HALF_HOUR_MS = 30L * 60L * 1000L
    private const val MAX_SOLVE_WINDOW_MS = 6L * 3600L * 1000L

    /**
     * Exact great-circle separation between two equatorial (GHA, Dec) positions using
     * 3D unit-vector atan2(|a × b|, a · b) for sub-arcsecond stability across all angles.
     */
    fun sphericalSeparationFromGhaDecDeg(
        gha1Deg: Double,
        dec1Deg: Double,
        gha2Deg: Double,
        dec2Deg: Double
    ): Double {
        val d1 = dec1Deg * DEG_TO_RAD
        val d2 = dec2Deg * DEG_TO_RAD
        val l1 = gha1Deg * DEG_TO_RAD
        val l2 = gha2Deg * DEG_TO_RAD
        val x1 = cos(d1) * cos(l1)
        val y1 = cos(d1) * sin(l1)
        val z1 = sin(d1)
        val x2 = cos(d2) * cos(l2)
        val y2 = cos(d2) * sin(l2)
        val z2 = sin(d2)
        val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
        val cx = y1 * z2 - z1 * y2
        val cy = z1 * x2 - x1 * z2
        val cz = x1 * y2 - y1 * x2
        val cross = sqrt(cx * cx + cy * cy + cz * cz)
        return atan2(cross, dot) * RAD_TO_DEG
    }

    /**
     * Exact great-circle separation between two horizontal (Alt, Az) directions.
     */
    fun sphericalSeparationFromAltAzDeg(
        alt1Deg: Double,
        az1Deg: Double,
        alt2Deg: Double,
        az2Deg: Double
    ): Double {
        val h1 = alt1Deg * DEG_TO_RAD
        val h2 = alt2Deg * DEG_TO_RAD
        val a1 = az1Deg * DEG_TO_RAD
        val a2 = az2Deg * DEG_TO_RAD
        val x1 = cos(h1) * sin(a1)
        val y1 = cos(h1) * cos(a1)
        val z1 = sin(h1)
        val x2 = cos(h2) * sin(a2)
        val y2 = cos(h2) * cos(a2)
        val z2 = sin(h2)
        val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
        val cx = y1 * z2 - z1 * y2
        val cy = z1 * x2 - x1 * z2
        val cz = x1 * y2 - y1 * x2
        val cross = sqrt(cx * cx + cy * cy + cz * cz)
        return atan2(cross, dot) * RAD_TO_DEG
    }

    /**
     * True geocentric center-to-center Lunar Distance (deg) at [utcEpochMs].
     */
    fun computeTrueLunarDistanceDeg(
        companion: CelestialBody,
        utcEpochMs: Long,
        standard: AlmanacStandard
    ): Double {
        val moonEphem = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MOON"), utcEpochMs, standard)
        val compEphem = AlmanacEngine.computeEphemeris(companion, utcEpochMs, standard)
        return sphericalSeparationFromGhaDecDeg(
            gha1Deg = moonEphem.ghaDeg,
            dec1Deg = moonEphem.decDeg,
            gha2Deg = compEphem.ghaDeg,
            dec2Deg = compEphem.decDeg
        )
    }

    /**
     * Apparent center-to-center Lunar Distance (deg) as seen by an observer on Earth's surface,
     * including atmospheric refraction lift and oblate horizontal parallax drop on both bodies.
     */
    fun computeApparentLunarDistanceDeg(
        companion: CelestialBody,
        utcEpochMs: Long,
        standard: AlmanacStandard,
        observerLatDeg: Double,
        observerLonDeg: Double,
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerElevationMeters: Double = 0.0
    ): Triple<Double, Double, Double> {
        val moonBody = AlmanacEngine.bodyById("MOON")
        val moonEphem = AlmanacEngine.computeEphemeris(moonBody, utcEpochMs, standard)
        val compEphem = AlmanacEngine.computeEphemeris(companion, utcEpochMs, standard)

        val (_, moonHc, moonZn) = CelestialFixSolver.computeHcAndZn(
            observerLatDeg, observerLonDeg, moonEphem.ghaDeg, moonEphem.decDeg
        )
        val (_, compHc, compZn) = CelestialFixSolver.computeHcAndZn(
            observerLatDeg, observerLonDeg, compEphem.ghaDeg, compEphem.decDeg
        )

        val moonHa = AlmanacEngine.apparentSkyAltitudeDeg(
            hcDeg = moonHc,
            ephemeris = moonEphem,
            standard = standard,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa,
            observerLatDeg = observerLatDeg,
            observerElevationMeters = observerElevationMeters
        )
        val compHa = AlmanacEngine.apparentSkyAltitudeDeg(
            hcDeg = compHc,
            ephemeris = compEphem,
            standard = standard,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa,
            observerLatDeg = observerLatDeg,
            observerElevationMeters = observerElevationMeters
        )
        val apparentLd = sphericalSeparationFromAltAzDeg(moonHa, moonZn, compHa, compZn)
        return Triple(apparentLd, moonHa, compHa)
    }

    /**
     * Central finite-difference rate of change of geocentric Lunar Distance (deg/hr).
     * Positive = Moon separating (waxing/opening distance), Negative = closing.
     */
    fun computeLunarRateDegPerHour(
        companion: CelestialBody,
        utcEpochMs: Long,
        standard: AlmanacStandard
    ): Double {
        val ldBefore = computeTrueLunarDistanceDeg(companion, utcEpochMs - HALF_HOUR_MS, standard)
        val ldAfter = computeTrueLunarDistanceDeg(companion, utcEpochMs + HALF_HOUR_MS, standard)
        return ldAfter - ldBefore
    }

    /**
     * Clears an apparent center-to-center lunar distance [apparentCenterLdDeg] to the true
     * geocentric lunar distance using the exact spherical formula holding vertical azimuth
     * angle Z constant:
     *   cos Z = (cos LD_app - sin hM_app sin hB_app) / (cos hM_app cos hB_app)
     *   cos LD_cleared = sin hM_true sin hB_true + cos hM_true cos hB_true cos Z
     */
    fun clearLunarDistance(
        apparentCenterLdDeg: Double,
        moonApparentAltDeg: Double,
        companionApparentAltDeg: Double,
        moonTrueAltDeg: Double,
        companionTrueAltDeg: Double
    ): Double {
        val hma = moonApparentAltDeg.coerceIn(-89.0, 89.0) * DEG_TO_RAD
        val hba = companionApparentAltDeg.coerceIn(-89.0, 89.0) * DEG_TO_RAD
        val hmt = moonTrueAltDeg.coerceIn(-89.0, 89.0) * DEG_TO_RAD
        val hbt = companionTrueAltDeg.coerceIn(-89.0, 89.0) * DEG_TO_RAD
        val lda = apparentCenterLdDeg.coerceIn(0.01, 179.99) * DEG_TO_RAD

        val denom = cos(hma) * cos(hba)
        if (abs(denom) < 1e-6) {
            return apparentCenterLdDeg
        }
        val cosZ = ((cos(lda) - sin(hma) * sin(hba)) / denom).coerceIn(-1.0, 1.0)
        val cosCleared = (sin(hmt) * sin(hbt) + cos(hmt) * cos(hbt) * cosZ).coerceIn(-1.0, 1.0)
        return acos(cosCleared) * RAD_TO_DEG
    }

    /**
     * Full Lunar Distance sight reduction and inverse GMT / watch-error solver.
     */
    fun reduceLunarDistance(
        companion: CelestialBody,
        observedUtcEpochMs: Long,
        measuredLimbDistanceDeg: Double,
        moonApparentAltDeg: Double,
        companionApparentAltDeg: Double,
        moonLimb: LunarLimb,
        companionLimb: LunarLimb,
        standard: AlmanacStandard,
        observerLatDeg: Double,
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerElevationMeters: Double = 0.0
    ): LunarReductionResult {
        val moonBody = AlmanacEngine.bodyById("MOON")
        val moonEphem = AlmanacEngine.computeEphemeris(moonBody, observedUtcEpochMs, standard)
        val compEphem = AlmanacEngine.computeEphemeris(companion, observedUtcEpochMs, standard)

        val moonHpDeg = moonEphem.horizontalParallaxArcMin / 60.0
        val moonSdDeg = AlmanacEngine.computeMoonSemiDiameterDeg(moonHpDeg, moonApparentAltDeg)
        val compSdDeg = if (companion.hasDiskLimb) compEphem.semiDiameterArcMin / 60.0 else 0.0

        val effectiveCompLimb = if (companion.hasDiskLimb) companionLimb else LunarLimb.CENTER
        val apparentCenterLdDeg = (
            measuredLimbDistanceDeg +
                moonLimb.sign * moonSdDeg +
                effectiveCompLimb.sign * compSdDeg
            ).coerceIn(0.05, 179.95)

        val moonR = AlmanacEngine.computeRefractionDeg(
            moonApparentAltDeg, temperatureCelsius, pressureHpa, observerElevationMeters
        )
        val moonPa = AlmanacEngine.computeParallaxInAltitudeDeg(
            moonHpDeg, moonApparentAltDeg, observerLatDeg
        )
        val compR = AlmanacEngine.computeRefractionDeg(
            companionApparentAltDeg, temperatureCelsius, pressureHpa, observerElevationMeters
        )
        val compPa = AlmanacEngine.computeParallaxInAltitudeDeg(
            compEphem.horizontalParallaxArcMin / 60.0, companionApparentAltDeg, observerLatDeg
        )

        val moonTrueAltDeg = moonApparentAltDeg + moonR + moonPa
        val compTrueAltDeg = companionApparentAltDeg + compR + compPa

        val clearedLdDeg = clearLunarDistance(
            apparentCenterLdDeg = apparentCenterLdDeg,
            moonApparentAltDeg = moonApparentAltDeg,
            companionApparentAltDeg = companionApparentAltDeg,
            moonTrueAltDeg = moonTrueAltDeg,
            companionTrueAltDeg = compTrueAltDeg
        )

        val predictedTrueLdDeg = computeTrueLunarDistanceDeg(companion, observedUtcEpochMs, standard)
        val ldErrorArcMin = (clearedLdDeg - predictedTrueLdDeg) * 60.0
        val rateDegPerHr = computeLunarRateDegPerHour(companion, observedUtcEpochMs, standard)
        val rateArcMinPerHr = rateDegPerHr * 60.0

        val warning = when {
            companion.id == "MOON" -> "Select a companion body other than the Moon."
            abs(rateArcMinPerHr) < 8.0 -> String.format(
                java.util.Locale.US,
                "Slow lunar rate (%.1f'/hr) — watch error is sensitive to small angle errors.",
                rateArcMinPerHr
            )
            moonApparentAltDeg < 5.0 || companionApparentAltDeg < 5.0 ->
                "Low altitude (<5°) — refraction uncertainty is elevated."
            clearedLdDeg < 15.0 || clearedLdDeg > 140.0 ->
                "Distance outside the 20°–120° lunar sweet spot."
            else -> null
        }

        val solvedUtcEpochMs = if (companion.id != "MOON" && abs(rateDegPerHr) >= 1e-3) {
            solveUtcEpochForClearedLd(companion, observedUtcEpochMs, clearedLdDeg, standard)
        } else {
            null
        }
        val watchErrorSec = solvedUtcEpochMs?.let { (observedUtcEpochMs - it) / 1000.0 }
        val impliedLonShiftArcMin = watchErrorSec?.let { it / 4.0 }

        return LunarReductionResult(
            companionBody = companion,
            observedEpochMs = observedUtcEpochMs,
            measuredLimbDistanceDeg = measuredLimbDistanceDeg,
            apparentCenterDistanceDeg = apparentCenterLdDeg,
            clearedLdDeg = clearedLdDeg,
            predictedTrueLdDeg = predictedTrueLdDeg,
            ldErrorArcMin = ldErrorArcMin,
            rateDegPerHr = rateDegPerHr,
            rateArcMinPerHr = rateArcMinPerHr,
            moonSemiDiameterArcMin = moonSdDeg * 60.0,
            companionSemiDiameterArcMin = compSdDeg * 60.0,
            moonRefractionArcMin = moonR * 60.0,
            moonParallaxArcMin = moonPa * 60.0,
            companionRefractionArcMin = compR * 60.0,
            companionParallaxArcMin = compPa * 60.0,
            solvedUtcEpochMs = solvedUtcEpochMs,
            watchErrorSec = watchErrorSec,
            impliedLonShiftArcMin = impliedLonShiftArcMin,
            warning = warning
        )
    }

    /**
     * Damped Newton / secant solver finding true UTC epoch near [seedEpochMs] where
     * geocentric lunar distance matches [targetClearedLdDeg].
     */
    fun solveUtcEpochForClearedLd(
        companion: CelestialBody,
        seedEpochMs: Long,
        targetClearedLdDeg: Double,
        standard: AlmanacStandard
    ): Long? {
        var t = seedEpochMs.toDouble()
        val minT = (seedEpochMs - MAX_SOLVE_WINDOW_MS).toDouble()
        val maxT = (seedEpochMs + MAX_SOLVE_WINDOW_MS).toDouble()
        val dtStepMs = 60_000.0 // 1-minute central step for derivative

        repeat(12) {
            val ld = computeTrueLunarDistanceDeg(companion, t.toLong(), standard)
            val err = targetClearedLdDeg - ld
            if (abs(err) < 1e-6) {
                return t.toLong()
            }
            val ldMinus = computeTrueLunarDistanceDeg(companion, (t - dtStepMs).toLong(), standard)
            val ldPlus = computeTrueLunarDistanceDeg(companion, (t + dtStepMs).toLong(), standard)
            val dLdPerMs = (ldPlus - ldMinus) / (2.0 * dtStepMs)
            if (abs(dLdPerMs) < 1e-11) return null
            val stepMs = (err / dLdPerMs).coerceIn(-3_600_000.0, 3_600_000.0)
            val nextT = (t + stepMs).coerceIn(minT, maxT)
            if (abs(nextT - t) < 50.0) {
                return nextT.toLong()
            }
            t = nextT
        }
        val finalErr = abs(targetClearedLdDeg - computeTrueLunarDistanceDeg(companion, t.toLong(), standard))
        return if (finalErr < 0.05) t.toLong() else null
    }

    /**
     * Ranks candidate companion bodies (Sun, planets, bright navigational stars) for Lunars.
     * Prioritizes pairs where both bodies are above the horizon and inside the 20°–120° sweet spot,
     * then by fastest lunar distance rate (for sharpest GMT precision).
     */
    fun rankLunarCandidates(
        utcEpochMs: Long,
        standard: AlmanacStandard,
        observerLatDeg: Double,
        observerLonDeg: Double,
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerElevationMeters: Double = 0.0,
        maxResults: Int = 18
    ): List<LunarCandidate> {
        val moonBody = AlmanacEngine.bodyById("MOON")
        val moonEphem = AlmanacEngine.computeEphemeris(moonBody, utcEpochMs, standard)
        val (_, moonHc, moonZn) = CelestialFixSolver.computeHcAndZn(
            observerLatDeg, observerLonDeg, moonEphem.ghaDeg, moonEphem.decDeg
        )
        val moonHa = AlmanacEngine.apparentSkyAltitudeDeg(
            moonHc, moonEphem, standard, temperatureCelsius, pressureHpa, observerLatDeg, observerElevationMeters
        )

        return AlmanacEngine.catalog
            .asSequence()
            .filter { it.id != "MOON" }
            .map { body ->
                val ephem = AlmanacEngine.computeEphemeris(body, utcEpochMs, standard)
                val (_, compHc, compZn) = CelestialFixSolver.computeHcAndZn(
                    observerLatDeg, observerLonDeg, ephem.ghaDeg, ephem.decDeg
                )
                val compHa = AlmanacEngine.apparentSkyAltitudeDeg(
                    compHc, ephem, standard, temperatureCelsius, pressureHpa, observerLatDeg, observerElevationMeters
                )
                val trueLd = sphericalSeparationFromGhaDecDeg(
                    moonEphem.ghaDeg, moonEphem.decDeg, ephem.ghaDeg, ephem.decDeg
                )
                val appLd = sphericalSeparationFromAltAzDeg(moonHa, moonZn, compHa, compZn)
                val rateArcMinPerHr = computeLunarRateDegPerHour(body, utcEpochMs, standard) * 60.0
                val bothUp = moonHc > 3.0 && compHc > 3.0
                val sweetSpot = trueLd in 20.0..120.0
                LunarCandidate(
                    body = body,
                    displayName = body.displayName(standard),
                    moonHcDeg = moonHc,
                    companionHcDeg = compHc,
                    trueLdDeg = trueLd,
                    apparentLdDeg = appLd,
                    rateArcMinPerHr = rateArcMinPerHr,
                    inSweetSpot = sweetSpot,
                    bothAboveHorizon = bothUp,
                    recommendedMoonLimb = LunarLimb.NEAR,
                    recommendedCompanionLimb = if (body.hasDiskLimb) LunarLimb.NEAR else LunarLimb.CENTER
                )
            }
            .sortedWith(
                compareByDescending<LunarCandidate> { it.bothAboveHorizon && it.inSweetSpot }
                    .thenByDescending { it.inSweetSpot }
                    .thenByDescending { it.bothAboveHorizon }
                    .thenByDescending { abs(it.rateArcMinPerHr) }
                    .thenBy { abs(it.trueLdDeg - 60.0) }
            )
            .take(maxResults)
            .toList()
    }

    /**
     * Finds the best Moon + companion sight pair from the active Fix Session so users can
     * pre-fill a Lunar Distance reduction with one tap.
     */
    fun findBestSightPair(sights: List<SightRecord>): LunarSightPair? {
        val moonSight = sights
            .filter { it.bodyId == "MOON" && it.observedAltDeg > 0.0 }
            .maxByOrNull { it.observedAtEpochMs } ?: return null

        val companionSight = sights
            .filter { it.bodyId != "MOON" && it.bodyId != "UNIDENTIFIED" && it.observedAltDeg > 0.0 }
            .minByOrNull { abs(it.observedAtEpochMs - moonSight.observedAtEpochMs) } ?: return null

        val companionBody = AlmanacEngine.catalog.firstOrNull { it.id == companionSight.bodyId } ?: return null
        val appLd = sphericalSeparationFromAltAzDeg(
            moonSight.sextantAltDeg.coerceIn(0.0, 89.5),
            moonSight.azimuthDeg,
            companionSight.sextantAltDeg.coerceIn(0.0, 89.5),
            companionSight.azimuthDeg
        )
        val avgEpoch = (moonSight.observedAtEpochMs + companionSight.observedAtEpochMs) / 2L
        val spreadSec = abs(moonSight.observedAtEpochMs - companionSight.observedAtEpochMs) / 1000.0
        return LunarSightPair(
            moonSight = moonSight,
            companionSight = companionSight,
            companionBody = companionBody,
            estimatedApparentLdDeg = appLd,
            averageEpochMs = avgEpoch,
            timeSpreadSec = spreadSec
        )
    }

    /**
     * Formats an angle in degrees as "DD°MM.M'".
     */
    fun formatArcDegMin(deg: Double): String {
        val sign = if (deg < 0.0) "-" else ""
        val absDeg = abs(deg)
        val whole = absDeg.toInt()
        val mins = (absDeg - whole) * 60.0
        return String.format(java.util.Locale.US, "%s%d°%04.1f'", sign, whole, mins)
    }

    /**
     * Formats a watch error in seconds with explicit FAST / SLOW wording.
     */
    fun formatWatchError(watchErrorSec: Double): String {
        val absSec = abs(watchErrorSec)
        val dir = if (watchErrorSec >= 0.0) "FAST" else "SLOW"
        return if (absSec >= 60.0) {
            val mins = (absSec / 60.0).toInt()
            val rem = absSec - mins * 60.0
            String.format(java.util.Locale.US, "%dm %04.1fs %s", mins, rem, dir)
        } else {
            String.format(java.util.Locale.US, "%.1fs %s", absSec, dir)
        }
    }

    /**
     * Formats implied longitude shift from watch error (4 sec = 1' of longitude).
     */
    fun formatLonShift(lonShiftArcMin: Double): String {
        val absMin = abs(lonShiftArcMin)
        val dir = if (lonShiftArcMin >= 0.0) "E" else "W"
        return if (absMin >= 60.0) {
            String.format(java.util.Locale.US, "%d°%04.1f' %s", (absMin / 60.0).toInt(), absMin % 60.0, dir)
        } else {
            String.format(java.util.Locale.US, "%.1f' %s", absMin, dir)
        }
    }
}
