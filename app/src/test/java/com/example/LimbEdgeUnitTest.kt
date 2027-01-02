package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import com.example.almanac.ObservedLimb
import com.example.navigation.SextantAutomation
import com.example.sensors.LimbEdgeDetector
import com.example.sensors.LimbEdgeFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class LimbEdgeUnitTest {

    @Test
    fun semiDiameterSignAndMagnitudeForSunAndMoonIncludingAugmentation() {
        val epochMs = 1_797_254_400_000L
        val sun = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), epochMs, AlmanacStandard.USNO)
        val moon = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MOON"), epochMs, AlmanacStandard.USNO)
        val hs = 40.0

        val sunLl = AlmanacEngine.correctAltitude(hs, ObservedLimb.LOWER, sun, AlmanacStandard.USNO, 0.0, 0.0, true)
        val sunUl = AlmanacEngine.correctAltitude(hs, ObservedLimb.UPPER, sun, AlmanacStandard.USNO, 0.0, 0.0, true)
        val sunCtr = AlmanacEngine.correctAltitude(hs, ObservedLimb.CENTER, sun, AlmanacStandard.USNO, 0.0, 0.0, true)
        assertTrue(sunLl.semiDiameterArcMin > 15.0)
        assertEquals(sunLl.semiDiameterArcMin, -sunUl.semiDiameterArcMin, 1e-6)
        assertEquals(0.0, sunCtr.semiDiameterArcMin, 1e-9)
        assertEquals(sunLl.observedAltDeg - sunUl.observedAltDeg, 2.0 * sun.semiDiameterArcMin / 60.0, 0.02)

        val moonLl = AlmanacEngine.correctAltitude(hs, ObservedLimb.LOWER, moon, AlmanacStandard.USNO, 0.0, 0.0, true)
        val moonUl = AlmanacEngine.correctAltitude(hs, ObservedLimb.UPPER, moon, AlmanacStandard.USNO, 0.0, 0.0, true)
        val augmented = AlmanacEngine.computeMoonSemiDiameterDeg(moon.horizontalParallaxArcMin / 60.0, moonLl.apparentAltDeg) * 60.0
        assertEquals(augmented, moonLl.semiDiameterArcMin, 0.05)
        assertEquals(moonLl.semiDiameterArcMin, -moonUl.semiDiameterArcMin, 1e-6)
        assertTrue(moonLl.semiDiameterArcMin > moon.semiDiameterArcMin)
        assertTrue(moonLl.parallaxArcMin > 0.0)
    }

    @Test
    fun sunDefaultsToLowerLimbAndMoonPicksLitLimbFromPhase() {
        val lower = LimbEdgeFit(ObservedLimb.LOWER, 10f, 20f, 40.0, 0.2, true)
        val upper = LimbEdgeFit(ObservedLimb.UPPER, 10f, 4f, 38.0, 0.2, true)
        val sun = LimbEdgeDetector.chooseLimb("SUN", lower, upper, null, 1.0)
        assertEquals(ObservedLimb.LOWER, sun.limb)

        val sunUpperOnly = LimbEdgeDetector.chooseLimb("SUN", lower.copy(reliable = false), upper, null, 1.0)
        assertEquals(ObservedLimb.UPPER, sunUpperOnly.limb)

        val moonLower = LimbEdgeDetector.chooseLimb("MOON", lower, upper, ObservedLimb.LOWER, 0.4)
        assertEquals(ObservedLimb.LOWER, moonLower.limb)
        val moonUpper = LimbEdgeDetector.chooseLimb("MOON", lower, upper, ObservedLimb.UPPER, 0.4)
        assertEquals(ObservedLimb.UPPER, moonUpper.limb)
        val moonNeither = LimbEdgeDetector.chooseLimb("MOON", lower, upper, null, 0.4)
        assertNull(moonNeither.limb)

        val epochMs = 1_797_254_400_000L
        val illum = AlmanacEngine.moonIllumination(epochMs, 21.3, -157.8)
        assertTrue(illum.illuminatedFraction in 0.0..1.0)
        assertTrue(illum.brightLimbPositionAngleDeg in 0.0..360.0)
    }

    @Test
    fun syntheticDiskEdgesAreFoundAtSubpixelAndAfter180Flip() {
        val w = 96
        val h = 96
        val cx = 48.0f
        val cy = 47.35f
        val radius = 14.4f
        val upright = LimbEdgeDetector.renderSyntheticDisk(
            width = w, height = h, cx = cx, cy = cy, radius = radius,
            skyUpX = 0f, skyUpY = -1f, litDirX = 0f, litDirY = -1f, crescent = false
        )
        val up = LimbEdgeDetector.detect(
            upright, w, h, cx, cy, 28f, 0f, -1f, radius.toDouble(), "SUN"
        )
        assertTrue("up reject=${up.rejectReason} r=${up.diskRadiusPx} lower=${up.lower} upper=${up.upper}", up.reliable)
        assertEquals(ObservedLimb.LOWER, up.chosenLimb)
        assertEquals(cy + radius, up.lower!!.imgY, 0.10f)
        assertEquals(cy - radius, up.upper!!.imgY, 0.10f)

        val flipped = LimbEdgeDetector.renderSyntheticDisk(
            width = w, height = h, cx = cx, cy = cy, radius = radius,
            skyUpX = 0f, skyUpY = 1f, litDirX = 0f, litDirY = 1f, crescent = false
        )
        val flip = LimbEdgeDetector.detect(
            flipped, w, h, cx, cy, 28f, 0f, 1f, radius.toDouble(), "SUN"
        )
        assertTrue(flip.reliable)
        assertEquals(ObservedLimb.LOWER, flip.chosenLimb)
        // After 180° roll, sky-up is +Y, so the physical lower limb is toward -Y.
        assertEquals(cy - radius, flip.lower!!.imgY, 0.10f)
        assertEquals(cy + radius, flip.upper!!.imgY, 0.10f)
    }

    @Test
    fun crescentMoonCentroidIsBiasedButLitLimbEdgeIsCorrect() {
        val w = 96
        val h = 96
        val cx = 48.0f
        val cy = 48.0f
        val radius = 16.0f
        val image = LimbEdgeDetector.renderSyntheticDisk(
            width = w, height = h, cx = cx, cy = cy, radius = radius,
            skyUpX = 0f, skyUpY = -1f,
            litDirX = 0f, litDirY = 1f, // lit toward image bottom = physical lower when upright
            crescent = true
        )
        val centroid = com.example.sensors.OpticalOffsetMath.detectBrightCentroid(
            image, w, h, cx, cy, 28f, 18, 12.0
        )
        assertNotNull(centroid)
        val centroidBias = abs(centroid!!.imgY - cy)
        assertTrue("centroid should be pulled toward the lit crescent", centroidBias > 2.0)

        val det = LimbEdgeDetector.detect(
            image, w, h, cx, cy, 30f, 0f, -1f, radius.toDouble(), "MOON",
            moonLitLimb = ObservedLimb.LOWER,
            moonIlluminatedFraction = 0.35
        )
        assertTrue("crescent reject=${det.rejectReason} r=${det.diskRadiusPx} lower=${det.lower}", det.reliable)
        assertEquals(ObservedLimb.LOWER, det.chosenLimb)
        assertEquals(cy + radius, det.chosenY, 0.10f)
        assertTrue(abs(det.chosenY - centroid.imgY) > 2.0)
    }

    @Test
    fun abaFlipKeepsSamePhysicalLimbAndUnreliableEdgeIsRejectedWithoutHo() {
        val lower = LimbEdgeFit(ObservedLimb.LOWER, 10f, 20f, 40.0, 0.2, true)
        val upper = LimbEdgeFit(ObservedLimb.UPPER, 10f, 4f, 38.0, 0.2, true)
        val shotA = LimbEdgeDetector.chooseLimb("SUN", lower, upper, null, 1.0).limb
        val shotB = LimbEdgeDetector.chooseLimb("SUN", lower, upper, null, 1.0).limb
        val shotAPrime = LimbEdgeDetector.chooseLimb("SUN", lower, upper, null, 1.0).limb
        assertEquals(ObservedLimb.LOWER, shotA)
        assertEquals(shotA, shotB)
        assertEquals(shotA, shotAPrime)

        val w = 64
        val h = 64
        val blank = ByteArray(w * h) { 10 }
        val rejected = LimbEdgeDetector.detect(
            blank, w, h, 32f, 32f, 20f, 0f, -1f, 12.0, "SUN"
        )
        assertFalse(rejected.reliable)
        assertNull(rejected.chosenLimb)
        assertNotNull(rejected.rejectReason)

        val lock = com.example.sensors.OpticalLockState(
            enabled = true,
            isLocked = true,
            confidence = 0.9f,
            timestampMs = 1000L,
            lockedBodyId = "SUN",
            limbDetected = false,
            chosenLimb = null,
            limbRejectReason = rejected.rejectReason
        )
        assertFalse(
            com.example.ui.capture.SightCaptureMath.isOpticalLockFrameUsable(lock, 1100L, 0L)
        )
        assertNull(SextantAutomation.cameraLimbFromLock(AlmanacEngine.bodyById("SUN"), lock.chosenLimb))
        val msg = SextantAutomation.limbRejectMessage("SUN", rejected.rejectReason)
        assertTrue(msg.contains("Sun limb not found"))
        assertTrue(msg.contains("re-center"))
    }
}
