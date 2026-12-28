package com.example.sensors

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// One aligned reference star (or planet/Moon/Sun) captured during 3-Star Sky Align.
data class AlignStarObservation(
    val bodyId: String,
    val bodyName: String,
    val trueApparentAltDeg: Double,
    val trueZnDeg: Double,
    val measuredAltDeg: Double,
    val measuredAzDeg: Double,
    val residualIeArcMin: Double
)

// Lunar-distance-style sanity check comparing the phone's measured gap between two stars
// against the true Almanac sky gap (independent of GPS position and compass heading).
data class StarPairSeparationCheck(
    val label: String,
    val measuredSepDeg: Double,
    val trueSepDeg: Double,
    val errorDeg: Double
)

// Result from solving 3 reference stars for a sky-wide constant IE + optional tilted-horizon plane.
data class ThreeStarAlignSolution(
    val indexErrorArcMin: Double,
    val tiltNorthArcMin: Double,
    val tiltEastArcMin: Double,
    val azimuthBiasDeg: Double,
    val tiltPlaneSolved: Boolean,
    val geometryDeterminant: Double,
    val maxPairSeparationErrorDeg: Double,
    val pairChecks: List<StarPairSeparationCheck>,
    val note: String
)

/**
 * Pure math solver for 3-Star Sky Align.
 *
 * Fits the altitude error surface across the sky:
 *   IE(Zn) = indexError + tiltNorth * cos(Zn) + tiltEast * sin(Zn)
 *
 * If two stars are stacked nearly vertically (small horizontal determinant), the perpendicular
 * tilt axis is poorly constrained, so the solver safely falls back to the mean IE rather than
 * amplifying sensor noise across the rest of the sky.
 */
object ThreeStarAlignSolver {

    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    // Minimum |det| on the unit-circle triangle before applying the (tiltN, tiltE) plane.
    // An equilateral 120° triangle gives ~2.60; two stars 10° apart + one 60° away gives ~0.08.
    const val MIN_HEALTHY_DET = 0.35
    private const val MAX_REASONABLE_TILT_ARCMIN = 180.0

    fun sphericalSeparationDeg(
        alt1Deg: Double,
        az1Deg: Double,
        alt2Deg: Double,
        az2Deg: Double
    ): Double {
        val a1 = alt1Deg * DEG_TO_RAD
        val a2 = alt2Deg * DEG_TO_RAD
        val dAz = (az1Deg - az2Deg) * DEG_TO_RAD
        val cosSep = (sin(a1) * sin(a2) + cos(a1) * cos(a2) * cos(dAz)).coerceIn(-1.0, 1.0)
        return acos(cosSep) * RAD_TO_DEG
    }

    fun solve(observations: List<AlignStarObservation>): ThreeStarAlignSolution {
        require(observations.size == 3) { "Three-star alignment requires exactly 3 observations" }
        val o1 = observations[0]
        val o2 = observations[1]
        val o3 = observations[2]

        val pairs = listOf(
            buildPairCheck("S1↔S2", o1, o2),
            buildPairCheck("S1↔S3", o1, o3),
            buildPairCheck("S2↔S3", o2, o3)
        )
        val maxSepErr = pairs.maxOf { abs(it.errorDeg) }

        val azBiasDeg = circularMeanSignedDeg(
            observations.map { BackCameraOrientationMath.wrapSignedDegrees(it.trueZnDeg - it.measuredAzDeg) }
        )

        val c1 = cos(o1.trueZnDeg * DEG_TO_RAD)
        val s1 = sin(o1.trueZnDeg * DEG_TO_RAD)
        val c2 = cos(o2.trueZnDeg * DEG_TO_RAD)
        val s2 = sin(o2.trueZnDeg * DEG_TO_RAD)
        val c3 = cos(o3.trueZnDeg * DEG_TO_RAD)
        val s3 = sin(o3.trueZnDeg * DEG_TO_RAD)

        val r1 = o1.residualIeArcMin
        val r2 = o2.residualIeArcMin
        val r3 = o3.residualIeArcMin

        val det = det3(
            1.0, c1, s1,
            1.0, c2, s2,
            1.0, c3, s3
        )
        val absDet = abs(det)
        val meanIe = (r1 + r2 + r3) / 3.0

        if (absDet < MIN_HEALTHY_DET) {
            return ThreeStarAlignSolution(
                indexErrorArcMin = meanIe,
                tiltNorthArcMin = 0.0,
                tiltEastArcMin = 0.0,
                azimuthBiasDeg = azBiasDeg,
                tiltPlaneSolved = false,
                geometryDeterminant = absDet,
                maxPairSeparationErrorDeg = maxSepErr,
                pairChecks = pairs,
                note = "Pairs too close horizontally — using mean IE (spread 3 stars ~90°–120° apart to solve tilt)."
            )
        }

        val b0 = det3(
            r1, c1, s1,
            r2, c2, s2,
            r3, c3, s3
        ) / det
        val bN = det3(
            1.0, r1, s1,
            1.0, r2, s2,
            1.0, r3, s3
        ) / det
        val bE = det3(
            1.0, c1, r1,
            1.0, c2, r2,
            1.0, c3, r3
        ) / det

        val tiltMag = hypot(bN, bE)
        if (!b0.isFinite() || !bN.isFinite() || !bE.isFinite() || tiltMag > MAX_REASONABLE_TILT_ARCMIN) {
            return ThreeStarAlignSolution(
                indexErrorArcMin = meanIe,
                tiltNorthArcMin = 0.0,
                tiltEastArcMin = 0.0,
                azimuthBiasDeg = azBiasDeg,
                tiltPlaneSolved = false,
                geometryDeterminant = absDet,
                maxPairSeparationErrorDeg = maxSepErr,
                pairChecks = pairs,
                note = "Solved tilt too large (check target IDs or DR/GPS) — using mean IE."
            )
        }

        return ThreeStarAlignSolution(
            indexErrorArcMin = b0,
            tiltNorthArcMin = bN,
            tiltEastArcMin = bE,
            azimuthBiasDeg = azBiasDeg,
            tiltPlaneSolved = true,
            geometryDeterminant = absDet,
            maxPairSeparationErrorDeg = maxSepErr,
            pairChecks = pairs,
            note = "Full 3-star horizon tilt plane applied."
        )
    }

    private fun buildPairCheck(
        label: String,
        a: AlignStarObservation,
        b: AlignStarObservation
    ): StarPairSeparationCheck {
        val measured = sphericalSeparationDeg(a.measuredAltDeg, a.measuredAzDeg, b.measuredAltDeg, b.measuredAzDeg)
        val truth = sphericalSeparationDeg(a.trueApparentAltDeg, a.trueZnDeg, b.trueApparentAltDeg, b.trueZnDeg)
        return StarPairSeparationCheck(
            label = label,
            measuredSepDeg = measured,
            trueSepDeg = truth,
            errorDeg = measured - truth
        )
    }

    private fun det3(
        a1: Double, b1: Double, c1: Double,
        a2: Double, b2: Double, c2: Double,
        a3: Double, b3: Double, c3: Double
    ): Double =
        a1 * (b2 * c3 - c2 * b3) -
            b1 * (a2 * c3 - c2 * a3) +
            c1 * (a2 * b3 - b2 * a3)

    private fun circularMeanSignedDeg(anglesDeg: List<Double>): Double {
        if (anglesDeg.isEmpty()) return 0.0
        val sinSum = anglesDeg.sumOf { sin(it * DEG_TO_RAD) }
        val cosSum = anglesDeg.sumOf { cos(it * DEG_TO_RAD) }
        return kotlin.math.atan2(sinSum, cosSum) * RAD_TO_DEG
    }

    /**
     * 1-Body check/trim.
     * When [keepTilt] is true, subtracts the existing (tiltNorth, tiltEast) contribution at the
     * target's azimuth so only the uniform Index Error (IE) is adjusted (ideal for daytime Sun
     * checks or mid-session verification after a 3-body alignment).
     */
    fun solveOneBody(
        obs: AlignStarObservation,
        existingIeArcMin: Double,
        existingTiltNorthArcMin: Double,
        existingTiltEastArcMin: Double,
        keepTilt: Boolean
    ): OneBodyAlignSolution {
        val azRad = obs.trueZnDeg * DEG_TO_RAD
        val tiltAtAz = if (keepTilt) {
            existingTiltNorthArcMin * cos(azRad) + existingTiltEastArcMin * sin(azRad)
        } else {
            0.0
        }
        val newIe = obs.residualIeArcMin - tiltAtAz
        val deltaIe = newIe - existingIeArcMin
        val azBiasDeg = BackCameraOrientationMath.wrapSignedDegrees(obs.trueZnDeg - obs.measuredAzDeg)
        val note = if (keepTilt) {
            String.format(
                java.util.Locale.US,
                "IE trimmed by %+.1f' (saved N/E tilt preserved).",
                deltaIe
            )
        } else {
            "Single-body IE applied (tilt cleared to 0.0')."
        }
        return OneBodyAlignSolution(
            indexErrorArcMin = newIe,
            tiltNorthArcMin = if (keepTilt) existingTiltNorthArcMin else 0.0,
            tiltEastArcMin = if (keepTilt) existingTiltEastArcMin else 0.0,
            azimuthBiasDeg = azBiasDeg,
            keptExistingTilt = keepTilt,
            deltaIeArcMin = deltaIe,
            note = note
        )
    }

    /**
     * 2-Body check/align (e.g., Sun + Moon in daylight, or two twilight stars).
     * Always computes the GPS/compass-independent angular separation check (S1↔S2).
     * - When [keepTilt] is true: subtracts the saved N/E tilt from both residuals, trims IE to their
     *   mean, and reports their disagreement [residualSpreadArcMin] so you can tell if the tilt
     *   plane itself has drifted.
     * - When [keepTilt] is false: solves mean IE + a 1D tilt component along the chord between the
     *   two azimuths when they are spread at least ~45° apart; otherwise falls back to mean IE.
     */
    fun solveTwoBodies(
        observations: List<AlignStarObservation>,
        existingIeArcMin: Double,
        existingTiltNorthArcMin: Double,
        existingTiltEastArcMin: Double,
        keepTilt: Boolean
    ): TwoBodyAlignSolution {
        require(observations.size == 2) { "Two-body alignment requires exactly 2 observations" }
        val o1 = observations[0]
        val o2 = observations[1]
        val pair = buildPairCheck("S1↔S2", o1, o2)
        val azBiasDeg = circularMeanSignedDeg(
            observations.map { BackCameraOrientationMath.wrapSignedDegrees(it.trueZnDeg - it.measuredAzDeg) }
        )

        val c1 = cos(o1.trueZnDeg * DEG_TO_RAD)
        val s1 = sin(o1.trueZnDeg * DEG_TO_RAD)
        val c2 = cos(o2.trueZnDeg * DEG_TO_RAD)
        val s2 = sin(o2.trueZnDeg * DEG_TO_RAD)

        val r1 = o1.residualIeArcMin
        val r2 = o2.residualIeArcMin

        if (keepTilt) {
            val ie1 = r1 - (existingTiltNorthArcMin * c1 + existingTiltEastArcMin * s1)
            val ie2 = r2 - (existingTiltNorthArcMin * c2 + existingTiltEastArcMin * s2)
            val meanIe = (ie1 + ie2) / 2.0
            val spread = abs(ie1 - ie2)
            val deltaIe = meanIe - existingIeArcMin
            val note = if (spread <= 15.0) {
                String.format(
                    java.util.Locale.US,
                    "Saved tilt holds well (spread %.1f'). IE trimmed %+.1f'.",
                    spread,
                    deltaIe
                )
            } else {
                String.format(
                    java.util.Locale.US,
                    "High residual spread (%.1f') — tilt may have shifted; consider 3-Body align.",
                    spread
                )
            }
            return TwoBodyAlignSolution(
                indexErrorArcMin = meanIe,
                tiltNorthArcMin = existingTiltNorthArcMin,
                tiltEastArcMin = existingTiltEastArcMin,
                azimuthBiasDeg = azBiasDeg,
                keptExistingTilt = true,
                solvedChordTilt = false,
                residualSpreadArcMin = spread,
                pairCheck = pair,
                note = note
            )
        }

        // Fresh 2-body solve: fit IE + 1D tilt along the chord vector h = ((c1-c2)/2, (s1-s2)/2)
        val mN = (c1 + c2) / 2.0
        val mE = (s1 + s2) / 2.0
        val hN = (c1 - c2) / 2.0
        val hE = (s1 - s2) / 2.0
        val halfChord = hypot(hN, hE) // sin(|ΔAz| / 2); 0.383 ≈ 45° azimuth separation
        val meanIe = (r1 + r2) / 2.0

        if (halfChord < 0.38) {
            return TwoBodyAlignSolution(
                indexErrorArcMin = meanIe,
                tiltNorthArcMin = 0.0,
                tiltEastArcMin = 0.0,
                azimuthBiasDeg = azBiasDeg,
                keptExistingTilt = false,
                solvedChordTilt = false,
                residualSpreadArcMin = abs(r1 - r2),
                pairCheck = pair,
                note = "Bodies too close in azimuth (<45°) — using mean IE."
            )
        }

        val uN = hN / halfChord
        val uE = hE / halfChord
        val slopeAlongChord = (r1 - r2) / (2.0 * halfChord)
        val tiltN = slopeAlongChord * uN
        val tiltE = slopeAlongChord * uE
        val tiltMag = hypot(tiltN, tiltE)
        val b0 = meanIe - (tiltN * mN + tiltE * mE)

        if (!b0.isFinite() || !tiltN.isFinite() || !tiltE.isFinite() || tiltMag > MAX_REASONABLE_TILT_ARCMIN) {
            return TwoBodyAlignSolution(
                indexErrorArcMin = meanIe,
                tiltNorthArcMin = 0.0,
                tiltEastArcMin = 0.0,
                azimuthBiasDeg = azBiasDeg,
                keptExistingTilt = false,
                solvedChordTilt = false,
                residualSpreadArcMin = abs(r1 - r2),
                pairCheck = pair,
                note = "Solved tilt too large (check target IDs or DR/GPS) — using mean IE."
            )
        }

        return TwoBodyAlignSolution(
            indexErrorArcMin = b0,
            tiltNorthArcMin = tiltN,
            tiltEastArcMin = tiltE,
            azimuthBiasDeg = azBiasDeg,
            keptExistingTilt = false,
            solvedChordTilt = true,
            residualSpreadArcMin = abs(r1 - r2),
            pairCheck = pair,
            note = "1D tilt along S1↔S2 axis applied. Use 3-Body for full 360° tilt plane."
        )
    }
}

enum class AlignMode(val count: Int, val label: String) {
    ONE_BODY(1, "1-Body"),
    TWO_BODY(2, "2-Body"),
    THREE_BODY(3, "3-Body")
}

data class OneBodyAlignSolution(
    val indexErrorArcMin: Double,
    val tiltNorthArcMin: Double,
    val tiltEastArcMin: Double,
    val azimuthBiasDeg: Double,
    val keptExistingTilt: Boolean,
    val deltaIeArcMin: Double,
    val note: String
)

data class TwoBodyAlignSolution(
    val indexErrorArcMin: Double,
    val tiltNorthArcMin: Double,
    val tiltEastArcMin: Double,
    val azimuthBiasDeg: Double,
    val keptExistingTilt: Boolean,
    val solvedChordTilt: Boolean,
    val residualSpreadArcMin: Double,
    val pairCheck: StarPairSeparationCheck,
    val note: String
)

