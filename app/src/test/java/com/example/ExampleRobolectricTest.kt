package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.HelpScreen
import com.example.ui.theme.CelestialSextantTheme
import kotlinx.coroutines.flow.firstOrNull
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

    @Test
    fun localOfflineSightStorePersistsFixesAndSightsAcrossRestarts() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = java.io.File(context.cacheDir, "test_offline_${System.nanoTime()}.json")
        try {
            val store1 = com.example.data.LocalOfflineSightStore(tempFile)
            val fixId = store1.createFixSession(
                com.example.data.FixSessionRecord(
                    name = "Mid-Ocean Night",
                    assumedLatDeg = 28.5,
                    assumedLonDeg = -135.2
                )
            ).getOrThrow()
            val saved = store1.saveSightWithStatus(
                com.example.data.SightRecord(
                    fixId = fixId,
                    bodyId = "SIRIUS",
                    bodyName = "Sirius",
                    limb = "CENTER",
                    observedAtEpochMs = 1_798_000_000_000L,
                    sextantAltDeg = 41.25,
                    observedAltDeg = 41.22,
                    azimuthDeg = 162.4,
                    captureMode = "ABA",
                    confidenceTier = "HIGH",
                    deltaFlipArcMin = 2.1
                )
            ).getOrThrow()
            assertTrue(!saved.syncedToServer)

            // Re-open from disk simulating app restart days later with no internet.
            val store2 = com.example.data.LocalOfflineSightStore(tempFile)
            val fixes = store2.observeFixSessions("offline_local").firstOrNull() ?: emptyList()
            val sights = store2.observeSights("offline_local").firstOrNull() ?: emptyList()
            assertEquals(1, fixes.size)
            assertEquals("Mid-Ocean Night", fixes.first().name)
            assertEquals(1, sights.size)
            assertEquals("SIRIUS", sights.first().bodyId)
            assertEquals(fixId, sights.first().fixId)
            assertEquals(2.1, sights.first().deltaFlipArcMin!!, 1e-4)

            // Deleting fix keeps sights intact as unassigned.
            store2.deleteFixSession(fixId).getOrThrow()
            val remainingSights = store2.observeSights("offline_local").firstOrNull() ?: emptyList()
            assertEquals(1, remainingSights.size)
            assertEquals("", remainingSights.first().fixId)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xxhdpi")
    fun authScreenShowsContinueOfflineButtonAndInvokesCallback() {
        var offlineTapped = false
        composeTestRule.setContent {
            CelestialSextantTheme(nightVisionRed = false) {
                com.example.auth.AuthScreen(
                    allowAutoSignIn = false,
                    onAuthSuccess = {},
                    onContinueOffline = { offlineTapped = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("continue_offline_button").assertIsDisplayed().performClick()
        assertTrue(offlineTapped)
    }
}

