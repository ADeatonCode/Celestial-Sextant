package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import com.example.navigation.CelestialFixSolver
import kotlin.math.abs
import org.junit.Assert.assertEquals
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
}
