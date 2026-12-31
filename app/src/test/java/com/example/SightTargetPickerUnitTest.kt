package com.example

import com.example.almanac.AlmanacEngine
import com.example.almanac.BodyCategory
import com.example.almanac.CelestialBody
import com.example.ui.SkyOverlayBody
import com.example.ui.components.ReassignBodyCandidate
import com.example.ui.components.filterAndSortCatalogBodies
import com.example.ui.components.parseManualSightEntry
import com.example.ui.components.sortReassignCandidates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SightTargetPickerUnitTest {

    @Test
    fun sortReassignCandidatesPlacesAboveHorizonAheadOfCloserBelowHorizonBody() {
        val belowHorizonBody = CelestialBody(
            id = "BELOW",
            englishName = "BelowStar",
            frenchName = "BelowStar",
            category = BodyCategory.NAVIGATIONAL_STAR,
            magnitude = 1.0
        )
        val visibleBody = CelestialBody(
            id = "VISIBLE",
            englishName = "VisibleStar",
            frenchName = "VisibleStar",
            category = BodyCategory.NAVIGATIONAL_STAR,
            magnitude = 1.2
        )
        val sorted = sortReassignCandidates(
            listOf(
                ReassignBodyCandidate(
                    body = belowHorizonBody,
                    hcDeg = -2.5,
                    znDeg = 180.0,
                    angularSepDeg = 1.2,
                    deltaAltDeg = 1.2
                ),
                ReassignBodyCandidate(
                    body = visibleBody,
                    hcDeg = 18.0,
                    znDeg = 185.0,
                    angularSepDeg = 4.8,
                    deltaAltDeg = 4.0
                )
            )
        )
        assertEquals("VISIBLE", sorted.first().body.id)
        assertEquals("BELOW", sorted.last().body.id)
    }

    @Test
    fun filterAndSortCatalogBodiesSearchesAll64CnObjectsAndRespectsHorizonAndSort() {
        assertEquals(64, AlmanacEngine.catalog.size)
        val vega = AlmanacEngine.bodyById("VEGA")
        val sirius = AlmanacEngine.bodyById("SIRIUS")
        val polaris = AlmanacEngine.bodyById("POLARIS")
        val hcMap = mapOf(
            vega.id to 32.0,
            sirius.id to -10.0,
            polaris.id to 41.0
        )
        val overlayMap = mapOf(
            vega.id to SkyOverlayBody(
                id = vega.id,
                displayName = vega.englishName,
                hcDeg = 32.0,
                apparentAltDeg = 32.0,
                znDeg = 90.0,
                magnitude = vega.magnitude,
                angularDiameterArcMin = 0.0,
                isDisk = false,
                isSelectedTarget = false,
                angularDistanceDeg = 8.0
            ),
            polaris.id to SkyOverlayBody(
                id = polaris.id,
                displayName = polaris.englishName,
                hcDeg = 41.0,
                apparentAltDeg = 41.0,
                znDeg = 0.0,
                magnitude = polaris.magnitude,
                angularDiameterArcMin = 0.0,
                isDisk = false,
                isSelectedTarget = false,
                angularDistanceDeg = 2.5
            )
        )

        // Default "In Sky" sorted by Closest puts Polaris ahead of brighter Vega.
        val inSkyClosest = filterAndSortCatalogBodies(
            catalog = AlmanacEngine.catalog,
            visibleHcById = hcMap,
            overlayById = overlayMap,
            query = "",
            includeBelowHorizon = false,
            sortByClosest = true
        )
        assertEquals(listOf("POLARIS", "VEGA"), inSkyClosest.map { it.id })

        // Searching by catalog # finds below-horizon Sirius even with includeBelowHorizon = false.
        val byNumber = filterAndSortCatalogBodies(
            catalog = AlmanacEngine.catalog,
            visibleHcById = hcMap,
            overlayById = overlayMap,
            query = "#18",
            includeBelowHorizon = false,
            sortByClosest = true
        )
        assertEquals(listOf("SIRIUS"), byNumber.map { it.id })
    }

    @Test
    fun parseManualSightEntryValidatesRangesAndComputesSignedCoordinates() {
        val (valid, err) = parseManualSightEntry(
            name = "Mercury",
            ghaDegText = "245",
            ghaMinText = "30.0",
            decDegText = "12",
            decMinText = "15.0",
            decIsSouth = true
        )
        assertNull(err)
        assertNotNull(valid)
        assertEquals("Mercury", valid!!.bodyName)
        assertEquals(245.5, valid.ghaDeg, 1e-6)
        assertEquals(-12.25, valid.decDeg, 1e-6)

        val (badBlank, errBlank) = parseManualSightEntry("", "10", "0", "5", "0", false)
        assertNull(badBlank)
        assertTrue(errBlank!!.contains("name", ignoreCase = true))

        val (badGha, errGha) = parseManualSightEntry("Comet", "365", "0", "5", "0", false)
        assertNull(badGha)
        assertNotNull(errGha)

        val (badDec, errDec) = parseManualSightEntry("Comet", "10", "0", "90", "5.0", false)
        assertNull(badDec)
        assertNotNull(errDec)
    }
}
