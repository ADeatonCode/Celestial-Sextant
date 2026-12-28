package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.HelpScreen
import com.example.ui.theme.CelestialSextantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun appMetadataAndSixNavigationTabsArePresent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Celestial Sextant", context.getString(R.string.app_name))
        assertEquals(6, SextantTab.entries.size)
        assertTrue(SextantTab.entries.any { it == SextantTab.ALIGN && it.label == "Align" })
        assertTrue(SextantTab.entries.any { it == SextantTab.GUIDE && it.label == "Guide" })
    }

    @Test
    fun helpScreenRendersAndChapterFiltersWork() {
        composeTestRule.setContent {
            CelestialSextantTheme(nightVisionRed = false) {
                HelpScreen()
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("help_manual_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("help_chip_quick_start").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("help_chip_all").performClick()
        composeTestRule.waitForIdle()
    }
}
