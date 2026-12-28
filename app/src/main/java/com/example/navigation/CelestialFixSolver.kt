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

    /**
     * Simultaneous 3-body linearized least-squares hook solving for (ΔLat, ΔLon, Δb),
     * where Δb absorbs any constant residual elevation bias remaining after the 180° roll-flip.
     *
     * Requires 3+ sights captured within [maxWindowSec] (default 180s) across wide azimuths.
     * Normal equations solve N · [ΔLat°, ΔLon°·cos(Lat), Δb°]^T = A^T · (Ho - Hc).
     */
    fun solveThreeBodyFix(
        sights: List<SightRecord>,
        assumedLatDeg: Double = sights.firstOrNull()?.phoneLat ?: 0.0,
        assumedLonDeg: Double = sights.firstOrNull()?.phoneLon ?: 0.0,
        maxWindowSec: Long = 180L
    ): ThreeBodyBiasFixSolution {
        if (sights.size < 3) {
            return ThreeBodyBiasFixSolution(
                converged = false,
                sightCount = sights.size,
                timeSpanSec = 0.0,
                azimuthSpreadDeg = 0.0,
                assumedLatDeg = assumedLatDeg,
                assumedLonDeg = assumedLonDeg,
                improvedLatDeg = assumedLatDeg,
                improvedLonDeg = assumedLonDeg,
                deltaLatDeg = 0.0,
                deltaLonDeg = 0.0,
                deltaBiasDeg = 0.0,
                deltaBiasArcMin = 0.0,
                rmsResidualArcMin = 0.0,
                matrixDeterminant = 0.0,
                statusMessage = "Need at least 3 sights (have ${sights.size})."
            )
        }

        val minT = sights.minOf { it.observedAtEpochMs }
        val maxT = sights.maxOf { it.observedAtEpochMs }
        val timeSpanSec = ((maxT - minT).coerceAtLeast(0L)) / 1000.0
        if (timeSpanSec > maxWindowSec.toDouble()) {
            return ThreeBodyBiasFixSolution(
                converged = false,
                sightCount = sights.size,
                timeSpanSec = timeSpanSec,
                azimuthSpreadDeg = 0.0,
                assumedLatDeg = assumedLatDeg,
                assumedLonDeg = assumedLonDeg,
                improvedLatDeg = assumedLatDeg,
                improvedLonDeg = assumedLonDeg,
                deltaLatDeg = 0.0,
                deltaLonDeg = 0.0,
                deltaBiasDeg = 0.0,
                deltaBiasArcMin = 0.0,
                rmsResidualArcMin = 0.0,
                matrixDeterminant = 0.0,
                statusMessage = String.format(
                    java.util.Locale.US,
                    "Sights span %.0fs (exceeds %ds simultaneous window).",
                    timeSpanSec,
                    maxWindowSec
                )
            )
        }

        val initialLat = assumedLatDeg.coerceIn(-85.0, 85.0)
        val initialLon = wrapLongitude(assumedLonDeg)
        var curLat = initialLat
        var curLon = initialLon
        var curBiasDeg = 0.0
        var lastDet = 0.0
        var azSpread = 0.0
        var converged = false

        // Up to 6 Gauss-Newton steps for clean convergence on (ΔLat, ΔLon, Δb).
        for (iter in 1..6) {
            val n = Array(3) { DoubleArray(3) }
            val rhs = DoubleArray(3)
            val znList = mutableListOf<Double>()

            for (sight in sights) {
                val (_, hcDeg, znDeg) = computeHcAndZn(curLat, curLon, sight.ghaDeg, sight.decDeg)
                znList += znDeg
                val znRad = znDeg * DEG_TO_RAD
                val row = doubleArrayOf(cos(znRad), sin(znRad), 1.0)
                val residualDeg = (sight.observedAltDeg - curBiasDeg) - hcDeg

                for (r in 0..2) {
                    rhs[r] += row[r] * residualDeg
                    for (c in 0..2) {
                        n[r][c] += row[r] * row[c]
                    }
                }
            }
            azSpread = computeMaxAzimuthSpreadDeg(znList)
            lastDet = determinant3x3(n)
            if (abs(lastDet) < 1e-6) {
                return ThreeBodyBiasFixSolution(
                    converged = false,
                    sightCount = sights.size,
                    timeSpanSec = timeSpanSec,
                    azimuthSpreadDeg = azSpread,
                    assumedLatDeg = initialLat,
                    assumedLonDeg = initialLon,
                    improvedLatDeg = curLat,
                    improvedLonDeg = curLon,
                    deltaLatDeg = curLat - initialLat,
                    deltaLonDeg = wrapLongitude(curLon - initialLon),
                    deltaBiasDeg = curBiasDeg,
                    deltaBiasArcMin = curBiasDeg * 60.0,
                    rmsResidualArcMin = 0.0,
                    matrixDeterminant = lastDet,
                    statusMessage = "Sights too tightly grouped in azimuth to separate Δb."
                )
            }

            val step = solveLinear3x3(n, rhs) ?: break
            val cosLat = cos(curLat * DEG_TO_RAD).coerceAtLeast(0.08)
            val dLat = step[0].coerceIn(-10.0, 10.0)
            val dLon = (step[1] / cosLat).coerceIn(-10.0 / cosLat, 10.0 / cosLat)
            val dBias = step[2].coerceIn(-5.0, 5.0)

            curLat = (curLat + dLat).coerceIn(-89.5, 89.5)
            curLon = wrapLongitude(curLon + dLon)
            curBiasDeg += dBias

            if (abs(dLat) < 1e-5 && abs(dLon) < 1e-5 && abs(dBias) < 1e-5) {
                converged = true
                break
            }
            if (iter == 6) converged = true
        }

        val finalResSq = sights.map { sight ->
            val (_, hcDeg, _) = computeHcAndZn(curLat, curLon, sight.ghaDeg, sight.decDeg)
            val errMin = (sight.observedAltDeg - curBiasDeg - hcDeg) * 60.0
            errMin * errMin
        }.average()
        val rmsArcMin = sqrt(finalResSq)

        return ThreeBodyBiasFixSolution(
            converged = converged,
            sightCount = sights.size,
            timeSpanSec = timeSpanSec,
            azimuthSpreadDeg = azSpread,
            assumedLatDeg = initialLat,
            assumedLonDeg = initialLon,
            improvedLatDeg = curLat,
            improvedLonDeg = curLon,
            deltaLatDeg = curLat - initialLat,
            deltaLonDeg = wrapLongitude(curLon - initialLon),
            deltaBiasDeg = curBiasDeg,
            deltaBiasArcMin = curBiasDeg * 60.0,
            rmsResidualArcMin = rmsArcMin,
            matrixDeterminant = lastDet,
            statusMessage = String.format(
                java.util.Locale.US,
                "3×3 solve: Δb %+.1f' • RMS %.1f' • spread %.0f°",
                curBiasDeg * 60.0,
                rmsArcMin,
                azSpread
            )
        )
    }

    private fun computeMaxAzimuthSpreadDeg(azimuthsDeg: List<Double>): Double {
        if (azimuthsDeg.size < 2) return 0.0
        val sorted = azimuthsDeg.map { AlmanacEngine.normalizeDegrees(it) }.sorted()
        var maxGap = 0.0
        for (i in 0 until sorted.size - 1) {
            maxGap = kotlin.math.max(maxGap, sorted[i + 1] - sorted[i])
        }
        val wrapGap = (360.0 - sorted.last()) + sorted.first()
        maxGap = kotlin.math.max(maxGap, wrapGap)
        return (360.0 - maxGap).coerceIn(0.0, 360.0)
    }

    private fun determinant3x3(m: Array<DoubleArray>): Double =
        m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) -
            m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
            m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])

    private fun solveLinear3x3(aIn: Array<DoubleArray>, bIn: DoubleArray): DoubleArray? {
        val a = Array(3) { r -> doubleArrayOf(aIn[r][0], aIn[r][1], aIn[r][2], bIn[r]) }
        for (col in 0..2) {
            var pivot = col
            for (r in col + 1..2) {
                if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            }
            if (abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) {
                val tmp = a[col]
                a[col] = a[pivot]
                a[pivot] = tmp
            }
            val div = a[col][col]
            for (j in col..3) a[col][j] /= div
            for (r in 0..2) {
                if (r == col) continue
                val factor = a[r][col]
                for (j in col..3) a[r][j] -= factor * a[col][j]
            }
        }
        return doubleArrayOf(a[0][3], a[1][3], a[2][3])
    }
}

/**
 * Result of the 3-body simultaneous linearized least-squares fix solving for (ΔLat, ΔLon, Δb).
 */
data class ThreeBodyBiasFixSolution(
    val converged: Boolean,
    val sightCount: Int,
    val timeSpanSec: Double,
    val azimuthSpreadDeg: Double,
    val assumedLatDeg: Double,
    val assumedLonDeg: Double,
    val improvedLatDeg: Double,
    val improvedLonDeg: Double,
    val deltaLatDeg: Double,
    val deltaLonDeg: Double,
    val deltaBiasDeg: Double,
    val deltaBiasArcMin: Double,
    val rmsResidualArcMin: Double,
    val matrixDeterminant: Double,
    val statusMessage: String
)
