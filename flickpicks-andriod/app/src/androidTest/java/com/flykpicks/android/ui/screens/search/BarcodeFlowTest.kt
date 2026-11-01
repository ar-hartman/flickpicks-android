package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.ui.components.CameraBlock
import com.flykpicks.android.ui.components.CameraBlockedPanel
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The barcode sheet's steps over fixed state, with a stand-in camera. Their logic is in the JVM tests. */
class BarcodeFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val heat = MediaItemImpl(
        id = "heat", flyksId = "heat", title = "Heat", mediaType = MediaType.FILM, originalLanguage = "en",
        genre = "Crime • Drama", popularity = 0.0, releaseDate = "1995-12-15", voteAverage = 7.0, voteCount = 10,
        posterUrl = null, overview = "A crew of thieves.",
    )

    private var phase by mutableStateOf<BarcodeScanPhase>(BarcodeScanPhase.Scanning)
    private var form by mutableStateOf(UnknownTitleForm())
    private var error by mutableStateOf<String?>(null)
    private var guideShown: Boolean? = null
    private val calls = mutableListOf<String>()

    private fun show(width: Int? = null) {
        compose.setContent {
            FlykPicksTheme {
                Box(if (width != null) Modifier.width(width.dp) else Modifier) {
                    BarcodeFlowContent(
                        phase = phase,
                        form = form,
                        submissionError = error,
                        scanner = { showsGuide ->
                            guideShown = showsGuide
                            Box(Modifier.fillMaxSize()) { Text("Camera") }
                        },
                        onClose = { calls += "close" },
                        onScanAgain = { calls += "scanAgain" },
                        onFormChange = { form = it(form) },
                        onSubmit = { calls += "submit" },
                        onBackToForm = { calls += "backToForm" },
                        onAccept = { calls += "accept" },
                    )
                }
            }
        }
    }

    @Test
    fun scanning_showsTheCameraWithItsGuide_andCloses() {
        show()

        compose.onNodeWithText("Camera").assertIsDisplayed()
        assertEquals(true, guideShown)
        compose.onNodeWithText("Looking up barcode…").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(listOf("close"), calls)
    }

    @Test
    fun lookingUp_keepsTheCamera_behindASpinner() {
        show()
        compose.runOnIdle { phase = BarcodeScanPhase.Resolving("012569593466") }

        compose.onNodeWithText("Looking up barcode…").assertIsDisplayed()
        compose.onNodeWithText("Camera").assertExists()
        assertEquals(false, guideShown)
    }

    @Test
    fun aFoundTitle_opensOrScansAgain() {
        phase = BarcodeScanPhase.Found(heat)
        show()

        compose.onNodeWithText("Title Found").assertIsDisplayed()
        compose.onNodeWithText("Heat").assertIsDisplayed()
        compose.onNodeWithText("1995").assertIsDisplayed()
        compose.onNodeWithText("Crime • Drama").assertIsDisplayed()
        compose.onNodeWithText("A crew of thieves.").assertDoesNotExist()

        compose.onNodeWithText("View Details").performClick()
        // In the bar and under the button, as on iOS.
        compose.onAllNodesWithText("Scan Again").assertCountEquals(2)
        compose.onAllNodesWithText("Scan Again").onFirst().performClick()
        assertEquals(listOf("accept", "scanAgain"), calls)
    }

    @Test
    fun theForm_needsATitle_andAsksForASeasonOnlyForASeries() {
        phase = BarcodeScanPhase.Unknown("012569593466")
        show()

        compose.onNodeWithText("Tell Us About This Title").assertIsDisplayed()
        compose.onNodeWithText("012569593466").assertIsDisplayed()
        compose.onNodeWithText("Find Title").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Season").assertDoesNotExist()

        compose.onNodeWithContentDescription("Title").performTextInput("Twin Peaks")
        compose.onNodeWithText("TV Show").performClick()
        compose.onNodeWithText("TV Show").assertIsSelected()
        compose.onNodeWithContentDescription("Season").performTextInput("2")
        compose.onNodeWithText("Find Title").performScrollTo().assertIsEnabled().performClick()

        assertEquals("Twin Peaks", form.title)
        assertEquals(SubmissionMediaType.TV, form.mediaType)
        assertEquals("2", form.season)
        assertEquals(listOf("submit"), calls)
    }

    @Test
    fun theYear_takesFourDigitsOnly() {
        phase = BarcodeScanPhase.Unknown("012569593466")
        show()

        compose.onNodeWithContentDescription("Year").performTextInput("19a95-12")

        assertEquals("1995", form.year)
    }

    @Test
    fun theFormat_isPickedFromAMenu() {
        phase = BarcodeScanPhase.Unknown("012569593466")
        show()

        compose.onNodeWithText("Blu-Ray").performScrollTo().performClick()
        compose.onNodeWithText("4K UHD").performClick()

        assertEquals(MediaFormat.UHD_4K, form.format)
    }

    @Test
    fun aFailedSubmission_showsAboveTheForm() {
        phase = BarcodeScanPhase.Unknown("012569593466")
        error = "No TMDB match found. Try adjusting the title or year and searching again."
        show()

        compose.onNodeWithText("No TMDB match found. Try adjusting the title or year and searching again.").assertIsDisplayed()
    }

    @Test
    fun submitting_saysSo_withNoWayBackButClosing() {
        phase = BarcodeScanPhase.Submitting
        show()

        compose.onNodeWithText("Finding Title").assertIsDisplayed()
        compose.onNodeWithText("Searching TMDB…").assertIsDisplayed()
        compose.onNodeWithText("Scan Again").assertDoesNotExist()
    }

    @Test
    fun aMatch_isAcceptedOrRejected() {
        phase = BarcodeScanPhase.Confirming(heat)
        show()

        compose.onNodeWithText("Is This Your Title?").assertIsDisplayed()
        compose.onNodeWithText("A crew of thieves.").assertIsDisplayed()
        compose.onNodeWithText("No, Try Again").performClick()
        compose.onNodeWithText("That’s It").performClick()

        assertEquals(listOf("backToForm", "accept"), calls)
    }

    @Test
    fun aLongTitle_movesAsideRatherThanUnderScanAgain() {
        phase = BarcodeScanPhase.Unknown("012569593466")
        show(width = 360)

        val button = compose.onNodeWithText("Scan Again").getBoundsInRoot()
        val title = compose.onNodeWithText("Tell Us About This Title").getBoundsInRoot()
        assertTrue("title starts at ${title.left}, button ends at ${button.right}", title.left >= button.right)
    }

    // MARK: Camera access

    @Test
    fun withoutPermission_theScannerExplainsAndAsks() {
        var actions = 0
        compose.setContent { FlykPicksTheme { CameraBlockedPanel(CameraBlock.NotAllowed, onAction = { actions++ }) } }

        compose.onNodeWithText("FlykPicks uses the camera to scan barcodes on your physical media.").assertIsDisplayed()
        compose.onNodeWithText("ALLOW CAMERA").performClick()
        assertEquals(1, actions)
    }

    @Test
    fun deniedForGood_pointsToSettings_andNoCamera_saysUnsupported() {
        var block by mutableStateOf(CameraBlock.DeniedPermanently)
        compose.setContent { FlykPicksTheme { CameraBlockedPanel(block, onAction = {}) } }

        compose.onNodeWithText("Camera access is turned off for FlykPicks. Turn it on in Settings to scan barcodes.").assertIsDisplayed()
        compose.onNodeWithText("OPEN SETTINGS").assertIsDisplayed()

        compose.runOnIdle { block = CameraBlock.Unsupported }
        compose.onNodeWithText("Barcode scanning is not supported on this device.").assertIsDisplayed()
        compose.onNodeWithText("OPEN SETTINGS").assertDoesNotExist()
    }
}
