package com.flykpicks.android.ui.screens.update

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.flykpicks.android.BuildConfig
import com.flykpicks.android.api.AppUpdateGate
import com.flykpicks.android.api.UpdateRequired
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** DEC-36 (CLI-49): the screen that replaces the app once the server refuses this build. */
class UpdateRequiredScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theAppShows_untilTheGateTrips_thenOnlyTheUpdateScreen() {
        val gate = AppUpdateGate()
        compose.setContent { FlykPicksTheme { UpdateRequiredGate(gate) { Text("The app") } } }
        compose.onNodeWithText("The app").assertIsDisplayed()

        gate.trip(UpdateRequired(SERVER_MESSAGE))

        compose.onNodeWithText("UPDATE REQUIRED").assertIsDisplayed()
        compose.onNodeWithText(SERVER_MESSAGE).assertIsDisplayed()
        compose.onNodeWithText("UPDATE IN GOOGLE PLAY").assertIsDisplayed()
        compose.onNodeWithText("This is version ${BuildConfig.VERSION_NAME}.").assertIsDisplayed()
        compose.onNodeWithText("The app").assertDoesNotExist()
        compose.onNodeWithText("Try again", ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun theButton_opensTheStore() {
        var opened = 0
        compose.setContent {
            FlykPicksTheme {
                UpdateRequiredContent(SERVER_MESSAGE, version = "1.0", storeUnavailable = false, onUpdate = { opened++ })
            }
        }

        compose.onNodeWithText("UPDATE IN GOOGLE PLAY").performClick()

        assertEquals(1, opened)
        compose.onNodeWithText(STORE_UNAVAILABLE_MESSAGE).assertDoesNotExist()
    }

    @Test
    fun noStore_saysSo() {
        compose.setContent {
            FlykPicksTheme {
                UpdateRequiredContent(SERVER_MESSAGE, version = "1.0", storeUnavailable = true, onUpdate = {})
            }
        }

        compose.onNodeWithText(STORE_UNAVAILABLE_MESSAGE).assertIsDisplayed()
    }

    private companion object {
        const val SERVER_MESSAGE = "This version of the app is no longer supported. Update to version 1.2 or later."
    }
}
