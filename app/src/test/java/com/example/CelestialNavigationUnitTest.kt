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
}
