package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.navigation.LimbDisplay
import com.example.ui.components.LimbLabel
import com.example.ui.theme.CelestialSextantTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LimbDisplayComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun hudAndFixLabelsRenderInNightMode() {
        composeTestRule.setContent {
            CelestialSextantTheme(nightVisionRed = true) {
                LimbLabel(
                    label = LimbDisplay.liveSightLabel(true, "LOWER"),
                    testTag = "hud_limb_label"
                )
                LimbLabel(
                    label = LimbDisplay.savedSightLabel("SUN", "UPPER", "MANUAL"),
                    testTag = "sight_limb_manual"
                )
                LimbLabel(
                    label = LimbDisplay.savedSightLabel("SIRIUS", "CENTER", "ABA"),
                    testTag = "sight_limb_star"
                )
                LimbLabel(
                    label = LimbDisplay.savedSightLabel("MOON", "", "ABA"),
                    testTag = "sight_limb_legacy"
                )
            }
        }
        composeTestRule.onNodeWithTag("hud_limb_label").assertIsDisplayed()
        composeTestRule.onNodeWithText("LL").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sight_limb_manual").assertIsDisplayed()
        composeTestRule.onNodeWithText("UL").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sight_limb_legacy").assertIsDisplayed()
        composeTestRule.onNodeWithText("—").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sight_limb_star").assertDoesNotExist()
    }
}
