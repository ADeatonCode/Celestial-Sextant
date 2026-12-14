package com.example.navigation

import com.example.almanac.AlmanacEngine
import com.example.data.SightRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SightReductionResult(
    val sight: SightRecord,
    val lhaDeg: Double,
    val computedAltDeg: Double,
    val trueAzimuthDeg: Double,
    val interceptNm: Double, // Positive = Toward (T), Negative = Away (A)
    val isToward: Boolean
)

data class CelestialFixSolution(
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val rmsResidualNm: Double,
    val methodLabel: String,
    val sightCount: Int,
    val converged: Boolean,
    val reductionsAtFix: List<SightReductionResult>,
    val polarisLatDeg: Double? = null
)

/**
 * Celestial Navigation Sight Reduction & Lat/Lon Fix Solver.
 *
 * Implements the Marcq St-Hilaire Intercept Method (invented by French Navy Admiral
 * Adolphe Marcq de Saint-Hilaire, standard in both USNO Pub. 249 / Bowditch and
 * French SHOM / IMCCE Éphémérides Nautiques):
 * - Computes Hc (Computed Altitude), Zn (True Azimuth), and Intercept a = (Ho - Hc) * 60 nm
 * - Performs iterative least-squares Gauss-Newton LOP intersection across 2..N sights to
 *   solve directly for observer Latitude and Longitude.
 * - Supports single-sight Polaris latitude estimation and single-LOP projection from DR.
 */
object CelestialFixSolver {

    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Computes Hc (Computed Altitude) and Zn (True Azimuth) for a celestial body with
     * ephemeris (ghaDeg, decDeg) viewed from an assumed/DR position (latDeg, lonDeg).
     * Convention: East longitude is positive (+), West longitude is negative (-).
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

    fun reduceSight(
        sight: SightRecord,
        assumedLatDeg: Double,
        assumedLonDeg: Double
    ): SightReductionResult {
        val (lhaDeg, hcDeg, znDeg) = computeHcAndZn(
            latDeg = assumedLatDeg,
            lonDeg = assumedLonDeg,
            ghaDeg = sight.ghaDeg,
            decDeg = sight.decDeg
        )
        val interceptNm = (sight.observedAltDeg - hcDeg) * 60.0
        return SightReductionResult(
            sight = sight,
            lhaDeg = lhaDeg,
            computedAltDeg = hcDeg,
            trueAzimuthDeg = znDeg,
            interceptNm = interceptNm,
            isToward = interceptNm >= 0.0
        )
    }

    /**
     * Solves observer Latitude and Longitude from [sights] using iterative least-squares
     * Marcq St-Hilaire Line-of-Position intersection starting at [drLatDeg], [drLonDeg].
     */
    fun solveFix(
        sights: List<SightRecord>,
        drLatDeg: Double,
        drLonDeg: Double
    ): CelestialFixSolution? {
        if (sights.isEmpty()) return null

        // Check if any sight is Polaris for direct latitude reference
        val polarisSight = sights.firstOrNull { it.bodyId.equals("POLARIS", ignoreCase = true) }
        val polarisLat = polarisSight?.let { estimatePolarisLatitude(it, drLonDeg) }

        if (sights.size == 1) {
            val single = reduceSight(sights.first(), drLatDeg, drLonDeg)
            // Most Probable Position (MPP) along the single LOP from DR:
            // Move along azimuth Zn by intercept distance (nm / 60 deg)
            val znRad = single.trueAzimuthDeg * DEG_TO_RAD
            val dLatDeg = (single.interceptNm / 60.0) * cos(znRad)
            val cosLat = cos(drLatDeg * DEG_TO_RAD).coerceAtLeast(0.1)
            val dLonDeg = ((single.interceptNm / 60.0) * sin(znRad)) / cosLat

            val mppLat = (drLatDeg + dLatDeg).coerceIn(-89.5, 89.5)
            val mppLon = wrapLongitude(drLonDeg + dLonDeg)
            val label = if (polarisLat != null) {
                "Polaris Latitude + Single LOP"
            } else {
                "Single-Sight LOP (MPP from DR)"
            }
            return CelestialFixSolution(
                latitudeDeg = polarisLat ?: mppLat,
                longitudeDeg = mppLon,
                rmsResidualNm = 0.0,
                methodLabel = label,
                sightCount = 1,
                converged = true,
                reductionsAtFix = listOf(single),
                polarisLatDeg = polarisLat
            )
        }

        // Iterative Gauss-Newton least-squares intersection of 2..N Lines of Position:
        // Equation per sight i: cos(Zn_i) * dLat + sin(Zn_i) * dDep = intercept_i
        // where dDep = dLon * cos(Lat)
        var estLat = drLatDeg.coerceIn(-85.0, 85.0)
        var estLon = wrapLongitude(drLonDeg)
        var converged = false

        repeat(20) {
            var a11 = 0.0
            var a12 = 0.0
            var a22 = 0.0
            var b1 = 0.0
            var b2 = 0.0

            for (sight in sights) {
                val (_, hcDeg, znDeg) = computeHcAndZn(estLat, estLon, sight.ghaDeg, sight.decDeg)
                val interceptDeg = sight.observedAltDeg - hcDeg
                val znRad = znDeg * DEG_TO_RAD
                val c = cos(znRad)
                val s = sin(znRad)

                a11 += c * c
                a12 += c * s
                a22 += s * s
                b1 += c * interceptDeg
                b2 += s * interceptDeg
            }

            val det = a11 * a22 - a12 * a12
            if (abs(det) < 1e-6) {
                // Nearly parallel LOPs (az spread < ~2°) -> cannot resolve unique 2D intersection
                converged = false
                return@repeat
            }

            val dLatDeg = ((a22 * b1 - a12 * b2) / det).coerceIn(-15.0, 15.0)
            val dDepDeg = ((-a12 * b1 + a11 * b2) / det).coerceIn(-15.0, 15.0)
            val cosLat = cos(estLat * DEG_TO_RAD).coerceAtLeast(0.08)
            val dLonDeg = dDepDeg / cosLat

            estLat = (estLat + dLatDeg).coerceIn(-89.5, 89.5)
            estLon = wrapLongitude(estLon + dLonDeg)

            if (sqrt(dLatDeg * dLatDeg + dDepDeg * dDepDeg) < 1e-5) {
                converged = true
                return@repeat
            }
        }

        val finalReductions = sights.map { reduceSight(it, estLat, estLon) }
        val rmsNm = sqrt(finalReductions.map { it.interceptNm * it.interceptNm }.average())

        return CelestialFixSolution(
            latitudeDeg = estLat,
            longitudeDeg = estLon,
            rmsResidualNm = rmsNm,
            methodLabel = "Marcq St-Hilaire ${sights.size}-Sight Fix",
            sightCount = sights.size,
            converged = converged,
            reductionsAtFix = finalReductions,
            polarisLatDeg = polarisLat
        )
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
