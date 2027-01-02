package com.example

import com.example.navigation.LimbDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimbDisplayUnitTest {

    @Test
    fun hudShowsAutoPickedSunAndMoonLimbsAndHidesStars() {
        assertEquals("LL", LimbDisplay.liveSightLabel(true, "LOWER"))
        assertEquals("UL", LimbDisplay.liveSightLabel(true, "UPPER"))
        assertEquals("UL", LimbDisplay.liveSightLabel(true, "UPPER")) // Sun UL fallback
        assertEquals("LL", LimbDisplay.liveSightLabel(true, "LOWER")) // Moon lit lower limb
        assertNull(LimbDisplay.liveSightLabel(false, "LOWER"))
        assertNull(LimbDisplay.liveSightLabel(false, null))
        assertNull(LimbDisplay.liveSightLabel(true, null))
    }

    @Test
    fun flippedBShotKeepsTheLockedPhysicalLimb() {
        val shotA = LimbDisplay.liveSightLabel(
            hasDiskLimb = true,
            chosenLimbCode = "LOWER",
            lockedLimbCode = null,
            abaInProgress = false
        )
        val shotB = LimbDisplay.liveSightLabel(
            hasDiskLimb = true,
            chosenLimbCode = "UPPER",
            lockedLimbCode = "LOWER",
            abaInProgress = true
        )
        assertEquals("LL", shotA)
        assertEquals("LL", shotB)
        assertEquals(" • LL", LimbDisplay.abaPromptSuffix(shotB))
        assertEquals("", LimbDisplay.abaPromptSuffix(null))
    }

    @Test
    fun fixPageLabelsCameraManualAndMissingLimbs() {
        assertEquals("LL", LimbDisplay.savedSightLabel("SUN", "LOWER", "ABA"))
        assertEquals("UL", LimbDisplay.savedSightLabel("MOON", "UPPER", "ABA"))
        assertEquals("LL", LimbDisplay.savedSightLabel("SUN", "LOWER", "MANUAL"))
        assertEquals("UL", LimbDisplay.savedSightLabel("SUN", "UPPER", "MANUAL"))
        assertEquals("CTR", LimbDisplay.savedSightLabel("MOON", "CENTER", "MANUAL"))
        assertNull(LimbDisplay.savedSightLabel("SIRIUS", "CENTER", "ABA"))
        assertEquals("—", LimbDisplay.savedSightLabel("SUN", "", "ABA"))
        assertEquals("—", LimbDisplay.savedSightLabel("MOON", "UNKNOWN", null))
        assertEquals("Sun LL", LimbDisplay.bodyTitle("Sun", "SUN", "LOWER", "ABA"))
        assertEquals("Sirius", LimbDisplay.bodyTitle("Sirius", "SIRIUS", "CENTER", "ABA"))
        assertEquals("Moon —", LimbDisplay.bodyTitle("Moon", "MOON", "", "ABA"))
    }
}
