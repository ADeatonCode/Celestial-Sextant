package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.BodyCategory
import com.example.almanac.ConstellationCatalog
import com.example.almanac.StarMapMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StarMapUnitTest {

    @Test
    fun allNavigationalStarsHaveConstellationMappingsAndValidEdges() {
        val navStars = AlmanacEngine.catalog.filter { it.category == BodyCategory.NAVIGATIONAL_STAR }
        assertEquals(58, navStars.size) // Polaris + 57 selected stars
        navStars.forEach { star ->
            assertNotNull("Missing constellation for ${star.id}", ConstellationCatalog.constellationForBody(star))
        }
        ConstellationCatalog.constellations.forEach { def ->
            assertTrue("Constellation ${def.id} has no stars", def.stars.isNotEmpty())
            assertTrue("Constellation ${def.id} labelIndex out of bounds", def.labelIndex in def.stars.indices)
            def.edges.forEach { (a, b) ->
                assertTrue("${def.id} edge start $a out of bounds", a in def.stars.indices)
                assertTrue("${def.id} edge end $b out of bounds", b in def.stars.indices)
            }
        }
    }

    @Test
    fun projectAltAzMapsZenithCardinalsAndHeadingRotationCorrectly() {
        val zenith = StarMapMath.projectAltAz(altDeg = 90.0, azDeg = 123.0, topAzimuthDeg = 0.0)
        assertEquals(0f, zenith.x, 1e-4f)
        assertEquals(0f, zenith.y, 1e-4f)

        val north = StarMapMath.projectAltAz(altDeg = 0.0, azDeg = 0.0, topAzimuthDeg = 0.0)
        assertEquals(0f, north.x, 1e-4f)
        assertEquals(-1f, north.y, 1e-4f)

        val east = StarMapMath.projectAltAz(altDeg = 0.0, azDeg = 90.0, topAzimuthDeg = 0.0)
        assertEquals(1f, east.x, 1e-4f)
        assertEquals(0f, east.y, 1e-4f)

        // When facing East (topAzimuthDeg = 90°), East moves straight up to (0, -1).
        val eastAhead = StarMapMath.projectAltAz(altDeg = 0.0, azDeg = 90.0, topAzimuthDeg = 90.0)
        assertEquals(0f, eastAhead.x, 1e-4f)
        assertEquals(-1f, eastAhead.y, 1e-4f)
    }

    @Test
    fun projectConstellationsShowsUrsaMinorHighInNorthernSky() {
        val projected = StarMapMath.projectConstellations(
            ghaAriesDeg = 100.0,
            latDeg = 40.0,
            lonDeg = -74.0,
            topAzimuthDeg = 0.0
        )
        val umi = projected.firstOrNull { it.id == "UMI" }
        assertNotNull("Ursa Minor should be visible at 40°N", umi)
        // Polaris vertex (index 0) should be close to observer latitude ~40° altitude.
        assertEquals(40.0, umi!!.vertices[0].altDeg, 1.5)
    }

    @Test
    fun findTappedBodyIdPicksClosestInsideRadiusAndIgnoresEmptySky() {
        val points = listOf(
            "VEGA" to Pair(100f, 100f),
            "ALTAIR" to Pair(125f, 100f)
        )
        assertEquals("VEGA", StarMapMath.findTappedBodyId(105f, 102f, points, hitRadiusPx = 40f))
        assertEquals("ALTAIR", StarMapMath.findTappedBodyId(122f, 101f, points, hitRadiusPx = 40f))
        assertNull(StarMapMath.findTappedBodyId(300f, 300f, points, hitRadiusPx = 40f))
    }
}
