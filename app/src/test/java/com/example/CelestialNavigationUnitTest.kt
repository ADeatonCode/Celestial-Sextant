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

        // Sun declination on 2026-12-21 12:00 UTC (~8.8h before solstice peak at -23° 26.2')
        assertEquals(-23.435, usno.decDeg, 0.005)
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
            val sdDeg = if (bodyId == "MOON") {
                AlmanacEngine.computeMoonSemiDiameterDeg(
                    hpDeg = ephem.horizontalParallaxArcMin / 60.0,
                    apparentAltDeg = apparentCenterDeg
                )
            } else {
                ephem.semiDiameterArcMin / 60.0
            }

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
                    "$bodyId ($limb) must recover +30.0' Index Error",
                    -hardwareBiasArcMin,
                    solvedIeArcMin,
                    0.25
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

    @Test
    fun farleyStationarySixSightFixMatchesTeacupEquationsAndRecoversExactPosition() {
        val trueLat = 34.4208
        val trueLon = -119.6982
        val epochMs = 1797296400000L // 2026-12-15 01:00:00 UTC

        val bodyIds = listOf("POLARIS", "SIRIUS", "RIGEL", "CAPELLA", "VEGA", "ALDEBARAN")
        val sights = bodyIds.mapIndexed { idx, id ->
            val body = AlmanacEngine.bodyById(id)
            val ephem = AlmanacEngine.computeEphemeris(body, epochMs, AlmanacStandard.USNO)
            val (_, trueHc, trueZn) = CelestialFixSolver.computeHcAndZn(
                latDeg = trueLat,
                lonDeg = trueLon,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg
            )
            SightRecord(
                id = "stat_$idx",
                userId = "nav_1",
                fixId = "fix_stationary",
                bodyId = body.id,
                bodyName = body.displayName(AlmanacStandard.USNO),
                limb = "CENTER",
                almanacStandard = "USNO",
                observedAtEpochMs = epochMs,
                sextantAltDeg = trueHc,
                observedAltDeg = trueHc,
                azimuthDeg = trueZn,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg,
                includedInFix = true
            )
        }

        // Assumed position ~12 nm away from true position (< 20 nm Farley rule)
        val fix = CelestialFixSolver.solveFix(
            sights = sights,
            drLatDeg = trueLat - 0.15,
            drLonDeg = trueLon + 0.15,
            runningFix = false
        )
        assertNotNull(fix)
        val ws = fix!!.farleyWorksheet
        assertNotNull(ws)
        assertTrue("Stationary 6-sight fix must converge", fix.converged)
        assertEquals(6, ws!!.sightCountN)
        // Trigonometric identity: A + C = Σ(cos² + sin²) = N = 6.0
        assertEquals(6.0, ws.sumA + ws.sumC, 1e-6)
        assertTrue("Determinant G must be positive", ws.detG > 0.1)
        assertTrue("Initial dist should be < 20 nm", ws.firstStepDistNm < 20.0)
        assertEquals(trueLat, fix.latitudeDeg, 0.002)
        assertEquals(trueLon, fix.longitudeDeg, 0.002)
        assertTrue("RMS residual should be < 0.05 nm", fix.rmsResidualNm < 0.05)
    }

    @Test
    fun farleyRunningSixSightFixAdvancesLopsAlongCourseAndRecoversFinalPosition() {
        // Vessel sails at 8.0 knots on True Course TC = 060° for 2.0 hours (16.0 nm total run)
        // Taking 6 sights spaced 24 minutes apart (0..120 min)
        val startLat = 28.0000
        val startLon = -140.0000
        val speedKnots = 8.0
        val trueCourseDeg = 60.0
        val tcRad = trueCourseDeg * PI / 180.0
        val startEpochMs = 1797292800000L // 2026-12-15 00:00:00 UTC

        val bodyIds = listOf("POLARIS", "SIRIUS", "RIGEL", "CAPELLA", "PROCYON", "ALDEBARAN")
        val stepMinutes = 24L
        val totalHours = (stepMinutes * (bodyIds.size - 1)) / 60.0 // 2.0 hours

        val cosMidLat = cos((startLat + (speedKnots * totalHours * cos(tcRad) / 120.0)) * PI / 180.0)

        fun vesselPositionAtHours(elapsedHours: Double): Pair<Double, Double> {
            val runNm = speedKnots * elapsedHours
            val lat = startLat + (runNm * cos(tcRad)) / 60.0
            val lon = startLon + (runNm * sin(tcRad)) / (60.0 * cosMidLat)
            return lat to lon
        }

        val (finalTrueLat, finalTrueLon) = vesselPositionAtHours(totalHours)

        val sights = bodyIds.mapIndexed { idx, id ->
            val elapsedMin = idx * stepMinutes
            val elapsedHours = elapsedMin / 60.0
            val obsEpochMs = startEpochMs + elapsedMin * 60_000L
            val (latAtSight, lonAtSight) = vesselPositionAtHours(elapsedHours)

            val body = AlmanacEngine.bodyById(id)
            val ephem = AlmanacEngine.computeEphemeris(body, obsEpochMs, AlmanacStandard.USNO)
            val (_, trueHc, trueZn) = CelestialFixSolver.computeHcAndZn(
                latDeg = latAtSight,
                lonDeg = lonAtSight,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg
            )
            SightRecord(
                id = "run_$idx",
                userId = "nav_1",
                fixId = "fix_running",
                bodyId = body.id,
                bodyName = body.displayName(AlmanacStandard.USNO),
                limb = "CENTER",
                almanacStandard = "USNO",
                observedAtEpochMs = obsEpochMs,
                sextantAltDeg = trueHc,
                observedAltDeg = trueHc,
                azimuthDeg = trueZn,
                ghaDeg = ephem.ghaDeg,
                decDeg = ephem.decDeg,
                includedInFix = true
            )
        }

        // Start Farley solver from an Assumed Position ~15 nm off the final position
        val fix = CelestialFixSolver.solveFix(
            sights = sights,
            drLatDeg = startLat,
            drLonDeg = startLon,
            runningFix = true,
            speedKnots = speedKnots,
            trueCourseDeg = trueCourseDeg
        )
        assertNotNull(fix)
        assertTrue("Running fix must converge", fix!!.converged)
        assertTrue("Must flag isRunningFix = true", fix.isRunningFix)

        val ws = fix.farleyWorksheet!!
        assertEquals(6, ws.sightCountN)
        assertEquals(6.0, ws.sumA + ws.sumC, 1e-6)
        // Earliest sight should have Roffset = 8 kt * 2.0 hr = 16.0 nm; latest sight Roffset = 0.0 nm
        assertEquals(16.0, fix.reductionsAtFix.first().runningOffsetNm, 0.01)
        assertEquals(0.0, fix.reductionsAtFix.last().runningOffsetNm, 0.01)

        // Recovered position at T_fix must match true final position within < 0.05 nm (~0.0008°)
        val errorNm = CelestialFixSolver.computeFarleyDistNm(
            finalTrueLat,
            finalTrueLon,
            fix.latitudeDeg,
            fix.longitudeDeg
        )
        assertTrue("Farley running fix error ($errorNm nm) must be < 0.05 nm", errorNm < 0.05)
        assertTrue("Advanced LOP RMS residual (${fix.rmsResidualNm} nm) must be < 0.05 nm", fix.rmsResidualNm < 0.05)
    }

    @Test
    fun official64BodyCatalogCoversAll57NavigationalStarsPolarisPlanetsSunAndMoon() {
        val catalog = AlmanacEngine.catalog
        assertEquals("Must contain 64 total bodies (Sun, Moon, 4 planets, Polaris, 57 stars)", 64, catalog.size)
        assertEquals("All body IDs must be unique", 64, catalog.map { it.id }.toSet().size)

        val numberedStars = catalog.mapNotNull { it.almanacNumber }.sorted()
        assertEquals("Must include official Nautical Almanac stars #1..#57", (1..57).toList(), numberedStars)
        assertEquals("Alpheratz must be star #1", "ALPHERATZ", catalog.first { it.almanacNumber == 1 }.id)
        assertEquals("Markab must be star #57", "MARKAB", catalog.first { it.almanacNumber == 57 }.id)

        // Verify valid ephemeris computation for every single one of the 64 bodies in Dec 2026
        val epochMs = 1797292800000L // 2026-12-15 00:00:00 UTC
        for (body in catalog) {
            val ep = AlmanacEngine.computeEphemeris(body, epochMs, AlmanacStandard.USNO)
            assertTrue("${body.id} GHA must be in [0, 360)", ep.ghaDeg in 0.0..360.0)
            assertTrue("${body.id} Dec must be in [-90, 90]", ep.decDeg in -90.0..90.0)
            if (body.almanacNumber != null || body.id == "POLARIS") {
                assertNotNull("${body.id} must compute SHA", ep.shaDeg)
                assertTrue("${body.id} SHA must be in [0, 360)", ep.shaDeg!! in 0.0..360.0)
            }
        }

        // Spot-check 2026 precessed USNO Nautical Almanac positions
        val polaris = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("POLARIS"), epochMs, AlmanacStandard.USNO)
        assertEquals("Polaris 2026 Dec (~89° 22' N)", 89.37, polaris.decDeg, 0.05)

        val alpheratz = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("ALPHERATZ"), epochMs, AlmanacStandard.USNO)
        assertEquals("Alpheratz 2026 SHA (~357.6°)", 357.6, alpheratz.shaDeg!!, 0.3)

        val sirius = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SIRIUS"), epochMs, AlmanacStandard.USNO)
        assertEquals("Sirius 2026 SHA (~258.4°)", 258.4, sirius.shaDeg!!, 0.3)
    }

    @Test
    fun sightReductionRefinementsMatchExactRoFPAMoonSdAndElevationEquations() {
        val epochMs = 1797854400000L // 2026-12-21 12:00 UTC
        val moon = AlmanacEngine.bodyById("MOON")
        val ephem = AlmanacEngine.computeEphemeris(moon, epochMs, AlmanacStandard.USNO)

        val haDeg = 30.0
        val latDeg = 45.0
        val tempC = 15.0
        val seaLevelMb = 1015.0
        val elevMeters = 2000.0

        // 1. Standard refraction Ro = -0.0167 / tan(Ha + 7.31 / (Ha + 4.4))
        val expectedRoDeg = -0.0167 / kotlin.math.tan((haDeg + 7.31 / (haDeg + 4.4)) * PI / 180.0)
        val actualRoDeg = AlmanacEngine.computeStandardRefractionRoDeg(haDeg)
        assertTrue("Ro must always be negative", actualRoDeg < 0.0)
        assertEquals(expectedRoDeg, actualRoDeg, 1e-9)

        // 2. Atmospheric factor f with Observer Elevation above sea level
        val fSeaLevel = AlmanacEngine.computeAtmosphericFactorF(seaLevelMb, tempC, observerElevationMeters = 0.0)
        assertEquals(0.28 * seaLevelMb / (tempC + 273.0), fSeaLevel, 1e-9)

        val localP = AlmanacEngine.effectiveStationPressureMb(seaLevelMb, elevMeters)
        assertTrue("Station pressure at 2000m must be lower than sea level", localP < seaLevelMb * 0.85)
        val fHighElev = AlmanacEngine.computeAtmosphericFactorF(seaLevelMb, tempC, observerElevationMeters = elevMeters)
        assertEquals(0.28 * localP / (tempC + 273.0), fHighElev, 1e-9)
        assertTrue("Factor f must decrease with observer elevation", fHighElev < fSeaLevel)

        // 3. Final refraction R = Ro * f (always negative, smaller magnitude at high elevation)
        val rSea = AlmanacEngine.computeRefractionDeg(haDeg, tempC, seaLevelMb, observerElevationMeters = 0.0)
        val rHigh = AlmanacEngine.computeRefractionDeg(haDeg, tempC, seaLevelMb, observerElevationMeters = elevMeters)
        assertTrue("R must always be negative", rSea < 0.0 && rHigh < 0.0)
        assertEquals(expectedRoDeg * fHighElev, rHigh, 1e-9)
        assertTrue("Refraction magnitude must be smaller at 2000m elevation", abs(rHigh) < abs(rSea))

        // 4. Parallax-in-altitude PA = HP * cos(Ha) * (1 - sin^2(Lat) / 298.25)
        val hpDeg = ephem.horizontalParallaxArcMin / 60.0
        val sinLat = sin(latDeg * PI / 180.0)
        val expectedPaDeg = hpDeg * cos(haDeg * PI / 180.0) * (1.0 - (sinLat * sinLat) / 298.25)
        val actualPaDeg = AlmanacEngine.computeParallaxInAltitudeDeg(hpDeg, haDeg, latDeg)
        assertEquals(expectedPaDeg, actualPaDeg, 1e-9)

        val paEquator = AlmanacEngine.computeParallaxInAltitudeDeg(hpDeg, haDeg, 0.0)
        val paPole = AlmanacEngine.computeParallaxInAltitudeDeg(hpDeg, haDeg, 90.0)
        assertTrue("Oblate Earth PA must be slightly smaller at pole than equator", paPole < paEquator)

        // 5. Moon SD from HP with altitude augmentation: SD = 0.2724 * HP * (1 + sin(Ha) / 230)
        val expectedMoonSdDeg = 0.2724 * hpDeg * (1.0 + sin(haDeg * PI / 180.0) / 230.0)
        val actualMoonSdDeg = AlmanacEngine.computeMoonSemiDiameterDeg(hpDeg, haDeg)
        assertEquals(expectedMoonSdDeg, actualMoonSdDeg, 1e-9)
        assertTrue(
            "Augmented Moon SD at 30° must exceed horizontal SD at 0°",
            actualMoonSdDeg > AlmanacEngine.computeMoonSemiDiameterDeg(hpDeg, 0.0)
        )

        // 6. Full Ho = Ha + R + PA + SD * sign_limb even when Almanac SD is omitted (0.0)
        val ephemWithoutSd = ephem.copy(semiDiameterArcMin = 0.0)
        val lower = AlmanacEngine.correctAltitude(
            sextantAltDeg = haDeg,
            limb = ObservedLimb.LOWER,
            ephemeris = ephemWithoutSd,
            standard = AlmanacStandard.USNO,
            indexErrorArcMin = 0.0,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = tempC,
            pressureHpa = seaLevelMb,
            observerLatDeg = latDeg,
            observerElevationMeters = elevMeters
        )
        val upper = AlmanacEngine.correctAltitude(
            sextantAltDeg = haDeg,
            limb = ObservedLimb.UPPER,
            ephemeris = ephemWithoutSd,
            standard = AlmanacStandard.USNO,
            indexErrorArcMin = 0.0,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            temperatureCelsius = tempC,
            pressureHpa = seaLevelMb,
            observerLatDeg = latDeg,
            observerElevationMeters = elevMeters
        )

        val expectedHoLower = haDeg + rHigh + expectedPaDeg + expectedMoonSdDeg
        val expectedHoUpper = haDeg + rHigh + expectedPaDeg - expectedMoonSdDeg
        assertEquals(expectedHoLower, lower.observedAltDeg, 1e-7)
        assertEquals(expectedHoUpper, upper.observedAltDeg, 1e-7)
        assertEquals(expectedRoDeg * 60.0, lower.standardRefractionRoArcMin, 1e-6)
        assertEquals(fHighElev, lower.atmosphericFactorF, 1e-7)
        assertEquals(elevMeters, lower.observerElevationMeters, 1e-6)
        assertEquals(expectedMoonSdDeg * 60.0, lower.semiDiameterArcMin, 1e-6)
        assertEquals(-expectedMoonSdDeg * 60.0, upper.semiDiameterArcMin, 1e-6)
    }

    @Test
    fun july2001NauticalAlmanacAndFourSightFixMatchWorkedExample() {
        fun dm(deg: Int, min: Double): Double = deg + min / 60.0
        val drLat = 44.025
        val drLon = -67.850

        val sunEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("SUN"),
            java.time.Instant.parse("2001-07-15T14:15:37Z").toEpochMilli(),
            AlmanacStandard.USNO
        )
        val moonEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("MOON"),
            java.time.Instant.parse("2001-07-15T14:20:21Z").toEpochMilli(),
            AlmanacStandard.USNO
        )
        val denebEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("DENEB"),
            java.time.Instant.parse("2001-07-15T08:31:24Z").toEpochMilli(),
            AlmanacStandard.USNO
        )
        val marsEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("MARS"),
            java.time.Instant.parse("2001-07-16T01:11:24Z").toEpochMilli(),
            AlmanacStandard.USNO
        )

        println("SUN  2001-07-15 14:15:37 -> GHA=${AlmanacEngine.formatDegMin(sunEp.ghaDeg)} Dec=${AlmanacEngine.formatDec(sunEp.decDeg)}")
        println("MOON 2001-07-15 14:20:21 -> GHA=${AlmanacEngine.formatDegMin(moonEp.ghaDeg)} Dec=${AlmanacEngine.formatDec(moonEp.decDeg)} HP=${String.format(java.util.Locale.US, "%.2f'", moonEp.horizontalParallaxArcMin)}")
        println("DENEB 2001-07-15 08:31:24 -> GHA=${AlmanacEngine.formatDegMin(denebEp.ghaDeg)} SHA=${AlmanacEngine.formatDegMin(denebEp.shaDeg!!)} Dec=${AlmanacEngine.formatDec(denebEp.decDeg)}")
        println("MARS 2001-07-16 01:11:24 -> GHA=${AlmanacEngine.formatDegMin(marsEp.ghaDeg)} Dec=${AlmanacEngine.formatDec(marsEp.decDeg)}")

        // Verify against official 2001 Nautical Almanac values:
        // Sun: GHA 32° 24.9', Dec +21° 27.2'
        assertEquals("Sun GHA 2001-07-15 14:15:37", dm(32, 24.9), sunEp.ghaDeg, 0.02)
        assertEquals("Sun Dec 2001-07-15 14:15:37", dm(21, 27.2), sunEp.decDeg, 0.02)
        // Moon: GHA 105° 19.2', Dec +12° 13.2', HP 56.8'
        assertEquals("Moon GHA 2001-07-15 14:20:21", dm(105, 19.2), moonEp.ghaDeg, 0.02)
        assertEquals("Moon Dec 2001-07-15 14:20:21", dm(12, 13.2), moonEp.decDeg, 0.02)
        assertEquals("Moon HP 2001-07-15 14:20:21", 56.8, moonEp.horizontalParallaxArcMin, 0.15)
        // Deneb: GHA 110° 44.2', SHA 49° 37.5', Dec +45° 17.1'
        assertEquals("Deneb GHA 2001-07-15 08:31:24", dm(110, 44.2), denebEp.ghaDeg, 0.02)
        assertEquals("Deneb Dec 2001-07-15 08:31:24", dm(45, 17.1), denebEp.decDeg, 0.02)
        // Mars: GHA 58° 22.1', Dec -26° 50.5'
        assertEquals("Mars GHA 2001-07-16 01:11:24", dm(58, 22.1), marsEp.ghaDeg, 0.08)
        assertEquals("Mars Dec 2001-07-16 01:11:24", -dm(26, 50.5), marsEp.decDeg, 0.03)

        // Verify worked-example sights directly from Ha (Artificial Horizon / calibrated phone: IC = 0', Dip = 0', Ha = Hs)
        val sunCorr = AlmanacEngine.correctAltitude(dm(52, 53.2), ObservedLimb.LOWER, sunEp, AlmanacStandard.USNO, 0.0, 0.0, true, 10.0, 1010.0, drLat, 0.0)
        val moonCorr = AlmanacEngine.correctAltitude(dm(44, 23.0), ObservedLimb.UPPER, moonEp, AlmanacStandard.USNO, 0.0, 0.0, true, 10.0, 1010.0, drLat, 0.0)
        val denebCorr = AlmanacEngine.correctAltitude(dm(59, 48.7), ObservedLimb.CENTER, denebEp, AlmanacStandard.USNO, 0.0, 0.0, true, 10.0, 1010.0, drLat, 0.0)
        val marsCorr = AlmanacEngine.correctAltitude(dm(18, 40.9), ObservedLimb.CENTER, marsEp, AlmanacStandard.USNO, 0.0, 0.0, true, 10.0, 1010.0, drLat, 0.0)

        val (_, sunHc, sunZn) = CelestialFixSolver.computeHcAndZn(drLat, drLon, sunEp.ghaDeg, sunEp.decDeg)
        val (_, moonHc, moonZn) = CelestialFixSolver.computeHcAndZn(drLat, drLon, moonEp.ghaDeg, moonEp.decDeg)
        val (_, denebHc, denebZn) = CelestialFixSolver.computeHcAndZn(drLat, drLon, denebEp.ghaDeg, denebEp.decDeg)
        val (_, marsHc, marsZn) = CelestialFixSolver.computeHcAndZn(drLat, drLon, marsEp.ghaDeg, marsEp.decDeg)

        val sunOff = (sunCorr.observedAltDeg - sunHc) * 60.0
        val moonOff = (moonCorr.observedAltDeg - moonHc) * 60.0
        val denebOff = (denebCorr.observedAltDeg - denebHc) * 60.0
        val marsOff = (marsCorr.observedAltDeg - marsHc) * 60.0

        println("WORKED EXAMPLE FROM Ha (AH: IC=0, Dip=0):")
        println(String.format(java.util.Locale.US, "  SUN   LL: Zn=%05.1f° Off=%+.2f nm (Ha=%s R=%+.2f' PA=%+.2f' SD=%+.2f' Ho=%s Hc=%s)", sunZn, sunOff, AlmanacEngine.formatDegMin(sunCorr.apparentAltDeg), sunCorr.refractionArcMin, sunCorr.parallaxArcMin, sunCorr.semiDiameterArcMin, AlmanacEngine.formatDegMin(sunCorr.observedAltDeg), AlmanacEngine.formatDegMin(sunHc)))
        println(String.format(java.util.Locale.US, "  MOON  UL: Zn=%05.1f° Off=%+.2f nm (Ha=%s R=%+.2f' PA=%+.2f' SD=%+.2f' Ho=%s Hc=%s)", moonZn, moonOff, AlmanacEngine.formatDegMin(moonCorr.apparentAltDeg), moonCorr.refractionArcMin, moonCorr.parallaxArcMin, moonCorr.semiDiameterArcMin, AlmanacEngine.formatDegMin(moonCorr.observedAltDeg), AlmanacEngine.formatDegMin(moonHc)))
        println(String.format(java.util.Locale.US, "  DENEB   : Zn=%05.1f° Off=%+.2f nm (Ha=%s R=%+.2f' PA=%+.2f' SD=%+.2f' Ho=%s Hc=%s)", denebZn, denebOff, AlmanacEngine.formatDegMin(denebCorr.apparentAltDeg), denebCorr.refractionArcMin, denebCorr.parallaxArcMin, denebCorr.semiDiameterArcMin, AlmanacEngine.formatDegMin(denebCorr.observedAltDeg), AlmanacEngine.formatDegMin(denebHc)))
        println(String.format(java.util.Locale.US, "  MARS    : Zn=%05.1f° Off=%+.2f nm (Ha=%s R=%+.2f' PA=%+.2f' SD=%+.2f' Ho=%s Hc=%s)", marsZn, marsOff, AlmanacEngine.formatDegMin(marsCorr.apparentAltDeg), marsCorr.refractionArcMin, marsCorr.parallaxArcMin, marsCorr.semiDiameterArcMin, AlmanacEngine.formatDegMin(marsCorr.observedAltDeg), AlmanacEngine.formatDegMin(marsHc)))

        val records = listOf(
            SightRecord(id = "1", userId = "u", bodyId = "SUN", bodyName = "Sun", observedAltDeg = sunCorr.observedAltDeg, ghaDeg = sunEp.ghaDeg, decDeg = sunEp.decDeg, includedInFix = true),
            SightRecord(id = "2", userId = "u", bodyId = "MOON", bodyName = "Moon", observedAltDeg = moonCorr.observedAltDeg, ghaDeg = moonEp.ghaDeg, decDeg = moonEp.decDeg, includedInFix = true),
            SightRecord(id = "3", userId = "u", bodyId = "DENEB", bodyName = "Deneb", observedAltDeg = denebCorr.observedAltDeg, ghaDeg = denebEp.ghaDeg, decDeg = denebEp.decDeg, includedInFix = true),
            SightRecord(id = "4", userId = "u", bodyId = "MARS", bodyName = "Mars", observedAltDeg = marsCorr.observedAltDeg, ghaDeg = marsEp.ghaDeg, decDeg = marsEp.decDeg, includedInFix = true)
        )
        val fix = CelestialFixSolver.solveFix(records, drLat, drLon)!!
        val dLatNm = (fix.latitudeDeg - drLat) * 60.0
        val dLonNm = (fix.longitudeDeg - drLon) * 60.0 * cos(drLat * PI / 180.0)
        val bearingFromAp = AlmanacEngine.normalizeDegrees(kotlin.math.atan2(dLonNm, dLatNm) * 180.0 / PI)
        println(
            String.format(
                java.util.Locale.US,
                "FIX: Lat=%.4f°, Lon=%.4f°, dist=%.2f nm @ %05.1f°, RMS=%.2f nm",
                fix.latitudeDeg, fix.longitudeDeg, fix.farleyWorksheet!!.firstStepDistNm, bearingFromAp, fix.rmsResidualNm
            )
        )

        assertEquals("Sun Zn", 116.1, sunZn, 0.2)
        assertEquals("Moon Zn", 236.9, moonZn, 0.2)
        assertEquals("Deneb Zn", 287.7, denebZn, 0.2)
        assertEquals("Mars Zn", 171.1, marsZn, 0.2)
        assertEquals("Sun offset", 3.9, sunOff, 0.3)
        assertEquals("Moon offset", -2.0, moonOff, 0.3)
        assertEquals("Deneb offset", -1.6, denebOff, 0.3)
        assertEquals("Mars offset", 1.8, marsOff, 0.8)
    }

    @Test
    fun dec2026JupiterAndAlphardEphemerisMatchSkyPositions() {
        val epochMs = java.time.Instant.parse("2026-12-19T22:00:00Z").toEpochMilli()
        val jupiterEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("JUPITER"),
            epochMs,
            AlmanacStandard.USNO
        )
        val alphardEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("ALPHARD"),
            epochMs,
            AlmanacStandard.USNO
        )

        // On Dec 19, 2026, Jupiter is in Leo: RA ~09h 57m (149.2°), Dec ~+13.4°
        val jupiterRaDeg = AlmanacEngine.normalizeDegrees(jupiterEp.ghaAriesDeg - jupiterEp.ghaDeg)
        val jupiterRaHours = jupiterRaDeg / 15.0
        assertEquals("Jupiter RA on Dec 19, 2026 (~9.95h)", 9.95, jupiterRaHours, 0.15)
        assertEquals("Jupiter Dec on Dec 19, 2026 (~+13.4°)", 13.4, jupiterEp.decDeg, 0.3)

        // Alphard sits south of Jupiter near Dec -8.7°
        assertEquals("Alphard Dec on Dec 19, 2026 (~-8.7°)", -8.7, alphardEp.decDeg, 0.2)
    }

    @Test
    fun opticalCentroidTrackingAndRollCompensationRecoverTrueHa() {
        val pxPerDeg = 20.0
        val rollDeg = 30.0
        val rollRad = (-rollDeg) * PI / 180.0
        val sensorAlt = 42.0

        // Simulate a star truly at +3.5° above center (dAlt = +3.5°, dAz = 0°), viewed with 30° clockwise roll
        val rawDx = 0.0
        val rawDy = -3.5 * pxPerDeg
        val screenDx = (rawDx * cos(rollRad) - rawDy * sin(rollRad)).toFloat()
        val screenDy = (rawDx * sin(rollRad) + rawDy * cos(rollRad)).toFloat()

        val offset = com.example.sensors.OpticalOffsetMath.computeAngularOffset(
            dxPx = screenDx,
            dyPx = screenDy,
            pxPerDeg = pxPerDeg,
            rollDeg = rollDeg,
            sensorAltDeg = sensorAlt
        )
        assertEquals("Recovered deltaAlt must match +3.5°", 3.5, offset.deltaAltDeg, 1e-3)
        assertEquals("Recovered deltaAz must stay ~0°", 0.0, offset.deltaAzDeg, 1e-3)
        assertEquals("Compensated Ha must recover 45.5°", 45.5, sensorAlt + offset.deltaAltDeg, 1e-3)

        // Round-trip viewport <-> rotated camera image mapping (90° portrait mount)
        val (vx, vy) = com.example.sensors.OpticalOffsetMath.mapImageToViewport(
            imgX = 200f,
            imgY = 140f,
            imgWidth = 640,
            imgHeight = 480,
            rotationDeg = 90,
            viewWidth = 1080f,
            viewHeight = 1920f
        )
        val (rx, ry) = com.example.sensors.OpticalOffsetMath.mapViewportToImage(
            vx = vx,
            vy = vy,
            imgWidth = 640,
            imgHeight = 480,
            rotationDeg = 90,
            viewWidth = 1080f,
            viewHeight = 1920f
        )
        assertEquals(200f, rx, 0.5f)
        assertEquals(140f, ry, 0.5f)

        // Detect bright star (Jupiter-like) against moderate light-pollution background (~40 luma)
        val w = 120
        val h = 120
        val frame = ByteArray(w * h) { 40 }
        // Place symmetric bright Gaussian-like star centered at (73.5, 51.0)
        for (y in 47..55) {
            for (x in 69..78) {
                val dx = x - 73.5
                val dy = y - 51.0
                val distSq = dx * dx + dy * dy
                if (distSq <= 12.0) {
                    val v = (40.0 + 200.0 * kotlin.math.exp(-distSq / 3.0)).toInt().coerceIn(0, 255)
                    frame[y * w + x] = v.toByte()
                }
            }
        }
        val det = com.example.sensors.OpticalOffsetMath.detectBrightCentroid(
            luma = frame,
            width = w,
            height = h,
            searchCenterX = 60f,
            searchCenterY = 60f,
            searchRadiusPx = 45f
        )
        assertNotNull("Bright star must be detected", det)
        assertEquals(73.5f, det!!.imgX, 0.2f)
        assertEquals(51.0f, det.imgY, 0.2f)
        assertTrue("Confidence must be high", det.confidence > 0.7f)

        // Blank cloudy/uniform sky must return null (no false lock)
        val blankSky = ByteArray(w * h) { 45 }
        val noLock = com.example.sensors.OpticalOffsetMath.detectBrightCentroid(
            luma = blankSky,
            width = w,
            height = h,
            searchCenterX = 60f,
            searchCenterY = 60f,
            searchRadiusPx = 45f
        )
        assertEquals(null, noLock)
    }

    @Test
    fun manualAlmanacWorksheetMatchesInterceptMethodAndRoundTrips() {
        val sight = SightRecord(
            id = "s1",
            userId = "nav1",
            bodyId = "RIGEL",
            bodyName = "Rigel",
            limb = "CENTER",
            almanacStandard = "USNO",
            observedAtEpochMs = 1797790530000L, // 2026-12-20 18:15:30 UTC
            sextantAltDeg = 42.0 + 15.5 / 60.0,
            observedAltDeg = 42.0 + 14.4 / 60.0,
            azimuthDeg = 212.5,
            phoneLat = 37.7749,
            phoneLon = -122.4194,
            phoneLocationAvailable = true
        )
        val locked = com.example.navigation.ManualAlmanacWorksheet.lockedContextFromSight(
            sight = sight,
            assumedLatDeg = 37.7749,
            assumedLonDeg = -122.4194
        )
        assertEquals(42.0 + 15.5 / 60.0, locked.haDeg, 1e-6)
        assertEquals(42.0 + 14.4 / 60.0, locked.hoDeg, 1e-6)
        assertEquals(212.5, locked.capturedAzDeg, 1e-6)

        // Editable: body identity + star mode (SHA + GHA Aries), South dec near equator (-0° 30.0')
        val input = com.example.navigation.ManualAlmanacInputs(
            bodyId = "RIGEL",
            bodyName = "Rigel",
            limb = ObservedLimb.CENTER,
            useStarSha = true,
            shaDeg = 258,
            shaMin = 40.0,
            ghaAriesDeg = 100,
            ghaAriesMin = 12.5,
            vArcMin = 0.0,
            decIsSouth = true,
            decTableAbsDeg = 0,
            decTableMin = 30.0,
            dArcMin = -0.6
        )
        val (incPair, corrV, corrD) = com.example.navigation.ManualAlmanacWorksheet.computeIncrements(
            bodyId = input.bodyId,
            useStarSha = true,
            utMin = locked.utMin,
            utSec = locked.utSec,
            vArcMin = input.vArcMin,
            dArcMin = input.dArcMin
        )
        val filled = input.copy(
            corrGhaDeg = incPair.first,
            corrGhaMin = incPair.second,
            corrVArcMin = corrV,
            corrDArcMin = corrD
        )
        val res = com.example.navigation.ManualAlmanacWorksheet.calculate(filled, locked)

        // GHA table = 258°40.0' + 100°12.5' = 358°52.5'
        assertEquals(358.0 + 52.5 / 60.0, res.effectiveGhaTableDeg, 1e-4)
        // Dec table must preserve South sign even when abs deg is 0!
        assertEquals(-0.5, res.decTableSignedDeg, 1e-4)
        assertTrue("Dec must stay South and become slightly more South with negative d", res.decTotalDeg < -0.5)

        // Cross-check Hc and Zn against CelestialFixSolver verbatim using locked Ho & Lat/Lon
        val (expectedLha, expectedHc, expectedZn) = CelestialFixSolver.computeHcAndZn(
            latDeg = locked.latDeg,
            lonDeg = locked.lonDeg,
            ghaDeg = res.ghaTotalDeg,
            decDeg = res.decTotalDeg
        )
        assertEquals(expectedLha, res.lhaDeg, 1e-6)
        assertEquals(expectedHc, res.hcDeg, 1e-6)
        assertEquals(expectedZn, res.znDeg, 1e-6)
        assertEquals((locked.hoDeg - expectedHc) * 60.0, res.dOffsetNm, 1e-4)

        // Encode/decode round-trip must stay compact and preserve every Almanac field
        val encoded = com.example.navigation.ManualAlmanacWorksheet.encode(filled)
        assertTrue("Encoded length must fit Firestore <= 600 chars", encoded.length <= 600)
        val decoded = com.example.navigation.ManualAlmanacWorksheet.decode(encoded, sight)
        assertNotNull("Decoded worksheet must not be null", decoded)
        assertEquals("Rigel", decoded!!.bodyName)
        assertEquals(true, decoded.decIsSouth)
        assertEquals(0, decoded.decTableAbsDeg)
        assertEquals(30.0, decoded.decTableMin, 0.05)
        assertEquals(true, decoded.useStarSha)
        assertEquals(258, decoded.shaDeg)
        assertEquals(40.0, decoded.shaMin, 0.05)
    }

    @Test
    fun reassignSightBodyMatchesDirectSightWithoutDoubleApplyingIndexError() {
        val epochMs = java.time.Instant.parse("2026-12-20T04:00:00Z").toEpochMilli()
        val lat = 34.05
        val lon = -118.24
        val ieArcMin = 15.0 // +15' instrument index error

        val bodyIds = listOf("JUPITER", "VENUS", "MARS", "SATURN", "RIGEL", "SIRIUS", "ALPHARD", "DENEB")
        for (id in bodyIds) {
            val ep = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById(id), epochMs, AlmanacStandard.USNO)
            assertTrue("$id GHA finite", ep.ghaDeg.isFinite() && ep.ghaDeg in 0.0..360.0)
            assertTrue("$id Dec finite", ep.decDeg.isFinite() && ep.decDeg in -90.0..90.0)
        }

        // Capture raw reading as if aimed at Jupiter, then reassign to Sirius
        val jupiter = AlmanacEngine.bodyById("JUPITER")
        val sirius = AlmanacEngine.bodyById("SIRIUS")
        val jupEp = AlmanacEngine.computeEphemeris(jupiter, epochMs, AlmanacStandard.USNO)
        val sirEp = AlmanacEngine.computeEphemeris(sirius, epochMs, AlmanacStandard.USNO)
        val (_, sirHc, _) = CelestialFixSolver.computeHcAndZn(lat, lon, sirEp.ghaDeg, sirEp.decDeg)
        val rawMeasuredHs = AlmanacEngine.apparentSkyAltitudeDeg(sirHc, sirEp, AlmanacStandard.USNO, observerLatDeg = lat) - ieArcMin / 60.0

        val initialCorr = AlmanacEngine.correctAltitude(
            sextantAltDeg = rawMeasuredHs,
            limb = ObservedLimb.CENTER,
            ephemeris = jupEp,
            standard = AlmanacStandard.USNO,
            indexErrorArcMin = ieArcMin,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            observerLatDeg = lat
        )
        // Reassign uses saved apparentAltDeg (Ha) with indexErrorArcMin = 0.0
        val reassignedCorr = AlmanacEngine.correctAltitude(
            sextantAltDeg = initialCorr.apparentAltDeg,
            limb = ObservedLimb.CENTER,
            ephemeris = sirEp,
            standard = AlmanacStandard.USNO,
            indexErrorArcMin = 0.0,
            heightOfEyeMeters = 0.0,
            artificialHorizon = true,
            observerLatDeg = lat
        )
        val offsetNm = (reassignedCorr.observedAltDeg - sirHc) * 60.0
        assertEquals("Reassigned sight should recover true Sirius Hc within 0.2 nm", 0.0, offsetNm, 0.2)
    }

    @Test
    fun pinholeOffsetMatchesExactTangentGeometry() {
        val viewH = 1920.0
        val vFovDeg = 66.0
        val zoom = 1.0
        val fPx = (viewH * 0.5) * zoom / kotlin.math.tan(Math.toRadians(vFovDeg * 0.5))
        // Place a star exactly 10° above center on a rolled phone (+30° CW roll)
        val trueAltOffsetDeg = 10.0
        val rollDeg = 30.0
        val unrotDy = -fPx * kotlin.math.tan(Math.toRadians(trueAltOffsetDeg))
        val rollRad = Math.toRadians(rollDeg)
        val dxPx = (unrotDy * kotlin.math.sin(rollRad)).toFloat()
        val dyPx = (unrotDy * kotlin.math.cos(rollRad)).toFloat()

        val offset = com.example.sensors.OpticalOffsetMath.computeAngularOffsetFromPinhole(
            dxPx = dxPx,
            dyPx = dyPx,
            viewHeightPx = viewH,
            verticalFovDeg = vFovDeg,
            zoomRatio = zoom,
            rollDeg = rollDeg,
            sensorAltDeg = 35.0
        )
        assertEquals(trueAltOffsetDeg, offset.deltaAltDeg, 0.01)
        assertEquals(0.0, offset.deltaAzDeg, 0.01)
    }

    @Test
    fun poseHistoryBufferInterpolatesLinearlyAndWrapsAzimuthCleanly() {
        val buffer = com.example.sensors.PoseHistoryBuffer(maxSamples = 8)
        buffer.add(
            1_000_000_000L,
            com.example.sensors.BackCameraPose(altitudeDeg = 40.0, azimuthDeg = 359.0, rollDeg = -2.0)
        )
        buffer.add(
            1_100_000_000L,
            com.example.sensors.BackCameraPose(altitudeDeg = 42.0, azimuthDeg = 1.0, rollDeg = 2.0)
        )

        val mid = buffer.sampleAt(1_050_000_000L)
        assertNotNull(mid)
        assertEquals(41.0, mid!!.altitudeDeg, 1e-6)
        assertEquals(0.0, mid.azimuthDeg, 1e-6)
        assertEquals(0.0, mid.rollDeg, 1e-6)

        val farGap = buffer.sampleAt(10_000_000_000L)
        assertEquals(null, farGap)
    }

    @Test
    fun reduceSightIgnoresStoredMagnetometerAzimuthAndUsesCalculatedZn() {
        val epochMs = java.time.Instant.parse("2026-12-21T04:00:00Z").toEpochMilli()
        val lat = 34.42
        val lon = -119.70
        val jupiterEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("JUPITER"),
            epochMs,
            AlmanacStandard.USNO
        )
        val (_, expectedHc, expectedZn) = CelestialFixSolver.computeHcAndZn(
            latDeg = lat,
            lonDeg = lon,
            ghaDeg = jupiterEp.ghaDeg,
            decDeg = jupiterEp.decDeg
        )
        val noisyMagSight = SightRecord(
            id = "mag_test",
            userId = "u",
            bodyId = "JUPITER",
            bodyName = "Jupiter",
            observedAtEpochMs = epochMs,
            observedAltDeg = expectedHc,
            azimuthDeg = (expectedZn + 137.0) % 360.0,
            ghaDeg = jupiterEp.ghaDeg,
            decDeg = jupiterEp.decDeg,
            includedInFix = true
        )
        val reduction = CelestialFixSolver.reduceSight(noisyMagSight, lat, lon)
        assertEquals(expectedZn, reduction.trueAzimuthDeg, 1e-6)
        assertEquals(0.0, reduction.interceptNm, 1e-6)
    }

    @Test
    fun threeSightAverageHelperCombinesEpochsMeanHsAndSpread() {
        val baseEpoch = 1_797_900_000_000L
        val samples = listOf(
            com.example.ui.PendingSightSample(
                bodyId = "JUPITER",
                limb = ObservedLimb.CENTER,
                epochMs = baseEpoch,
                rawHsDeg = 40.00,
                jitterArcMin = 1.2,
                usedOpticalFrames = 20,
                deltaAltAvgDeg = 0.1,
                fellBackToSensors = false,
                refLat = 34.42,
                refLon = -119.70,
                phoneLocationAvailable = true,
                notes = ""
            ),
            com.example.ui.PendingSightSample(
                bodyId = "JUPITER",
                limb = ObservedLimb.CENTER,
                epochMs = baseEpoch + 6_000L,
                rawHsDeg = 40.10,
                jitterArcMin = 1.5,
                usedOpticalFrames = 18,
                deltaAltAvgDeg = -0.1,
                fellBackToSensors = false,
                refLat = 34.42,
                refLon = -119.70,
                phoneLocationAvailable = true,
                notes = ""
            ),
            com.example.ui.PendingSightSample(
                bodyId = "JUPITER",
                limb = ObservedLimb.CENTER,
                epochMs = baseEpoch + 12_000L,
                rawHsDeg = 40.20,
                jitterArcMin = 1.8,
                usedOpticalFrames = 19,
                deltaAltAvgDeg = 0.0,
                fellBackToSensors = false,
                refLat = 34.42,
                refLon = -119.70,
                phoneLocationAvailable = true,
                notes = ""
            )
        )
        val avg = com.example.ui.ThreeSightAverageHelper.average(samples)
        assertEquals(baseEpoch + 6_000L, avg.meanEpochMs)
        assertEquals(40.10, avg.meanRawHsDeg, 1e-6)
        assertEquals(12.0, avg.spreadArcMin, 1e-6)
        assertEquals(1.5, avg.meanJitterArcMin, 1e-6)
        assertEquals(57, avg.totalOpticalFrames)
        assertEquals(0.0, avg.meanDeltaAltDeg!!, 1e-6)
        assertFalse(avg.anySensorFallback)
    }

    @Test
    fun rollingAverageMergeWindowEnforcesCountTimeTargetLimbAndFixRules() {
        val t0 = 1_700_000_000_000L
        fun sample(
            bodyId: String = "RIGEL",
            limb: ObservedLimb = ObservedLimb.CENTER,
            epochMs: Long = t0
        ) = com.example.ui.PendingSightSample(
            bodyId = bodyId,
            limb = limb,
            epochMs = epochMs,
            rawHsDeg = 35.0,
            jitterArcMin = 1.0,
            usedOpticalFrames = 10,
            deltaAltAvgDeg = 0.0,
            fellBackToSensors = false,
            refLat = 34.42,
            refLon = -119.70,
            phoneLocationAvailable = true,
            notes = ""
        )

        val oneShot = listOf(sample(epochMs = t0))
        val twoShots = listOf(sample(epochMs = t0), sample(epochMs = t0 + 90_000L))
        val threeShots = listOf(
            sample(epochMs = t0),
            sample(epochMs = t0 + 60_000L),
            sample(epochMs = t0 + 120_000L)
        )

        // Empty list never merges
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                emptyList(), "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0
            )
        )
        // 1 shot -> 2nd shot within exact 2-minute window merges
        assertTrue(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 + 120_000L
            )
        )
        // 2 shots -> 3rd shot within 2 minutes of 2nd shot merges (even >2 min after 1st shot)
        assertTrue(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                twoShots, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 + 200_000L
            )
        )
        // >2 minutes after previous shot starts a new sight
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 + 120_001L
            )
        )
        // 4th shot starts a new sight
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                threeShots, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 + 130_000L
            )
        )
        // Different body starts a new sight
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "SIRIUS", ObservedLimb.CENTER, "fix1", t0 + 10_000L
            )
        )
        // Different limb starts a new sight
        val sunLower = listOf(sample(bodyId = "SUN", limb = ObservedLimb.LOWER, epochMs = t0))
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                sunLower, "fix1", "SUN", ObservedLimb.UPPER, "fix1", t0 + 10_000L
            )
        )
        // Different fix session starts a new sight
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "RIGEL", ObservedLimb.CENTER, "fix2", t0 + 10_000L
            )
        )
        // Slight sub-second backward clock jitter still merges, large backward jump does not
        assertTrue(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 - 500L
            )
        )
        assertFalse(
            com.example.ui.ThreeSightAverageHelper.canMergeIntoGroup(
                oneShot, "fix1", "RIGEL", ObservedLimb.CENTER, "fix1", t0 - 10_000L
            )
        )
    }

    @Test
    fun bodyQuickPickerShowsTop15BrightestAboveHorizonOnly() {
        val catalog = AlmanacEngine.catalog
        // Night: Sun set (-5°), Moon not risen (-2°), 20 other bodies above horizon.
        val aboveIds = catalog.drop(2).take(20).map { it.id }
        val nightHc = buildMap {
            put("SUN", -5.0)
            put("MOON", -2.0)
            aboveIds.forEach { put(it, 25.0) }
        }

        // Even if default selected body is SUN, a set Sun MUST NOT appear at night.
        val top15Night = com.example.ui.components.topBrightestVisibleBodies(
            catalog = catalog,
            visibleHcById = nightHc,
            limit = 15,
            includeSelectedId = "SUN"
        )
        assertEquals(15, top15Night.size)
        assertFalse(top15Night.any { it.id == "SUN" })
        assertFalse(top15Night.any { it.id == "MOON" })
        assertEquals("VENUS", top15Night.first().id)
        for (i in 1 until top15Night.size) {
            assertTrue(top15Night[i - 1].magnitude <= top15Night[i].magnitude)
        }

        // A body below/absent from the horizon map stays hidden even if explicitly selected.
        val withHiddenManual = com.example.ui.components.topBrightestVisibleBodies(
            catalog = catalog,
            visibleHcById = nightHc,
            limit = 15,
            includeSelectedId = "MARKAB"
        )
        assertFalse(withHiddenManual.any { it.id == "MARKAB" })
        assertEquals(15, withHiddenManual.size)

        // Explicitly selected body that IS above horizon outside the top 15 is preserved once.
        val nightHcWithMarkab = nightHc + ("MARKAB" to 12.0)
        val withManual = com.example.ui.components.topBrightestVisibleBodies(
            catalog = catalog,
            visibleHcById = nightHcWithMarkab,
            limit = 15,
            includeSelectedId = "MARKAB"
        )
        assertEquals("MARKAB", withManual.first().id)
        assertEquals(16, withManual.size)

        // Dawn/dusk low Sun (+6°): Sun, risen Moon, and risen Venus only (stars washed out).
        val lowSunHc = mapOf(
            "SUN" to 6.0,
            "MOON" to 20.0,
            "VENUS" to 18.0,
            "SIRIUS" to 30.0,
            "JUPITER" to 35.0
        )
        val lowSunIds = com.example.ui.components.topBrightestVisibleBodies(catalog, lowSunHc).map { it.id }
        assertEquals(listOf("SUN", "MOON", "VENUS"), lowSunIds)

        // Bright midday (+40°) with Moon below horizon: Sun only.
        val brightDayHc = mapOf(
            "SUN" to 40.0,
            "MOON" to -10.0,
            "VENUS" to 22.0,
            "SIRIUS" to 30.0
        )
        val brightDayIds = com.example.ui.components.topBrightestVisibleBodies(catalog, brightDayHc).map { it.id }
        assertEquals(listOf("SUN"), brightDayIds)
    }

    @Test
    fun threeStarAlignSolverRecoversTiltPlaneAndRejectsStackedGeometry() {
        // True error surface: IE = +12', tiltN = +18', tiltE = -9'
        val trueB0 = 12.0
        val trueBN = 18.0
        val trueBE = -9.0
        fun errAt(znDeg: Double): Double {
            val r = znDeg * PI / 180.0
            return trueB0 + trueBN * cos(r) + trueBE * sin(r)
        }

        // 1. Well-spaced triangle: 0°, 120°, 240°
        val wideObs = listOf(0.0, 120.0, 240.0).mapIndexed { i, zn ->
            val res = errAt(zn)
            com.example.sensors.AlignStarObservation(
                bodyId = "S$i",
                bodyName = "Star$i",
                trueApparentAltDeg = 40.0,
                trueZnDeg = zn,
                measuredAltDeg = 40.0 - res / 60.0,
                measuredAzDeg = zn,
                residualIeArcMin = res
            )
        }
        val wideSol = com.example.sensors.ThreeStarAlignSolver.solve(wideObs)
        assertTrue("Wide 120° triangle must solve full tilt plane", wideSol.tiltPlaneSolved)
        assertEquals(trueB0, wideSol.indexErrorArcMin, 1e-3)
        assertEquals(trueBN, wideSol.tiltNorthArcMin, 1e-3)
        assertEquals(trueBE, wideSol.tiltEastArcMin, 1e-3)

        // 2. Stacked pair (0°, 8°) + third star at 60°: weak horizontal spread => safe mean-IE fallback
        val stackedObs = listOf(
            Triple(0.0, 30.0, 10.0),
            Triple(8.0, 39.0, 10.0),
            Triple(60.0, 42.0, 16.0)
        ).mapIndexed { i, (zn, alt, res) ->
            com.example.sensors.AlignStarObservation(
                bodyId = "T$i",
                bodyName = "Test$i",
                trueApparentAltDeg = alt,
                trueZnDeg = zn,
                measuredAltDeg = alt - res / 60.0,
                measuredAzDeg = zn,
                residualIeArcMin = res
            )
        }
        val stackedSol = com.example.sensors.ThreeStarAlignSolver.solve(stackedObs)
        assertFalse("Stacked pair + 60° star must safely skip tilt fit", stackedSol.tiltPlaneSolved)
        assertEquals(0.0, stackedSol.tiltNorthArcMin, 1e-9)
        assertEquals(0.0, stackedSol.tiltEastArcMin, 1e-9)
        assertEquals(12.0, stackedSol.indexErrorArcMin, 1e-6)
    }

    @Test
    fun oneBodyAndTwoBodyAlignSolversWorkCorrectly() {
        // Suppose prior 3-Body alignment left IE = +10', tiltN = +16', tiltE = -8'
        val savedIe = 10.0
        val savedN = 16.0
        val savedE = -8.0
        // Next day, uniform IE drifted by +4' (now +14'), tilt plane stayed identical.
        val drift = 4.0
        fun obsAt(id: String, znDeg: Double): com.example.sensors.AlignStarObservation {
            val r = znDeg * PI / 180.0
            val res = (savedIe + drift) + savedN * cos(r) + savedE * sin(r)
            return com.example.sensors.AlignStarObservation(
                bodyId = id,
                bodyName = id,
                trueApparentAltDeg = 35.0,
                trueZnDeg = znDeg,
                measuredAltDeg = 35.0 - res / 60.0,
                measuredAzDeg = znDeg,
                residualIeArcMin = res
            )
        }

        // 1-Body keeping tilt recovers IE = +14' and ΔIE = +4' while keeping saved N/E tilt intact.
        val sunObs = obsAt("SUN", 150.0)
        val trimSol = com.example.sensors.ThreeStarAlignSolver.solveOneBody(
            obs = sunObs,
            existingIeArcMin = savedIe,
            existingTiltNorthArcMin = savedN,
            existingTiltEastArcMin = savedE,
            keepTilt = true
        )
        assertTrue(trimSol.keptExistingTilt)
        assertEquals(savedIe + drift, trimSol.indexErrorArcMin, 1e-3)
        assertEquals(drift, trimSol.deltaIeArcMin, 1e-3)
        assertEquals(savedN, trimSol.tiltNorthArcMin, 1e-9)
        assertEquals(savedE, trimSol.tiltEastArcMin, 1e-9)

        // 1-Body fresh clears tilt to 0.
        val freshOne = com.example.sensors.ThreeStarAlignSolver.solveOneBody(
            obs = sunObs,
            existingIeArcMin = savedIe,
            existingTiltNorthArcMin = savedN,
            existingTiltEastArcMin = savedE,
            keepTilt = false
        )
        assertFalse(freshOne.keptExistingTilt)
        assertEquals(0.0, freshOne.tiltNorthArcMin, 1e-9)
        assertEquals(0.0, freshOne.tiltEastArcMin, 1e-9)
        assertEquals(sunObs.residualIeArcMin, freshOne.indexErrorArcMin, 1e-6)

        // 2-Body keeping tilt verifies residual spread == 0' and trims IE by +4'.
        val twoVerify = com.example.sensors.ThreeStarAlignSolver.solveTwoBodies(
            observations = listOf(obsAt("SUN", 140.0), obsAt("MOON", 260.0)),
            existingIeArcMin = savedIe,
            existingTiltNorthArcMin = savedN,
            existingTiltEastArcMin = savedE,
            keepTilt = true
        )
        assertTrue(twoVerify.keptExistingTilt)
        assertEquals(0.0, twoVerify.residualSpreadArcMin, 1e-3)
        assertEquals(savedIe + drift, twoVerify.indexErrorArcMin, 1e-3)

        // 2-Body fresh on wide opposite azimuths (0° and 180°) recovers IE + tiltN exactly.
        val pairWide = listOf(
            com.example.sensors.AlignStarObservation("A", "A", 40.0, 0.0, 39.5, 0.0, 26.0),
            com.example.sensors.AlignStarObservation("B", "B", 40.0, 180.0, 40.1, 180.0, -6.0)
        )
        val freshTwo = com.example.sensors.ThreeStarAlignSolver.solveTwoBodies(
            observations = pairWide,
            existingIeArcMin = 0.0,
            existingTiltNorthArcMin = 0.0,
            existingTiltEastArcMin = 0.0,
            keepTilt = false
        )
        assertTrue(freshTwo.solvedChordTilt)
        assertEquals(10.0, freshTwo.indexErrorArcMin, 1e-3)
        assertEquals(16.0, freshTwo.tiltNorthArcMin, 1e-3)
        assertEquals(0.0, freshTwo.tiltEastArcMin, 1e-3)

        // 2-Body fresh too close in azimuth (<45°) falls back safely to mean IE.
        val pairClose = listOf(
            com.example.sensors.AlignStarObservation("A", "A", 40.0, 10.0, 39.8, 10.0, 10.0),
            com.example.sensors.AlignStarObservation("B", "B", 40.0, 25.0, 39.7, 25.0, 18.0)
        )
        val closeSol = com.example.sensors.ThreeStarAlignSolver.solveTwoBodies(
            observations = pairClose,
            existingIeArcMin = 0.0,
            existingTiltNorthArcMin = 0.0,
            existingTiltEastArcMin = 0.0,
            keepTilt = false
        )
        assertFalse(closeSol.solvedChordTilt)
        assertEquals(14.0, closeSol.indexErrorArcMin, 1e-6)
        assertEquals(0.0, closeSol.tiltNorthArcMin, 1e-9)
    }

    @Test
    fun firestoreSanitizationHandlesNaNAndInfinity() {
        assertEquals(0.0, com.example.data.sanitizeFirestoreDouble(Double.NaN, -10.0, 95.0), 1e-9)
        assertEquals(1.2, com.example.data.sanitizeFirestoreDouble(Double.POSITIVE_INFINITY, 0.05, 10.0, 1.2), 1e-9)
        assertEquals(95.0, com.example.data.sanitizeFirestoreDouble(120.0, -10.0, 95.0), 1e-9)
        assertEquals(-10.0, com.example.data.sanitizeFirestoreDouble(-25.0, -10.0, 95.0), 1e-9)
        assertEquals(0.0, com.example.data.sanitizeFirestoreAngleDeg(Double.NaN), 1e-9)
        assertEquals(350.0, com.example.data.sanitizeFirestoreAngleDeg(-10.0), 1e-9)
    }

    @Test
    fun abaRollFlipCancelsPerpendicularBiasAndDetectsDrift() {
        val t0 = 1_800_000_000_000L
        val trueAltDeg = 42.5
        val biasDeg = 0.25 // +15' perpendicular accelerometer bias
        val linearDriftDeg = 0.02 // +1.2' drift from t0 to t0+20s

        fun shot(
            step: com.example.sensors.AbaStep,
            msOffset: Long,
            theta: Double,
            sigma: Double = 1.5,
            passed: Boolean = true
        ) = com.example.sensors.AbaShotResult(
            step = step,
            bodyId = "SIRIUS",
            limbCode = "CENTER",
            utcEpochMs = t0 + msOffset,
            monotonicTimestampNs = (t0 + msOffset) * 1_000_000L,
            thetaDeg = theta,
            azimuthDeg = 180.0,
            opticalRollDeg = step.targetRollDeg,
            sigmaArcMin = sigma,
            quietSamples = if (passed) 12 else 2,
            totalSamples = 18,
            usedOpticalFrames = 0,
            passedStillness = passed
        )

        // Upright A sees +bias; flipped B (at midpoint 10s) sees -bias + half linear drift; upright A' sees +bias + full drift.
        val sA = shot(com.example.sensors.AbaStep.SHOT_A, 0L, trueAltDeg + biasDeg)
        val sB = shot(com.example.sensors.AbaStep.SHOT_B, 10_000L, trueAltDeg - biasDeg + linearDriftDeg * 0.5)
        val sAP = shot(com.example.sensors.AbaStep.SHOT_A_PRIME, 20_000L, trueAltDeg + biasDeg + linearDriftDeg)

        val highRes = com.example.sensors.LifeboatAccuracyMath.reduceAbaSequence(sA, sB, sAP, windowSec = 60)
        assertEquals(trueAltDeg + linearDriftDeg * 0.5, highRes.thetaMidDeg, 1e-6)
        assertEquals(biasDeg * 60.0, highRes.deltaFlipArcMin, 0.5)
        assertEquals(linearDriftDeg * 60.0, highRes.driftAAArcMin, 1e-4)
        assertEquals(t0 + 10_000L, highRes.tMidEpochMs)
        assertEquals(com.example.sensors.SightConfidenceTier.HIGH, highRes.confidenceTier)

        // Higher sigma (5') => MEDIUM tier
        val medRes = com.example.sensors.LifeboatAccuracyMath.reduceAbaSequence(
            shot(com.example.sensors.AbaStep.SHOT_A, 0L, trueAltDeg + biasDeg, sigma = 5.0),
            shot(com.example.sensors.AbaStep.SHOT_B, 10_000L, trueAltDeg - biasDeg, sigma = 5.0),
            shot(com.example.sensors.AbaStep.SHOT_A_PRIME, 20_000L, trueAltDeg + biasDeg, sigma = 5.0),
            windowSec = 60
        )
        assertEquals(com.example.sensors.SightConfidenceTier.MEDIUM, medRes.confidenceTier)

        // Excessive drift (>10') => LOW tier
        val driftRes = com.example.sensors.LifeboatAccuracyMath.reduceAbaSequence(
            shot(com.example.sensors.AbaStep.SHOT_A, 0L, 42.0),
            shot(com.example.sensors.AbaStep.SHOT_B, 10_000L, 42.0),
            shot(com.example.sensors.AbaStep.SHOT_A_PRIME, 20_000L, 42.25),
            windowSec = 60
        )
        assertEquals(com.example.sensors.SightConfidenceTier.LOW, driftRes.confidenceTier)

        // History Δflip shift (>10' from recent median) downgrades HIGH to MEDIUM
        val shiftRes = com.example.sensors.LifeboatAccuracyMath.reduceAbaSequence(
            sA, sB, sAP,
            windowSec = 60,
            recentDeltaFlipArcMinHistory = listOf(0.0, 1.0, 0.5)
        )
        assertEquals(false, shiftRes.flipConsistentWithHistory)
        assertEquals(com.example.sensors.SightConfidenceTier.MEDIUM, shiftRes.confidenceTier)
    }

    @Test
    fun burstStillnessGateRejectsShakyAndRequiresFiveQuietSamples() {
        val g = com.example.sensors.STANDARD_GRAVITY_MPS2
        val config = com.example.sensors.StillnessGateConfig(
            burstSampleCount = 10,
            accelThresholdMps2 = 0.08,
            gyroThresholdRadPerSec = 0.02,
            minQuietSamples = 5
        )
        val quietSamples = (0 until 6).map { i ->
            com.example.sensors.BurstImuSample(
                timestampNs = i * 50_000_000L,
                altitudeDeg = 35.0 + i * 0.005,
                azimuthDeg = 120.0,
                opticalRollDeg = 0.0,
                accelNormMps2 = g + 0.02,
                gyroNormRadPerSec = 0.01
            )
        }
        val shakySamples = (6 until 10).map { i ->
            com.example.sensors.BurstImuSample(
                timestampNs = i * 50_000_000L,
                altitudeDeg = 48.0, // gross jerk outlier
                azimuthDeg = 120.0,
                opticalRollDeg = 0.0,
                accelNormMps2 = g + 0.45,
                gyroNormRadPerSec = 0.15
            )
        }
        val passed = com.example.sensors.LifeboatAccuracyMath.evaluateBurstStillness(
            quietSamples + shakySamples,
            config
        )
        assertTrue("6 quiet samples should pass gate", passed.passed)
        assertEquals(6, passed.quietSamples)
        assertEquals(35.0125, passed.meanAltitudeDeg, 1e-4)
        assertTrue("Sigma must ignore shaky outlier", passed.sigmaArcMin < 2.0)

        val rejected = com.example.sensors.LifeboatAccuracyMath.evaluateBurstStillness(
            quietSamples.take(4) + shakySamples,
            config
        )
        assertFalse("Only 4 quiet samples must fail gate (<5)", rejected.passed)
        assertNotNull(rejected.failureReason)
    }

    @Test
    fun averageBurstEvaluationsCombinesThreeReadingsAndFailsFast() {
        val r1 = com.example.sensors.BurstEvaluationResult(
            passed = true,
            totalSamples = 18,
            quietSamples = 15,
            meanAltitudeDeg = 40.00,
            meanAzimuthDeg = 359.0,
            meanOpticalRollDeg = 179.0,
            sigmaArcMin = 1.2,
            passRate = 15.0 / 18.0,
            usedOpticalFrames = 10,
            meanAccelErrorMps2 = 0.02,
            meanGyroNormRadPerSec = 0.008,
            medianTimestampNs = 100L
        )
        val r2 = r1.copy(
            meanAltitudeDeg = 40.05, // +3.0' above r1
            meanAzimuthDeg = 1.0,
            meanOpticalRollDeg = -179.0,
            sigmaArcMin = 1.0,
            quietSamples = 16,
            usedOpticalFrames = 12,
            medianTimestampNs = 200L
        )
        val r3 = r1.copy(
            meanAltitudeDeg = 40.10, // +6.0' above r1
            meanAzimuthDeg = 0.0,
            meanOpticalRollDeg = 180.0,
            sigmaArcMin = 1.1,
            quietSamples = 17,
            usedOpticalFrames = 14,
            medianTimestampNs = 300L
        )

        val avg = com.example.sensors.LifeboatAccuracyMath.averageBurstEvaluations(listOf(r1, r2, r3))
        assertTrue(avg.passed)
        assertEquals(3, avg.readingCount)
        assertEquals(40.05, avg.meanAltitudeDeg, 1e-6)
        assertEquals(6.0, avg.spreadArcMin, 1e-4)
        assertEquals(54, avg.totalSamples)
        assertEquals(48, avg.quietSamples)
        assertEquals(36, avg.usedOpticalFrames)
        assertEquals(200L, avg.medianTimestampNs)
        // Circular mean across 359°, 1°, 0° should be 0° (or ~360°).
        val azErr = abs(com.example.sensors.BackCameraOrientationMath.wrapSignedDegrees(avg.meanAzimuthDeg))
        assertTrue("Azimuth circular mean should be near 0°, got ${avg.meanAzimuthDeg}", azErr < 0.01)
        // Circular mean across +179°, -179°, 180° should be near ±180°.
        assertTrue("Roll circular mean should stay near ±180°", abs(avg.meanOpticalRollDeg) > 179.5)
        // Inter-reading stddev of [40.00, 40.05, 40.10] is 3.0', which exceeds RMS inner σ (~1.1').
        assertEquals(3.0, avg.sigmaArcMin, 1e-3)

        val bad = r2.copy(passed = false, failureReason = "Too shaky")
        val failedAvg = com.example.sensors.LifeboatAccuracyMath.averageBurstEvaluations(
            evaluations = listOf(r1, bad),
            failedReadingIndex = 1
        )
        assertFalse(failedAvg.passed)
        assertTrue(failedAvg.failureReason.orEmpty().contains("Reading 2/"))
    }

    @Test
    fun twoPointAbSequenceAveragesBiasAndCapsAtMedium() {
        val t0 = 1_797_296_400_000L
        val sA = com.example.sensors.AbaShotResult(
            step = com.example.sensors.AbaStep.SHOT_A,
            bodyId = "SUN",
            limbCode = "LOWER",
            utcEpochMs = t0,
            monotonicTimestampNs = 100L,
            thetaDeg = 42.5, // true 42.0 + 0.5° boresight bias
            azimuthDeg = 180.0,
            opticalRollDeg = 0.0,
            sigmaArcMin = 1.2,
            quietSamples = 16,
            totalSamples = 18,
            usedOpticalFrames = 12,
            passedStillness = true
        )
        val sB = sA.copy(
            step = com.example.sensors.AbaStep.SHOT_B,
            utcEpochMs = t0 + 12_000L,
            monotonicTimestampNs = 200L,
            thetaDeg = 41.5, // true 42.0 - 0.5° boresight bias
            opticalRollDeg = 180.0,
            sigmaArcMin = 1.6
        )
        val ab = com.example.sensors.LifeboatAccuracyMath.reduceAbSequence(sA, sB, windowSec = 60)
        assertEquals(42.0, ab.thetaMidDeg, 1e-6)
        assertEquals(30.0, ab.deltaFlipArcMin, 1e-4)
        assertEquals(t0 + 6_000L, ab.tMidEpochMs)
        assertEquals(com.example.sensors.SightConfidenceTier.MEDIUM, ab.confidenceTier)
        assertTrue(ab.qualityReason.contains("no A' drift check"))

        val expired = com.example.sensors.LifeboatAccuracyMath.reduceAbSequence(sA, sB.copy(utcEpochMs = t0 + 90_000L), windowSec = 60)
        assertEquals(com.example.sensors.SightConfidenceTier.LOW, expired.confidenceTier)
    }

    @Test
    fun altitudeAwareRollToleranceAllowsHighAltFlipButRejectsSideways() {
        val tolHorizon = com.example.sensors.LifeboatAccuracyMath.effectiveRollToleranceDeg(0.0)
        val tolMid = com.example.sensors.LifeboatAccuracyMath.effectiveRollToleranceDeg(45.0)
        val tolHigh = com.example.sensors.LifeboatAccuracyMath.effectiveRollToleranceDeg(60.0)
        val tolZenith = com.example.sensors.LifeboatAccuracyMath.effectiveRollToleranceDeg(78.0)

        assertEquals(20.0, tolHorizon, 0.01)
        assertTrue(tolMid > tolHorizon)
        assertTrue(tolHigh > tolMid)
        assertEquals(40.0, tolZenith, 0.01)

        // 25° off 180° fails at horizon (base 20°), but passes at 45° / 60° where gravity foreshortens.
        assertFalse(
            com.example.sensors.LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = 155.0,
                step = com.example.sensors.AbaStep.SHOT_B,
                altitudeDeg = 0.0
            )
        )
        assertTrue(
            com.example.sensors.LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = 155.0,
                step = com.example.sensors.AbaStep.SHOT_B,
                altitudeDeg = 45.0
            )
        )
        assertTrue(
            com.example.sensors.LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = -148.0,
                step = com.example.sensors.AbaStep.SHOT_B,
                altitudeDeg = 60.0
            )
        )
        // Sideways (landscape ±90°) must always be rejected even near zenith.
        assertFalse(
            com.example.sensors.LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = 90.0,
                step = com.example.sensors.AbaStep.SHOT_B,
                altitudeDeg = 78.0
            )
        )
        assertFalse(
            com.example.sensors.LifeboatAccuracyMath.isRollAligned(
                opticalRollDeg = 0.0,
                step = com.example.sensors.AbaStep.SHOT_B,
                altitudeDeg = 78.0
            )
        )
    }

    @Test
    fun opticalRollDoesNotClampUpsideDown180Flip() {
        val g = com.example.sensors.STANDARD_GRAVITY_MPS2
        // Upright portrait: gravity along +Y
        val uprightRoll = com.example.sensors.BackCameraOrientationMath.extractOpticalRollFromGravity(0.0, g)
        assertEquals(0.0, uprightRoll, 0.1)
        assertTrue(com.example.sensors.LifeboatAccuracyMath.isRollAligned(uprightRoll, com.example.sensors.AbaStep.SHOT_A))
        assertFalse(com.example.sensors.LifeboatAccuracyMath.isRollAligned(uprightRoll, com.example.sensors.AbaStep.SHOT_B))

        // Upside-down portrait (180° flip): gravity along -Y
        val flippedRoll = com.example.sensors.BackCameraOrientationMath.extractOpticalRollFromGravity(0.0, -g)
        assertEquals(180.0, abs(flippedRoll), 0.1)
        assertTrue(com.example.sensors.LifeboatAccuracyMath.isRollAligned(flippedRoll, com.example.sensors.AbaStep.SHOT_B))
        assertTrue(com.example.sensors.LifeboatAccuracyMath.isRollAligned(-175.0, com.example.sensors.AbaStep.SHOT_B))
        assertTrue(com.example.sensors.LifeboatAccuracyMath.isRollAligned(175.0, com.example.sensors.AbaStep.SHOT_B))

        // Portrait level check must stay 0° when upright OR upside-down, and 90° when sideways.
        assertEquals(0.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(0.0), 1e-4)
        assertEquals(0.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(180.0), 1e-4)
        assertEquals(0.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(-180.0), 1e-4)
        assertEquals(5.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(-175.0), 1e-4)
        assertEquals(5.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(175.0), 1e-4)
        assertEquals(90.0, com.example.sensors.BackCameraOrientationMath.portraitLevelErrorDeg(90.0), 1e-4)

        // Hysteresis check for auto-flipping the viewfinder UI & AR labels right-side up.
        assertFalse(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(0.0, false))
        assertFalse(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(95.0, false))
        assertTrue(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(125.0, false))
        assertTrue(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(-175.0, false))
        assertTrue(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(95.0, true))
        assertFalse(com.example.sensors.BackCameraOrientationMath.updateInvertedPortraitState(-50.0, true))
    }

    @Test
    fun threeBodyBiasSolverRecoversLatLonAndConstantBias() {
        val trueLat = 34.4208
        val trueLon = -119.6982
        val injectedBiasArcMin = 15.0 // +15' constant residual elevation bias
        val t0 = 1_797_296_400_000L

        val bodies = listOf("POLARIS", "SIRIUS", "RIGEL", "ALDEBARAN")
        val sights = bodies.mapIndexed { idx, id ->
            val body = AlmanacEngine.bodyById(id)
            val obsMs = t0 + idx * 30_000L // within 90s (<180s)
            val ep = AlmanacEngine.computeEphemeris(body, obsMs, AlmanacStandard.USNO)
            val (_, trueHc, trueZn) = CelestialFixSolver.computeHcAndZn(trueLat, trueLon, ep.ghaDeg, ep.decDeg)
            SightRecord(
                id = "bias_$idx",
                userId = "u",
                bodyId = body.id,
                bodyName = body.englishName,
                observedAtEpochMs = obsMs,
                observedAltDeg = trueHc + injectedBiasArcMin / 60.0,
                azimuthDeg = trueZn,
                ghaDeg = ep.ghaDeg,
                decDeg = ep.decDeg,
                includedInFix = true
            )
        }

        val sol = CelestialFixSolver.solveThreeBodyFix(
            sights = sights,
            assumedLatDeg = trueLat - 0.1,
            assumedLonDeg = trueLon + 0.1,
            maxWindowSec = 180L
        )
        assertTrue("3-body bias solve must converge", sol.converged)
        assertEquals(trueLat, sol.improvedLatDeg, 0.005)
        assertEquals(trueLon, sol.improvedLonDeg, 0.005)
        assertEquals(injectedBiasArcMin, sol.deltaBiasArcMin, 0.25)
        assertTrue("RMS residual must be tiny", sol.rmsResidualArcMin < 0.25)

        // Reject when sights span > 180s
        val wideTime = sights.mapIndexed { idx, s -> s.copy(observedAtEpochMs = t0 + idx * 90_000L) }
        val rejected = CelestialFixSolver.solveThreeBodyFix(wideTime, trueLat, trueLon, maxWindowSec = 180L)
        assertFalse(rejected.converged)

        // Reject when fewer than 3 sights
        val tooFew = CelestialFixSolver.solveThreeBodyFix(sights.take(2), trueLat, trueLon)
        assertFalse(tooFew.converged)
    }

    @Test
    fun staticDriftTestCalculatesPassRateAndSigma() {
        val g = com.example.sensors.STANDARD_GRAVITY_MPS2
        val samples = (0 until 10).map { i ->
            com.example.sensors.BurstImuSample(
                timestampNs = i * 1_000_000_000L,
                altitudeDeg = if (i == 9) 0.01 else 0.0,
                azimuthDeg = 0.0,
                opticalRollDeg = 0.0,
                accelNormMps2 = if (i < 8) g else g + 0.2,
                gyroNormRadPerSec = 0.005
            )
        }
        val res = com.example.sensors.LifeboatAccuracyMath.evaluateStaticDriftTest(samples)
        assertEquals(9.0, res.durationSec, 1e-6)
        assertEquals(8, res.quietSamples)
        assertEquals(0.8, res.stillnessPassRate, 1e-6)
        assertTrue(res.tiltSigmaArcMin > 0.0)
        assertEquals(0.6, res.altitudeDriftArcMin, 1e-4)
    }

    @Test
    fun effectiveIndexErrorForRollArcMinReversesPitchBiasAt180WhilePreservingWorldTilt() {
        val settings = com.example.data.SextantSettings(
            indexErrorArcMin = 120.0,
            tiltNorthArcMin = 18.0,
            tiltEastArcMin = -6.0
        )

        // Due North (0°): world tilt = +18'.
        assertEquals(138.0, settings.effectiveIndexErrorForRollArcMin(0.0, 0.0), 1e-4)
        // Flipped 180° upside-down (Shot B): body-frame pitch IE reverses sign to -120', world tilt stays +18'.
        assertEquals(-102.0, settings.effectiveIndexErrorForRollArcMin(0.0, 180.0), 1e-4)
        assertEquals(-102.0, settings.effectiveIndexErrorForRollArcMin(0.0, -180.0), 1e-4)
        // Sideways (90°): body-frame pitch IE projection is 0', world tilt stays +18'.
        assertEquals(18.0, settings.effectiveIndexErrorForRollArcMin(0.0, 90.0), 1e-4)

        // Due East (90° azimuth): world tilt = -6'.
        assertEquals(114.0, settings.effectiveIndexErrorForRollArcMin(90.0, 0.0), 1e-4)
        assertEquals(-126.0, settings.effectiveIndexErrorForRollArcMin(90.0, 180.0), 1e-4)
    }

    @Test
    fun invertedReticleProjectionMatchesPhysicalSkyWithoutViewportFlip() {
        // Project a star offset (dAz, dAlt) using the exact unrotated buffer + (-rollDeg)
        // math from SextantReticleCanvas, then map buffer (dx, dy) into the USER'S physical
        // eye frame (right, down) when holding the phone at 0° vs 180°.
        fun projectToUserEye(dAzDeg: Double, dAltDeg: Double, rollDeg: Double): Pair<Double, Double> {
            val fPx = 1000.0
            val rawDx = fPx * kotlin.math.tan(dAzDeg * PI / 180.0)
            val rawDy = -fPx * kotlin.math.tan(dAltDeg * PI / 180.0)
            val rollRad = (-rollDeg) * PI / 180.0
            val bufDx = rawDx * cos(rollRad) - rawDy * sin(rollRad)
            val bufDy = rawDx * sin(rollRad) + rawDy * cos(rollRad)
            // When the phone is held physically upside-down, native buffer (+X, +Y) points
            // to the user's (-X = left, -Y = up), so user-eye axes are negated.
            return if (abs(rollDeg) >= 150.0) (-bufDx to -bufDy) else (bufDx to bufDy)
        }

        val upright = projectToUserEye(dAzDeg = 10.0, dAltDeg = 15.0, rollDeg = 0.0)
        val flippedPos = projectToUserEye(dAzDeg = 10.0, dAltDeg = 15.0, rollDeg = 180.0)
        val flippedNeg = projectToUserEye(dAzDeg = 10.0, dAltDeg = 15.0, rollDeg = -180.0)

        // Same physical top-right spot in the user's eyes (positive right, negative down).
        assertTrue(upright.first > 0.0 && upright.second < 0.0)
        assertEquals(upright.first, flippedPos.first, 1e-6)
        assertEquals(upright.second, flippedPos.second, 1e-6)
        assertEquals(upright.first, flippedNeg.first, 1e-6)
        assertEquals(upright.second, flippedNeg.second, 1e-6)

        // Panning phone RIGHT (dAz drops 10° -> 5°) moves the AR star LEFT in BOTH orientations.
        val uprightAfterPanRight = projectToUserEye(dAzDeg = 5.0, dAltDeg = 15.0, rollDeg = 0.0)
        val flippedAfterPanRight = projectToUserEye(dAzDeg = 5.0, dAltDeg = 15.0, rollDeg = 180.0)
        assertTrue(uprightAfterPanRight.first < upright.first)
        assertTrue(flippedAfterPanRight.first < flippedPos.first)

        // Tilting phone UP (dAlt drops 15° -> 10°) moves the AR star DOWN in BOTH orientations.
        val uprightAfterTiltUp = projectToUserEye(dAzDeg = 10.0, dAltDeg = 10.0, rollDeg = 0.0)
        val flippedAfterTiltUp = projectToUserEye(dAzDeg = 10.0, dAltDeg = 10.0, rollDeg = 180.0)
        assertTrue(uprightAfterTiltUp.second > upright.second)
        assertTrue(flippedAfterTiltUp.second > flippedPos.second)
    }

    @Test
    fun tangentPlaneProjectionIsExactOnHorizonHighAltitudeAndBehindCamera() {
        // Facing due North on the horizon: East (+90°) is rightDot=+1, forwardDot=0, angularDistance=90°.
        val east = com.example.sensors.BackCameraOrientationMath.projectSkyBodyToTangentPlane(
            cameraAltDeg = 0.0,
            cameraAzDeg = 0.0,
            bodyAltDeg = 0.0,
            bodyAzDeg = 90.0
        )
        assertEquals(90.0, east.angularDistanceDeg, 1e-6)
        assertEquals(1.0, east.rightDot, 1e-6)
        assertEquals(0.0, east.upDot, 1e-6)
        assertFalse(east.isInFront)

        // Straight behind camera (South = 180°): isInFront == false, angularDistance == 180°.
        val behind = com.example.sensors.BackCameraOrientationMath.projectSkyBodyToTangentPlane(
            cameraAltDeg = 10.0,
            cameraAzDeg = 0.0,
            bodyAltDeg = -10.0,
            bodyAzDeg = 180.0
        )
        assertFalse(behind.isInFront)
        assertEquals(180.0, behind.angularDistanceDeg, 1e-5)

        // High altitude (camera at 60° N, body at same altitude 60° but 40° East):
        // On the sphere the great circle curves UP above the flat altitude line (upDot > 0).
        val high = com.example.sensors.BackCameraOrientationMath.projectSkyBodyToTangentPlane(
            cameraAltDeg = 60.0,
            cameraAzDeg = 0.0,
            bodyAltDeg = 60.0,
            bodyAzDeg = 40.0
        )
        assertTrue(high.isInFront)
        assertTrue(high.rightDot > 0.0)
        assertTrue("Great-circle arc at same high altitude must curve above camera center", high.upDot > 0.05)
        // Exact great-circle separation is strictly less than naive dAz * cos(60°) = 20° chord difference?
        // Actually spherical chord sin(d/2) = cos(60°)*sin(20°) = 0.5*0.34202 => d = 19.72° < 20°.
        assertTrue(high.angularDistanceDeg < 20.0 && high.angularDistanceDeg > 19.5)
    }

    @Test
    fun reticleAngularRadiusMatchesDrawnAimingCircleAndScalesWithZoom() {
        val r1x = com.example.sensors.BackCameraOrientationMath.computeReticleAngularRadiusDeg(
            viewWidthPx = 1080f,
            viewHeightPx = 1920f,
            verticalFovDeg = 60.0,
            zoomRatio = 1.0
        )
        val r2x = com.example.sensors.BackCameraOrientationMath.computeReticleAngularRadiusDeg(
            viewWidthPx = 1080f,
            viewHeightPx = 1920f,
            verticalFovDeg = 60.0,
            zoomRatio = 2.0
        )
        // At 1080x1920, vFOV=60° -> f = 960 / tan(30°) = 1662.77 px; reticle = 0.24*1080 = 259.2 px -> atan = 8.86°.
        assertEquals(8.86, r1x, 0.05)
        assertTrue("2x zoom must halve reticle angular radius approximately", r2x < r1x * 0.52 && r2x > r1x * 0.48)
    }

    @Test
    fun lunarDistanceSolverClearsRoundTripAndRecoversWatchError() {
        val trueEpochMs = java.time.Instant.parse("2026-12-26T04:00:00Z").toEpochMilli()
        val lat = 34.42
        val lon = -119.70
        val sun = AlmanacEngine.bodyById("SUN")
        val std = AlmanacStandard.USNO

        // 1. True LD matches equatorial spherical separation.
        val moonEp = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MOON"), trueEpochMs, std)
        val sunEp = AlmanacEngine.computeEphemeris(sun, trueEpochMs, std)
        val directLd = com.example.navigation.LunarDistanceSolver.sphericalSeparationFromGhaDecDeg(
            moonEp.ghaDeg, moonEp.decDeg, sunEp.ghaDeg, sunEp.decDeg
        )
        val trueLd = com.example.navigation.LunarDistanceSolver.computeTrueLunarDistanceDeg(sun, trueEpochMs, std)
        assertEquals(directLd, trueLd, 1e-6)

        // 2. Forward apparent -> clearing round-trip recovers true geocentric LD within a fraction of an arcminute.
        val (appCenterLd, moonHa, sunHa) = com.example.navigation.LunarDistanceSolver.computeApparentLunarDistanceDeg(
            companion = sun,
            utcEpochMs = trueEpochMs,
            standard = std,
            observerLatDeg = lat,
            observerLonDeg = lon
        )
        val forwardCleared = com.example.navigation.LunarDistanceSolver.reduceLunarDistance(
            companion = sun,
            observedUtcEpochMs = trueEpochMs,
            measuredLimbDistanceDeg = appCenterLd,
            moonApparentAltDeg = moonHa,
            companionApparentAltDeg = sunHa,
            moonLimb = com.example.navigation.LunarLimb.CENTER,
            companionLimb = com.example.navigation.LunarLimb.CENTER,
            standard = std,
            observerLatDeg = lat
        )
        assertEquals(trueLd, forwardCleared.clearedLdDeg, 0.02)

        // 3. Inverse GMT solver recovers an injected +180s (3 min FAST) watch error cleanly.
        val watchFastSec = 180.0
        val wrongWatchEpochMs = trueEpochMs + (watchFastSec * 1000.0).toLong()
        val solved = com.example.navigation.LunarDistanceSolver.solveUtcEpochForClearedLd(
            companion = sun,
            seedEpochMs = wrongWatchEpochMs,
            targetClearedLdDeg = trueLd,
            standard = std
        )
        assertNotNull(solved)
        val recoveredErrorSec = (wrongWatchEpochMs - solved!!) / 1000.0
        assertEquals(watchFastSec, recoveredErrorSec, 2.0)
    }

    @Test
    fun seaStateProfilesAdaptThresholdsAndWavePeriodWindows() {
        val g = com.example.sensors.STANDARD_GRAVITY_MPS2
        val boatSamples = (0 until 10).map { i ->
            com.example.sensors.BurstImuSample(
                timestampNs = i * 250_000_000L,
                altitudeDeg = 40.0 + if (i % 2 == 0) 0.1 else -0.1,
                azimuthDeg = 180.0,
                opticalRollDeg = 0.0,
                accelNormMps2 = g + 0.25,
                gyroNormRadPerSec = 0.05
            )
        }

        val calmCfg = com.example.sensors.StillnessGateConfig(
            burstSampleCount = com.example.sensors.SeaStateProfile.CALM_ASHORE.burstSampleCount,
            accelThresholdMps2 = com.example.sensors.SeaStateProfile.CALM_ASHORE.accelThresholdMps2,
            gyroThresholdRadPerSec = com.example.sensors.SeaStateProfile.CALM_ASHORE.gyroThresholdRadPerSec,
            burstDurationMs = com.example.sensors.SeaStateProfile.CALM_ASHORE.burstDurationMs
        )
        val swellCfg = com.example.sensors.StillnessGateConfig(
            burstSampleCount = com.example.sensors.SeaStateProfile.MODERATE_SWELL.burstSampleCount,
            accelThresholdMps2 = com.example.sensors.SeaStateProfile.MODERATE_SWELL.accelThresholdMps2,
            gyroThresholdRadPerSec = com.example.sensors.SeaStateProfile.MODERATE_SWELL.gyroThresholdRadPerSec,
            burstDurationMs = com.example.sensors.SeaStateProfile.MODERATE_SWELL.burstDurationMs
        )
        val roughCfg = com.example.sensors.StillnessGateConfig(
            burstSampleCount = com.example.sensors.SeaStateProfile.ROUGH_SEAS.burstSampleCount,
            accelThresholdMps2 = com.example.sensors.SeaStateProfile.ROUGH_SEAS.accelThresholdMps2,
            gyroThresholdRadPerSec = com.example.sensors.SeaStateProfile.ROUGH_SEAS.gyroThresholdRadPerSec,
            burstDurationMs = com.example.sensors.SeaStateProfile.ROUGH_SEAS.burstDurationMs
        )

        assertEquals(3, calmCfg.recommendedReadingCount)
        assertEquals(2, swellCfg.recommendedReadingCount)
        assertEquals(1, roughCfg.recommendedReadingCount)

        assertFalse(com.example.sensors.LifeboatAccuracyMath.evaluateBurstStillness(boatSamples, calmCfg).passed)
        assertTrue(com.example.sensors.LifeboatAccuracyMath.evaluateBurstStillness(boatSamples, swellCfg).passed)
        assertTrue(com.example.sensors.LifeboatAccuracyMath.evaluateBurstStillness(boatSamples, roughCfg).passed)
        assertEquals(
            com.example.sensors.SeaStateProfile.CALM_ASHORE,
            com.example.sensors.SeaStateProfile.fromCode("UNKNOWN")
        )
    }

    @Test
    fun cameraClockOffsetTrackerPassesThroughRealtimeAndIgnoresSingleStall() {
        val tracker = com.example.sensors.CameraClockOffsetTracker()
        val imuNowNs = 100_000_000_000L
        val realtimeCamNs = imuNowNs - 80_000_000L

        val aligned1 = tracker.alignToImuClock(realtimeCamNs, imuNowNs)
        assertEquals(realtimeCamNs, aligned1)
        assertFalse(tracker.isOffsetActive)
        assertEquals(0L, tracker.offsetNs)

        // Single stalled frame >2s behind on a confirmed REALTIME clock must not lock an offset.
        val stalledCamNs = imuNowNs - 2_500_000_000L
        val alignedStall = tracker.alignToImuClock(stalledCamNs, imuNowNs)
        assertEquals(stalledCamNs, alignedStall)
        assertFalse(tracker.isOffsetActive)
    }

    @Test
    fun cameraClockOffsetTrackerDetectsUnknownBaseTightensAndLooksBackInPoseBuffer() {
        val tracker = com.example.sensors.CameraClockOffsetTracker()
        val buffer = com.example.sensors.PoseHistoryBuffer(maxSamples = 64)
        val clockShiftNs = 3_600_000_000_000L // +1 hour offset between IMU and camera clocks
        val baseImuNs = 5_000_000_000_000L

        // Populate poses from t = 0..400 ms where altitude rises linearly by 1° per 100 ms.
        for (step in 0..8) {
            val tMs = step * 50L
            buffer.add(
                baseImuNs + tMs * 1_000_000L,
                com.example.sensors.BackCameraPose(
                    altitudeDeg = 40.0 + tMs / 100.0,
                    azimuthDeg = 180.0,
                    rollDeg = 0.0
                )
            )
        }

        // Frame 1: shutter at 120 ms, arrives at 200 ms (80 ms pipeline latency) on shifted clock base.
        val frame1CamNs = (baseImuNs + 120_000_000L) - clockShiftNs
        val frame1ImuNowNs = baseImuNs + 200_000_000L
        val aligned1 = tracker.alignToImuClock(frame1CamNs, frame1ImuNowNs)
        assertTrue(tracker.isOffsetActive)
        // offset = (clockShift + 80ms) - 65ms = clockShift + 15ms
        assertEquals(clockShiftNs + 15_000_000L, tracker.offsetNs)
        assertEquals(baseImuNs + 135_000_000L, aligned1)

        // Frame 2: faster frame, shutter at 200 ms, arrives at 250 ms (50 ms latency) -> tightens offset.
        val frame2CamNs = (baseImuNs + 200_000_000L) - clockShiftNs
        val frame2ImuNowNs = baseImuNs + 250_000_000L
        val aligned2 = tracker.alignToImuClock(frame2CamNs, frame2ImuNowNs)
        // offset tightens to (clockShift + 50ms) - 65ms = clockShift - 15ms
        assertEquals(clockShiftNs - 15_000_000L, tracker.offsetNs)
        assertEquals(baseImuNs + 185_000_000L, aligned2)

        // Frame 3: GC stall, shutter at 250 ms, arrives at 400 ms (150 ms latency) -> must NOT shift offset,
        // and must look back accurately in PoseHistoryBuffer instead of returning null.
        val frame3CamNs = (baseImuNs + 250_000_000L) - clockShiftNs
        val frame3ImuNowNs = baseImuNs + 400_000_000L
        val aligned3 = tracker.alignToImuClock(frame3CamNs, frame3ImuNowNs)
        assertEquals(clockShiftNs - 15_000_000L, tracker.offsetNs)
        assertEquals(baseImuNs + 235_000_000L, aligned3)

        val pose = buffer.sampleAt(aligned3)
        assertNotNull(pose)
        assertEquals(42.35, pose!!.altitudeDeg, 1e-6)
    }

    @Test
    fun cameraClockOffsetTrackerRelocksAfterDeepSleepDrift() {
        val tracker = com.example.sensors.CameraClockOffsetTracker()
        val initialShiftNs = 500_000_000_000L
        val imuNow1 = 2_000_000_000_000L
        val cam1 = (imuNow1 - 65_000_000L) - initialShiftNs
        tracker.alignToImuClock(cam1, imuNow1)
        assertEquals(initialShiftNs, tracker.offsetNs)

        // Simulate 10s deep-sleep divergence between monotonic camera clock and elapsedRealtime IMU clock.
        val postSleepShiftNs = initialShiftNs + 10_000_000_000L
        val imuNow2 = imuNow1 + 15_000_000_000L
        val cam2 = (imuNow2 - 65_000_000L) - postSleepShiftNs
        // 1st mismatched frame keeps previous offset awaiting confirmation.
        tracker.alignToImuClock(cam2, imuNow2)
        assertEquals(initialShiftNs, tracker.offsetNs)

        // 2nd consecutive mismatched frame re-locks onto the new post-sleep offset.
        val cam3 = (imuNow2 + 33_000_000L - 65_000_000L) - postSleepShiftNs
        val aligned3 = tracker.alignToImuClock(cam3, imuNow2 + 33_000_000L)
        assertEquals(postSleepShiftNs, tracker.offsetNs)
        assertEquals(imuNow2 + 33_000_000L - 65_000_000L, aligned3)

        // Verify reset clears locked offset.
        tracker.reset()
        assertFalse(tracker.isOffsetActive)
        assertEquals(0L, tracker.offsetNs)
    }
}


