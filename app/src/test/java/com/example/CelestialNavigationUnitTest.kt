package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import com.example.sensors.BackCameraOrientationMath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CelestialNavigationUnitTest {

    @Test
    fun sunEphemerisAtDecemberSolsticeMatchesUsnoAndImcceBounds() {
        // 2026-12-21 12:00:00 UTC (Winter Solstice)
        val epochMs = 1797854400000L
        val sun = AlmanacEngine.bodyById("SUN")
        val usno = AlmanacEngine.computeEphemeris(sun, epochMs, AlmanacStandard.USNO)
        val imcce = AlmanacEngine.computeEphemeris(sun, epochMs, AlmanacStandard.IMCCE)

        // Sun declination at Dec 21 solstice is near -23.44°
        assertEquals(-23.44, usno.decDeg, 0.15)
        assertEquals(usno.decDeg, imcce.decDeg, 1e-6)
        assertTrue("Sun SD should be ~16.2' near perihelion", usno.semiDiameterArcMin in 16.0..16.4)
        assertTrue("GHA must be in [0, 360)", usno.ghaDeg in 0.0..360.0)
    }

    @Test
    fun altitudeCorrectionDiffersSubtlyBetweenUsnoAndImcceDipAndRefraction() {
        val epochMs = 1797854400000L
        val sun = AlmanacEngine.bodyById("SUN")
        val ephemUsno = AlmanacEngine.computeEphemeris(sun, epochMs, AlmanacStandard.USNO)
        val ephemImcce = AlmanacEngine.computeEphemeris(sun, epochMs, AlmanacStandard.IMCCE)

        val corrUsno = AlmanacEngine.correctAltitude(
            sextantAltDeg = 32.5,
            limb = ObservedLimb.LOWER,
            ephemeris = ephemUsno,
            standard = AlmanacStandard.USNO,
            indexErrorArcMin = 1.5,
            heightOfEyeMeters = 4.0,
            artificialHorizon = false
        )
        val corrImcce = AlmanacEngine.correctAltitude(
            sextantAltDeg = 32.5,
            limb = ObservedLimb.LOWER,
            ephemeris = ephemImcce,
            standard = AlmanacStandard.IMCCE,
            indexErrorArcMin = 1.5,
            heightOfEyeMeters = 4.0,
            artificialHorizon = false
        )

        // Both apply positive lower-limb SD (~+16.2'), negative dip (~-3.5'), negative refraction (~-1.5')
        assertTrue(corrUsno.observedAltDeg > 32.5)
        assertTrue(corrImcce.observedAltDeg > 32.5)
        // IMCCE dip coefficient (-1.775) is slightly larger than USNO (-1.76)
        assertTrue(abs(corrImcce.dipArcMin) > abs(corrUsno.dipArcMin))
    }

    @Test
    fun marcqStHilaireTwoBodyFixRecoversExactLatLonFromDistantDr() {
        // Ground truth observer in Brest, France (48.3904° N, 4.4861° W)
        val trueLat = 48.3904
        val trueLon = -4.4861
        val epochMs = 1797254400000L // 2026-12-14 13:20 UTC

        val bodies = listOf("SUN", "POLARIS", "SIRIUS").map { AlmanacEngine.bodyById(it) }
        val sights = bodies.map { body ->
            val ephem = AlmanacEngine.computeEphemeris(body, epochMs, AlmanacStandard.IMCCE)
            val (_, trueHc, trueZn) = CelestialFixSolver.computeHcAndZn(
                latDeg = trueLat,
                lonDeg = trueLon,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg
            )
            SightRecord(
                id = "test_${body.id}",
                userId = "navigator_1",
                bodyId = body.id,
                bodyName = body.frenchName,
                limb = "CENTER",
                almanacStandard = "IMCCE",
                observedAtEpochMs = epochMs,
                sextantAltDeg = trueHc,
                observedAltDeg = trueHc,
                azimuthDeg = trueZn,
                phoneLat = trueLat,
                phoneLon = trueLon,
                phoneLocationAvailable = true,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg,
                includedInFix = true
            )
        }

        // Start from a DR position ~250 nm away (45.0° N, 1.0° W)
        val fix = CelestialFixSolver.solveFix(sights, drLatDeg = 45.0, drLonDeg = -1.0)
        assertNotNull(fix)
        assertTrue("Fix must converge", fix!!.converged)
        assertEquals("Recovered Latitude", trueLat, fix.latitudeDeg, 0.01)
        assertEquals("Recovered Longitude", trueLon, fix.longitudeDeg, 0.01)
        assertTrue("RMS residual should be < 0.2 nm", fix.rmsResidualNm < 0.2)
    }

    @Test
    fun backCameraRotationMatrixMatchesTrueNorthEastAndUpwardPitch() {
        // 1. Portrait upright, back camera (-Z) facing Magnetic North horizontally:
        // +X = East (1,0,0), +Y = Up (0,0,1), +Z = South (0,-1,0)
        val northHorizon = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        val northPose = BackCameraOrientationMath.extractFromRotationMatrix(northHorizon, 0.0)
        assertEquals("Facing North horizon alt should be 0°", 0.0, northPose.altitudeDeg, 0.01)
        assertEquals("Facing North azimuth should be 0° (not 180°)", 0.0, northPose.azimuthDeg, 0.01)
        assertEquals("Level phone roll should be 0°", 0.0, northPose.rollDeg, 0.01)

        // 2. Portrait upright, back camera (-Z) facing Magnetic East horizontally:
        // +X = South (0,-1,0), +Y = Up (0,0,1), +Z = West (-1,0,0)
        val eastHorizon = floatArrayOf(
            0f, 0f, -1f,
            -1f, 0f, 0f,
            0f, 1f, 0f
        )
        val eastPose = BackCameraOrientationMath.extractFromRotationMatrix(eastHorizon, 12.5)
        assertEquals("Facing East + 12.5° decl should be 102.5°", 102.5, eastPose.azimuthDeg, 0.01)
        assertEquals("Horizon alt should be 0°", 0.0, eastPose.altitudeDeg, 0.01)

        // 3. Back camera (-Z) facing North pitched UP +30° toward sky:
        // -Z = (0, cos30, sin30) => +Z = (0, -cos30, -sin30); +Y = (0, -sin30, cos30); +X = (1,0,0)
        val c30 = cos(30.0 * PI / 180.0).toFloat()
        val s30 = sin(30.0 * PI / 180.0).toFloat()
        val pitchedUp30 = floatArrayOf(
            1f, 0f, 0f,
            0f, -s30, -c30,
            0f, c30, -s30
        )
        val upPose = BackCameraOrientationMath.extractFromRotationMatrix(pitchedUp30, 0.0)
        assertEquals("Pitching back camera up 30° must give +30°", 30.0, upPose.altitudeDeg, 0.01)
        assertEquals("Azimuth stays 0° North", 0.0, upPose.azimuthDeg, 0.01)
    }

    @Test
    fun gravityVectorPitchAndRollHaveCorrectSigns() {
        val g = 9.81
        // Tilting back camera UP +30° tilts front screen (+Z) slightly down => az < 0
        val (altUp, rollZero) = BackCameraOrientationMath.extractPitchAndRollFromGravity(
            ax = 0.0,
            ay = g * cos(30.0 * PI / 180.0),
            az = -g * sin(30.0 * PI / 180.0)
        )
        assertEquals(30.0, altUp, 0.01)
        assertEquals(0.0, rollZero, 0.01)

        // Tilting phone clockwise +15° drops +X edge slightly down => ax < 0
        val (_, rollCw) = BackCameraOrientationMath.extractPitchAndRollFromGravity(
            ax = -g * sin(15.0 * PI / 180.0),
            ay = g * cos(15.0 * PI / 180.0),
            az = 0.0
        )
        assertEquals(15.0, rollCw, 0.01)
    }

    @Test
    fun adaptiveDampeningDropsLagWhenPanningAndLocksWhenSteady() {
        val (slewTau, isSlewing) = BackCameraOrientationMath.computeAdaptiveTauSec(
            userTauSec = 2.0,
            angularSpeedDegPerSec = 18.0,
            trackingErrorDeg = 4.0
        )
        assertTrue("Fast pan should enter slewing mode", isSlewing)
        assertEquals(0.08, slewTau, 0.01)

        val (lockTau, slewingWhenStill) = BackCameraOrientationMath.computeAdaptiveTauSec(
            userTauSec = 2.0,
            angularSpeedDegPerSec = 0.6,
            trackingErrorDeg = 0.2
        )
        assertFalse("Steady hold should lock damping", slewingWhenStill)
        assertEquals(2.0, lockTau, 0.01)
    }

    @Test
    fun moonAndSunUpperLowerLimbCalibrationRecoversExactHardwareIndexError() {
        val epochMs = 1797854400000L
        val trueHcDeg = 40.0
        val hardwareBiasArcMin = -30.0 // Phone reads 30' too low => true IE must be +30.0'

        for (bodyId in listOf("MOON", "SUN")) {
            val body = AlmanacEngine.bodyById(bodyId)
            val ephem = AlmanacEngine.computeEphemeris(body, epochMs, AlmanacStandard.USNO)
            val apparentCenterDeg = AlmanacEngine.apparentSkyAltitudeDeg(
                hcDeg = trueHcDeg,
                ephemeris = ephem,
                standard = AlmanacStandard.USNO
            )
            val sdDeg = ephem.semiDiameterArcMin / 60.0

            val limbScenarios = listOf(
                ObservedLimb.LOWER to (apparentCenterDeg - sdDeg),
                ObservedLimb.UPPER to (apparentCenterDeg + sdDeg),
                ObservedLimb.CENTER to apparentCenterDeg
            )

            for ((limb, trueOpticalLimbAltDeg) in limbScenarios) {
                val measuredRawHsDeg = trueOpticalLimbAltDeg + hardwareBiasArcMin / 60.0
                val solvedIeArcMin = AlmanacEngine.solveIndexErrorForKnownTarget(
                    measuredHsDeg = measuredRawHsDeg,
                    trueHcDeg = trueHcDeg,
                    limb = limb,
                    ephemeris = ephem,
                    standard = AlmanacStandard.USNO,
                    heightOfEyeMeters = 2.0,
                    artificialHorizon = true
                )
                assertEquals(
                    "$bodyId ($limb) must recover exact +30.0' Index Error",
                    -hardwareBiasArcMin,
                    solvedIeArcMin,
                    0.15
                )

                val verified = AlmanacEngine.correctAltitude(
                    sextantAltDeg = measuredRawHsDeg,
                    limb = limb,
                    ephemeris = ephem,
                    standard = AlmanacStandard.USNO,
                    indexErrorArcMin = solvedIeArcMin,
                    heightOfEyeMeters = 2.0,
                    artificialHorizon = true
                )
                assertEquals(
                    "$bodyId ($limb) calibrated Ho must match true Hc",
                    trueHcDeg,
                    verified.observedAltDeg,
                    0.005
                )
            }
        }
    }

    @Test
    fun cameraVerticalFovComputesRealisticPortraitAndCroppedAngles() {
        // Typical 4:3 phone sensor (6.4mm x 4.8mm), 4.8mm focal length, 90° portrait mount
        val tallPhoneFov = BackCameraOrientationMath.computeVerticalFovDeg(
            sensorWidthMm = 6.4f,
            sensorHeightMm = 4.8f,
            focalLengthMm = 4.8f,
            sensorOrientationDeg = 90,
            viewWidthPx = 1080f,
            viewHeightPx = 1920f
        )
        assertEquals(67.38, tallPhoneFov, 0.2)

        val squareCropFov = BackCameraOrientationMath.computeVerticalFovDeg(
            sensorWidthMm = 6.4f,
            sensorHeightMm = 4.8f,
            focalLengthMm = 4.8f,
            sensorOrientationDeg = 90,
            viewWidthPx = 1000f,
            viewHeightPx = 1000f
        )
        assertEquals(53.13, squareCropFov, 0.2)
    }
}
