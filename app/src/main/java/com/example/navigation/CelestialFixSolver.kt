package com.example.navigation

import com.example.almanac.AlmanacEngine
import com.example.data.SightRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Holds the answer for one sight after we compare what you measured (Ho) to your guessed spot (Hc).
data class SightReductionResult(
    val sight: SightRecord,
    val lhaDeg: Double,                   // Local angle to the star from your guessed spot.
    val computedAltDeg: Double,           // How high the star SHOULD be from your guessed spot (Hc).
    val trueAzimuthDeg: Double,           // True compass direction toward the star (Zn).
    val interceptNm: Double,              // Miles off from your guess (+ means Toward the star, - means Away).
    val isToward: Boolean,                // True if your line moves closer to the star.
    val runningOffsetNm: Double = 0.0,    // Extra miles your boat moved if doing a Running Fix.
    val p1Deg: Double = interceptNm / 60.0, // Intercept converted from nautical miles into degrees.
    val p2Deg: Double = 0.0,              // Extra degree shift from your boat moving.
    val effectiveInterceptNm: Double = interceptNm // Total miles shifted after advancing the line.
)

/**
 * Full numeric worksheet for Rodger E. Farley's "Celestial Navigation in a Teacup" (p. 69):
 * "Calculating a Fix from Multiple LOPs from a Fixed Assumed Position While Running".
 */
data class FarleyFixWorksheet(
    val sightCountN: Int,
    val isRunningFix: Boolean,
    val speedKnots: Double,
    val trueCourseDeg: Double,
    val fixTimeEpochMs: Long,
    val initialAssumedLatDeg: Double,
    val initialAssumedLonDeg: Double,
    val finalAssumedLatDeg: Double,
    val finalAssumedLonDeg: Double,
    val improvedLatDeg: Double,
    val improvedLonDeg: Double,
    val firstStepDistNm: Double, // dist from initial (LAT_A, LON_A) — Farley rule: < 20 nm or re-iterate
    val finalStepDistNm: Double, // dist on final iteration
    val iterations: Int,
    val sumA: Double, // A = Σ cos(AZM_n)^2
    val sumB: Double, // B = Σ cos(AZM_n) * sin(AZM_n)
    val sumC: Double, // C = Σ sin(AZM_n)^2
    val sumD: Double, // D = Σ cos(AZM_n) * (p1_n + p2_n)
    val sumE: Double, // E = Σ sin(AZM_n) * (p1_n + p2_n)
    val detG: Double  // G = A * C - B^2
)

data class CelestialFixSolution(
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val rmsResidualNm: Double,
    val methodLabel: String,
    val sightCount: Int,
    val converged: Boolean,
    val reductionsAtFix: List<SightReductionResult>,
    val polarisLatDeg: Double? = null,
    val isRunningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0,
    val fixTimeEpochMs: Long = 0L,
    val farleyWorksheet: FarleyFixWorksheet? = null
)

/**
 * The math brain that finds WHERE you are on Earth!
 * Each star sight gives us a straight Line of Position (LOP).
 * When 2 or more lines cross, that crossing spot is your Fix (Latitude & Longitude).
 * If your boat is moving, it slides older lines forward along your speed and course.
 */
object CelestialFixSolver {

    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Given a guessed spot on Earth (Lat, Lon) and where the star is (GHA, Dec),
     * tells us how HIGH the star should look (Hc) and what DIRECTION to look (Zn).
     * Rule: North and East are positive (+); South and West are negative (-).
     */
    fun computeHcAndZn(
        latDeg: Double,
        lonDeg: Double,
        ghaDeg: Double,
        decDeg: Double
    ): Triple<Double, Double, Double> {
        val lhaDeg = AlmanacEngine.normalizeDegrees(ghaDeg + lonDeg)
        val latRad = latDeg * DEG_TO_RAD
        val decRad = decDeg * DEG_TO_RAD
        val lhaRad = lhaDeg * DEG_TO_RAD

        val sinHc = (sin(latRad) * sin(decRad) + cos(latRad) * cos(decRad) * cos(lhaRad))
            .coerceIn(-1.0, 1.0)
        val hcRad = asin(sinHc)
        val hcDeg = hcRad * RAD_TO_DEG

        val cosLatCosHc = (cos(latRad) * cos(hcRad)).let { if (abs(it) < 1e-9) 1e-9 else it }
        val cosZ = ((sin(decRad) - sin(latRad) * sinHc) / cosLatCosHc).coerceIn(-1.0, 1.0)
        val zDeg = acos(cosZ) * RAD_TO_DEG

        val znDeg = if (lhaDeg > 180.0) {
            AlmanacEngine.normalizeDegrees(zDeg)
        } else {
            AlmanacEngine.normalizeDegrees(360.0 - zDeg)
        }
        return Triple(lhaDeg, hcDeg, znDeg)
    }

    // Compares one sight against your assumed spot and optionally slides it forward if your boat moved.
    fun reduceSight(
        sight: SightRecord,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        runningFix: Boolean = false,
        speedKnots: Double = 0.0,
        trueCourseDeg: Double = 0.0,
        fixTimeEpochMs: Long = sight.observedAtEpochMs
    ): SightReductionResult {
        val (lhaDeg, hcDeg, znDeg) = computeHcAndZn(
            latDeg = assumedLatDeg,
            lonDeg = assumedLonDeg,
            ghaDeg = sight.ghaDeg,
            decDeg = sight.decDeg
        )
        val doffsetNm = (sight.observedAltDeg - hcDeg) * 60.0
        val effectiveSpeed = if (runningFix && speedKnots > 0.0) speedKnots else 0.0
        val deltaHours = if (effectiveSpeed > 0.0 && fixTimeEpochMs > 0L && sight.observedAtEpochMs > 0L) {
            (fixTimeEpochMs - sight.observedAtEpochMs).toDouble() / 3_600_000.0
        } else {
            0.0
        }
        val roffsetNm = effectiveSpeed * deltaHours
        val p1Deg = doffsetNm / 60.0
        val p2Deg = (roffsetNm / 60.0) * cos((znDeg - trueCourseDeg) * DEG_TO_RAD)
        val effectiveInterceptNm = (p1Deg + p2Deg) * 60.0

        return SightReductionResult(
            sight = sight,
            lhaDeg = lhaDeg,
            computedAltDeg = hcDeg,
            trueAzimuthDeg = znDeg,
            interceptNm = doffsetNm,
            isToward = doffsetNm >= 0.0,
            runningOffsetNm = roffsetNm,
            p1Deg = p1Deg,
            p2Deg = p2Deg,
            effectiveInterceptNm = effectiveInterceptNm
        )
    }

    /**
     * Takes all checked sights in a fix and finds the best-matching Latitude & Longitude.
     * It repeats the math a few times, getting closer and closer until the spot stops moving!
     */
    fun solveFix(
        sights: List<SightRecord>,
        drLatDeg: Double,
        drLonDeg: Double,
        runningFix: Boolean = false,
        speedKnots: Double = 0.0,
        trueCourseDeg: Double = 0.0
    ): CelestialFixSolution? {
        if (sights.isEmpty()) return null

        val effectiveSpeed = if (runningFix) speedKnots.coerceIn(0.0, 60.0) else 0.0
        val effectiveRunning = runningFix && effectiveSpeed > 0.0
        val normCourse = AlmanacEngine.normalizeDegrees(trueCourseDeg)
        val fixTimeEpochMs = sights.maxOf { it.observedAtEpochMs }

        val initialLat = drLatDeg.coerceIn(-85.0, 85.0)
        val initialLon = wrapLongitude(drLonDeg)

        // Check if any sight is Polaris for direct latitude reference
        val polarisSight = sights.firstOrNull { it.bodyId.equals("POLARIS", ignoreCase = true) }
        val polarisLat = polarisSight?.let { estimatePolarisLatitude(it, initialLon) }

        if (sights.size == 1) {
            val single = reduceSight(
                sight = sights.first(),
                assumedLatDeg = initialLat,
                assumedLonDeg = initialLon,
                runningFix = effectiveRunning,
                speedKnots = effectiveSpeed,
                trueCourseDeg = normCourse,
                fixTimeEpochMs = fixTimeEpochMs
            )
            val azmRad = single.trueAzimuthDeg * DEG_TO_RAD
            val pTotal = single.p1Deg + single.p2Deg
            val dLatDeg = pTotal * cos(azmRad)
            val cosLat = cos(initialLat * DEG_TO_RAD).coerceAtLeast(0.1)
            val dLonDeg = (pTotal * sin(azmRad)) / cosLat

            val mppLat = (initialLat + dLatDeg).coerceIn(-89.5, 89.5)
            val mppLon = wrapLongitude(initialLon + dLonDeg)
            val distNm = computeFarleyDistNm(initialLat, initialLon, mppLat, mppLon)
            val cosA = cos(azmRad)
            val sinA = sin(azmRad)
            val label = if (polarisLat != null) {
                "Polaris Latitude + Single LOP"
            } else {
                "Farley Single-LOP Estimate (MPP)"
            }
            val worksheet = FarleyFixWorksheet(
                sightCountN = 1,
                isRunningFix = effectiveRunning,
                speedKnots = effectiveSpeed,
                trueCourseDeg = normCourse,
                fixTimeEpochMs = fixTimeEpochMs,
                initialAssumedLatDeg = initialLat,
                initialAssumedLonDeg = initialLon,
                finalAssumedLatDeg = initialLat,
                finalAssumedLonDeg = initialLon,
                improvedLatDeg = mppLat,
                improvedLonDeg = mppLon,
                firstStepDistNm = distNm,
                finalStepDistNm = distNm,
                iterations = 1,
                sumA = cosA * cosA,
                sumB = cosA * sinA,
                sumC = sinA * sinA,
                sumD = cosA * pTotal,
                sumE = sinA * pTotal,
                detG = 0.0
            )
            val atFix = reduceSight(
                sight = sights.first(),
                assumedLatDeg = polarisLat ?: mppLat,
                assumedLonDeg = mppLon,
                runningFix = effectiveRunning,
                speedKnots = effectiveSpeed,
                trueCourseDeg = normCourse,
                fixTimeEpochMs = fixTimeEpochMs
            )
            return CelestialFixSolution(
                latitudeDeg = polarisLat ?: mppLat,
                longitudeDeg = mppLon,
                rmsResidualNm = 0.0,
                methodLabel = label,
                sightCount = 1,
                converged = true,
                reductionsAtFix = listOf(atFix),
                polarisLatDeg = polarisLat,
                isRunningFix = effectiveRunning,
                speedKnots = effectiveSpeed,
                trueCourseDeg = normCourse,
                fixTimeEpochMs = fixTimeEpochMs,
                farleyWorksheet = worksheet
            )
        }

        // Multi-LOP Farley "Celestial Navigation in a Teacup" (p. 69) iterative solver:
        var latA = initialLat
        var lonA = initialLon
        var latI = latA
        var lonI = lonA
        var converged = false
        var iterations = 0
        var firstStepDistNm = 0.0
        var lastStepDistNm = 0.0

        var sumA = 0.0
        var sumB = 0.0
        var sumC = 0.0
        var sumD = 0.0
        var sumE = 0.0
        var detG = 0.0
        var lastAssumedLat = latA
        var lastAssumedLon = lonA

        for (iter in 1..20) {
            iterations = iter
            lastAssumedLat = latA
            lastAssumedLon = lonA

            var a = 0.0
            var b = 0.0
            var c = 0.0
            var d = 0.0
            var e = 0.0

            for (sight in sights) {
                val red = reduceSight(
                    sight = sight,
                    assumedLatDeg = latA,
                    assumedLonDeg = lonA,
                    runningFix = effectiveRunning,
                    speedKnots = effectiveSpeed,
                    trueCourseDeg = normCourse,
                    fixTimeEpochMs = fixTimeEpochMs
                )
                val azmRad = red.trueAzimuthDeg * DEG_TO_RAD
                val cosAz = cos(azmRad)
                val sinAz = sin(azmRad)
                val pSum = red.p1Deg + red.p2Deg

                a += cosAz * cosAz
                b += cosAz * sinAz
                c += sinAz * sinAz
                d += cosAz * pSum
                e += sinAz * pSum
            }

            val g = a * c - b * b
            sumA = a
            sumB = b
            sumC = c
            sumD = d
            sumE = e
            detG = g

            if (abs(g) < 1e-6) {
                // Nearly parallel LOPs (azimuth spread < ~2°) -> cannot solve unique 2D fix
                converged = false
                break
            }

            val cosLatA = cos(latA * DEG_TO_RAD).coerceAtLeast(0.08)
            val dLatDeg = ((c * d - b * e) / g).coerceIn(-15.0, 15.0)
            val dLonDeg = ((a * e - b * d) / (g * cosLatA)).coerceIn(-15.0 / cosLatA, 15.0 / cosLatA)

            latI = (latA + dLatDeg).coerceIn(-89.5, 89.5)
            lonI = wrapLongitude(lonA + dLonDeg)

            val distNm = computeFarleyDistNm(latA, lonA, latI, lonI)
            if (iter == 1) {
                firstStepDistNm = distNm
            }
            lastStepDistNm = distNm

            latA = latI
            lonA = lonI

            if (distNm < 0.001) {
                converged = true
                break
            }
        }

        val finalReductions = sights.map { sight ->
            reduceSight(
                sight = sight,
                assumedLatDeg = latI,
                assumedLonDeg = lonI,
                runningFix = effectiveRunning,
                speedKnots = effectiveSpeed,
                trueCourseDeg = normCourse,
                fixTimeEpochMs = fixTimeEpochMs
            )
        }
        val rmsNm = sqrt(finalReductions.map { it.effectiveInterceptNm * it.effectiveInterceptNm }.average())
        val modeTag = if (effectiveRunning) "Running Fix" else "Stationary Fix"
        val methodLabel = "Farley ${sights.size}-LOP $modeTag"

        val worksheet = FarleyFixWorksheet(
            sightCountN = sights.size,
            isRunningFix = effectiveRunning,
            speedKnots = effectiveSpeed,
            trueCourseDeg = normCourse,
            fixTimeEpochMs = fixTimeEpochMs,
            initialAssumedLatDeg = initialLat,
            initialAssumedLonDeg = initialLon,
            finalAssumedLatDeg = lastAssumedLat,
            finalAssumedLonDeg = lastAssumedLon,
            improvedLatDeg = latI,
            improvedLonDeg = lonI,
            firstStepDistNm = firstStepDistNm,
            finalStepDistNm = lastStepDistNm,
            iterations = iterations,
            sumA = sumA,
            sumB = sumB,
            sumC = sumC,
            sumD = sumD,
            sumE = sumE,
            detG = detG
        )

        return CelestialFixSolution(
            latitudeDeg = latI,
            longitudeDeg = lonI,
            rmsResidualNm = rmsNm,
            methodLabel = methodLabel,
            sightCount = sights.size,
            converged = converged,
            reductionsAtFix = finalReductions,
            polarisLatDeg = polarisLat,
            isRunningFix = effectiveRunning,
            speedKnots = effectiveSpeed,
            trueCourseDeg = normCourse,
            fixTimeEpochMs = fixTimeEpochMs,
            farleyWorksheet = worksheet
        )
    }

    /**
     * Farley's distance formula (p. 69):
     * dist = 60 * sqrt((LON_I - LON_A)^2 * cos(LAT_A)^2 + (LAT_I - LAT_A)^2)
     */
    fun computeFarleyDistNm(
        latADeg: Double,
        lonADeg: Double,
        latIDeg: Double,
        lonIDeg: Double
    ): Double {
        var dLon = lonIDeg - lonADeg
        while (dLon > 180.0) dLon -= 360.0
        while (dLon < -180.0) dLon += 360.0
        val dLat = latIDeg - latADeg
        val cosLat = cos(latADeg * DEG_TO_RAD)
        return 60.0 * sqrt(dLon * dLon * cosLat * cosLat + dLat * dLat)
    }

    /**
     * Computes latitude directly from Polaris Ho using the first-order polar distance formula:
     * Lat ≈ Ho - p * cos(LHA_Polaris) + 0.5 * p^2 * sin^2(LHA_Polaris) * tan(Ho)
     */
    fun estimatePolarisLatitude(sight: SightRecord, assumedLonDeg: Double): Double {
        val polarDistDeg = (90.0 - sight.decDeg).coerceAtLeast(0.0)
        val lhaRad = AlmanacEngine.normalizeDegrees(sight.ghaDeg + assumedLonDeg) * DEG_TO_RAD
        val pRad = polarDistDeg * DEG_TO_RAD
        val hoRad = sight.observedAltDeg * DEG_TO_RAD
        val latRad = hoRad - pRad * cos(lhaRad) +
            0.5 * pRad * pRad * sin(lhaRad) * sin(lhaRad) * kotlin.math.tan(hoRad)
        return (latRad * RAD_TO_DEG).coerceIn(-90.0, 90.0)
    }

    private fun wrapLongitude(lonDeg: Double): Double {
        var l = ((lonDeg + 180.0) % 360.0)
        if (l < 0.0) l += 360.0
        return l - 180.0
    }
}
