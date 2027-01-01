package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.ObservedLimb
import com.example.navigation.SextantAutomation
import com.example.sensors.PhoneLocationState
import com.example.sensors.STANDARD_GRAVITY_MPS2
import com.example.sensors.SeaStateProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SextantAutomationUnitTest {

    @Test
    fun cameraSunAndMoonLimbComesFromOpticalLockAndStarsStayCenter() {
        val sun = AlmanacEngine.bodyById("SUN")
        val moon = AlmanacEngine.bodyById("MOON")
        val sirius = AlmanacEngine.bodyById("SIRIUS")
        assertEquals(ObservedLimb.LOWER, SextantAutomation.cameraLimbFromLock(sun, "LOWER"))
        assertEquals(ObservedLimb.UPPER, SextantAutomation.cameraLimbFromLock(moon, "UPPER"))
        assertNull(SextantAutomation.cameraLimbFromLock(sun, null))
        assertEquals(ObservedLimb.CENTER, SextantAutomation.cameraLimbFromLock(sirius, null))
    }

    @Test
    fun gpsClockCorrectionUsesGpsMinusSystemClockAndManualOnlyWithoutGps() {
        val gps = PhoneLocationState(
            available = true,
            gpsTimeMs = 1_000_400L,
            clockOffsetMs = 400L
        )
        val gpsCorr = SextantAutomation.resolveClockCorrection(gps, manualClockErrorSec = 9.0)
        assertEquals(400L, gpsCorr.correctionMs)
        assertEquals("gps", gpsCorr.source)
        assertEquals(1_000_400L, SextantAutomation.applyClockCorrection(1_000_000L, gpsCorr.correctionMs))

        val noGps = PhoneLocationState(available = false)
        val manual = SextantAutomation.resolveClockCorrection(noGps, manualClockErrorSec = -2.5)
        assertEquals(-2500L, manual.correctionMs)
        assertEquals("manual", manual.source)
    }

    @Test
    fun seaStateAutoSelectsFromMeasuredMotion() {
        val g = STANDARD_GRAVITY_MPS2
        assertEquals(
            SeaStateProfile.CALM_ASHORE,
            SextantAutomation.selectSeaState(g + 0.02, 0.01)
        )
        assertEquals(
            SeaStateProfile.MODERATE_SWELL,
            SextantAutomation.selectSeaState(g + 0.25, 0.05)
        )
        assertEquals(
            SeaStateProfile.ROUGH_SEAS,
            SextantAutomation.selectSeaState(g + 0.90, 0.20)
        )
    }

    @Test
    fun silentSanFranciscoDefaultIsRejectedUntilTypedOrGps() {
        val noGps = PhoneLocationState(available = false)
        assertNull(
            SextantAutomation.resolveAssumedPosition(
                phoneLoc = noGps,
                typedLatDeg = 37.7749,
                typedLonDeg = -122.4194,
                typedPositionSet = false
            )
        )
        val typed = SextantAutomation.resolveAssumedPosition(
            phoneLoc = noGps,
            typedLatDeg = 21.3,
            typedLonDeg = -157.8,
            typedPositionSet = true
        )
        assertEquals(21.3, typed!!.latDeg, 1e-6)
        assertEquals("typed", typed.source)

        val gps = PhoneLocationState(available = true, latitude = 10.0, longitude = 20.0)
        val fromGps = SextantAutomation.resolveAssumedPosition(
            phoneLoc = gps,
            typedLatDeg = 37.7749,
            typedLonDeg = -122.4194,
            typedPositionSet = false
        )
        assertEquals(10.0, fromGps!!.latDeg, 1e-6)
        assertEquals("gps", fromGps.source)
        assertTrue(SextantAutomation.isLegacySanFranciscoDefault(37.7749, -122.4194))
        assertFalse(SextantAutomation.isLegacySanFranciscoDefault(21.3, -157.8))
    }

    @Test
    fun nightModeFollowsSunAltitudeAndArHidesWhenLocked() {
        assertTrue(SextantAutomation.nightVisionFromSunAltitude(-2.0, localHour = 12))
        assertFalse(SextantAutomation.nightVisionFromSunAltitude(15.0, localHour = 22))
        assertTrue(SextantAutomation.showArLabels(isSlewing = true, opticalLocked = false, capturing = false))
        assertFalse(SextantAutomation.showArLabels(isSlewing = true, opticalLocked = true, capturing = false))
        assertFalse(SextantAutomation.showArLabels(isSlewing = true, opticalLocked = false, capturing = true))
        assertTrue(SextantAutomation.aeLockForTarget("SUN", abaInProgress = false, abaBodyId = null))
        assertFalse(SextantAutomation.aeLockForTarget("SIRIUS", abaInProgress = false, abaBodyId = null))
    }
}
