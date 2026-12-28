package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.AlmanacStandard
import java.time.Instant
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tight regression tests verifying AlmanacEngine ephemerides against published
 * Nautical Almanac / USNO daily page values.
 *
 * Measured tolerances reflect the underlying models in AlmanacEngine:
 * - Aries GAST, Sun Dec, Moon GHA/Dec/HP, Vega, Mars: ~0.01' - 0.15'
 * - Sun GHA near perihelion (Meeus Ch. 25 simplified perturbations): <= 0.5'
 * - Jupiter / Saturn (Standish Table 1 mean elements without short-period
 *   mutual perturbations): <= 3.5' / 5.0' GHA, <= 0.6' / 2.0' Dec
 */
class AlmanacRegressionUnitTest {

    private fun dm(deg: Int, min: Double): Double = deg + min / 60.0

    private fun angularDeltaArcMin(actualDeg: Double, expectedDeg: Double): Double {
        var d = (actualDeg - expectedDeg) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d * 60.0
    }

    private fun assertAngleWithinArcMin(
        label: String,
        expectedDeg: Double,
        actualDeg: Double,
        toleranceArcMin: Double
    ) {
        val diffArcMin = angularDeltaArcMin(actualDeg, expectedDeg)
        assertEquals(
            "$label (err=${String.format(java.util.Locale.US, "%+.3f'", diffArcMin)}, tol=±$toleranceArcMin')",
            0.0,
            diffArcMin,
            toleranceArcMin
        )
    }

    @Test
    fun nauticalAlmanac2025Jan01At0000UtcMatchesPublishedTables() {
        val epochMs = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()

        val sun = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), epochMs, AlmanacStandard.USNO)
        val moon = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MOON"), epochMs, AlmanacStandard.USNO)
        val venus = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("VENUS"), epochMs, AlmanacStandard.USNO)
        val mars = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("MARS"), epochMs, AlmanacStandard.USNO)
        val jupiter = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("JUPITER"), epochMs, AlmanacStandard.USNO)
        val saturn = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SATURN"), epochMs, AlmanacStandard.USNO)
        val sirius = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SIRIUS"), epochMs, AlmanacStandard.USNO)
        val vega = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("VEGA"), epochMs, AlmanacStandard.USNO)

        // First Point of Aries, Sun, and Moon (published 2025 Nautical Almanac, Jan 1 00:00 UT)
        assertAngleWithinArcMin("Aries GHA 2025-01-01 00h", dm(100, 54.0), sun.ghaAriesDeg, 0.10)
        assertAngleWithinArcMin("Sun GHA 2025-01-01 00h", dm(179, 8.4), sun.ghaDeg, 0.50)
        assertAngleWithinArcMin("Sun Dec 2025-01-01 00h", -dm(22, 59.9), sun.decDeg, 0.15)
        assertAngleWithinArcMin("Moon GHA 2025-01-01 00h", dm(164, 13.2), moon.ghaDeg, 0.15)
        assertAngleWithinArcMin("Moon Dec 2025-01-01 00h", -dm(25, 51.6), moon.decDeg, 0.15)
        assertEquals("Moon HP 2025-01-01 00h", 57.4, moon.horizontalParallaxArcMin, 0.10)

        // Shared 2025 Star Data
        assertAngleWithinArcMin("Sirius SHA 2025-01-01", dm(258, 26.3), sirius.shaDeg!!, 0.50)
        assertAngleWithinArcMin("Sirius Dec 2025-01-01", -dm(16, 44.8), sirius.decDeg, 0.35)
        assertAngleWithinArcMin("Vega SHA 2025-01-01", dm(80, 33.7), vega.shaDeg!!, 0.15)
        assertAngleWithinArcMin("Vega Dec 2025-01-01", dm(38, 48.3), vega.decDeg, 0.15)

        // Navigational Planets (2025 Nautical Almanac daily page; Standish mean elements without double aberration)
        assertAngleWithinArcMin("Venus GHA 2025-01-01 00h", dm(130, 30.3), venus.ghaDeg, 0.50)
        assertAngleWithinArcMin("Venus Dec 2025-01-01 00h", -dm(13, 35.2), venus.decDeg, 0.25)
        assertAngleWithinArcMin("Mars GHA 2025-01-01 00h", dm(335, 46.4), mars.ghaDeg, 0.25)
        assertAngleWithinArcMin("Mars Dec 2025-01-01 00h", dm(23, 32.7), mars.decDeg, 0.15)
        assertAngleWithinArcMin("Jupiter GHA 2025-01-01 00h", dm(29, 1.0), jupiter.ghaDeg, 3.5)
        assertAngleWithinArcMin("Jupiter Dec 2025-01-01 00h", dm(21, 47.2), jupiter.decDeg, 0.6)
        assertAngleWithinArcMin("Saturn GHA 2025-01-01 00h", dm(114, 23.0), saturn.ghaDeg, 5.0)
        assertAngleWithinArcMin("Saturn Dec 2025-01-01 00h", -dm(7, 55.0), saturn.decDeg, 2.0)
    }

    @Test
    fun solstice2026Dec21PeakDeclinationMatchesPublishedUsnoValue() {
        // 2026 December solstice peak: 2026-12-21 20:50:22 UTC
        val peakMs = Instant.parse("2026-12-21T20:50:22Z").toEpochMilli()
        val noonMs = Instant.parse("2026-12-21T12:00:00Z").toEpochMilli()
        val sunPeak = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), peakMs, AlmanacStandard.USNO)
        val sunNoon = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), noonMs, AlmanacStandard.USNO)
        val sunImcce = AlmanacEngine.computeEphemeris(AlmanacEngine.bodyById("SUN"), noonMs, AlmanacStandard.IMCCE)

        // At exact solstice peak, Sun Dec reaches -23° 26.2' (mean obliquity minus nutation)
        assertAngleWithinArcMin("Sun Dec 2026 solstice peak", -dm(23, 26.2), sunPeak.decDeg, 0.15)
        // d-rate crosses zero right at the solstice peak
        assertEquals("Sun d-rate at solstice peak should be ~0'/hr", 0.0, abs(sunPeak.dCorrectionArcMinPerHr), 0.10)
        assertEquals(sunNoon.decDeg, sunImcce.decDeg, 1e-6)
    }

    @Test
    fun nauticalAlmanac2001July15MatchesPublishedValuesWithinSubArcMinute() {
        val sunEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("SUN"),
            Instant.parse("2001-07-15T14:15:37Z").toEpochMilli(),
            AlmanacStandard.USNO
        )
        val moonEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("MOON"),
            Instant.parse("2001-07-15T14:20:21Z").toEpochMilli(),
            AlmanacStandard.USNO
        )
        val denebEp = AlmanacEngine.computeEphemeris(
            AlmanacEngine.bodyById("DENEB"),
            Instant.parse("2001-07-15T08:31:24Z").toEpochMilli(),
            AlmanacStandard.USNO
        )

        assertAngleWithinArcMin("Sun GHA 2001-07-15 14:15:37", dm(32, 24.9), sunEp.ghaDeg, 0.15)
        assertAngleWithinArcMin("Sun Dec 2001-07-15 14:15:37", dm(21, 27.2), sunEp.decDeg, 0.15)
        assertAngleWithinArcMin("Moon GHA 2001-07-15 14:20:21", dm(105, 19.2), moonEp.ghaDeg, 0.20)
        assertAngleWithinArcMin("Moon Dec 2001-07-15 14:20:21", dm(12, 13.2), moonEp.decDeg, 0.20)
        assertEquals("Moon HP 2001-07-15 14:20:21", 56.8, moonEp.horizontalParallaxArcMin, 0.10)
        assertAngleWithinArcMin("Deneb GHA 2001-07-15 08:31:24", dm(110, 44.2), denebEp.ghaDeg, 0.15)
        assertAngleWithinArcMin("Deneb SHA 2001-07-15 08:31:24", dm(49, 37.5), denebEp.shaDeg!!, 0.15)
        assertAngleWithinArcMin("Deneb Dec 2001-07-15 08:31:24", dm(45, 17.1), denebEp.decDeg, 0.15)
    }
}
