package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.flykpicks.android.model.profile.FeatureFlagKey
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.model.profile.UserProfileDTO
import com.flykpicks.android.store.ProfileState
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Profile screens' layouts and wiring, over fixed state. Their logic is covered by the JVM tests. */
class ProfileScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val ada = UserProfileDTO(
        userId = "user-1", firstName = "Ada", lastName = "Lovelace", displayName = "ada", email = "ada@example.com",
        avatarUrl = null, roles = listOf("USER", "SELLER"), createdAt = "2026-01-02T03:04:05Z",
        publicNameSource = PublicNameSource.FIRST_NAME,
    )

    private val headerOn = mapOf(FeatureFlagKey.PROFILE_HEADER_ENABLED to true)

    private var loads = 0
    private var edits = 0
    private var choosePhoto = 0
    private var removePhoto = 0
    private var logouts = 0
    private val opened = mutableListOf<String>()

    private fun showProfile(flags: Map<String, Boolean>, profile: ProfileState = ProfileState(ada)) {
        compose.setContent {
            FlykPicksTheme {
                ProfileContent(
                    menu = profileMenu(flags),
                    profile = profile,
                    isChangingAvatar = false,
                    onLoadProfile = { loads++ },
                    onEditProfile = { edits++ },
                    onChoosePhoto = { choosePhoto++ },
                    onRemovePhoto = { removePhoto++ },
                    onOpen = { opened += it },
                    onLogout = { logouts++ },
                )
            }
        }
    }

    // MARK: Menu

    @Test
    fun rowsFollowTheFlags_andOpenTheirScreens() {
        showProfile(mapOf(FeatureFlagKey.PROFILE_MEMBERSHIP to true, FeatureFlagKey.PROFILE_DISPUTES to true))

        compose.onNodeWithText("Privacy & Security").assertIsDisplayed()
        compose.onNodeWithText("Membership").assertIsDisplayed()
        compose.onNodeWithText("Payment Wallet").assertDoesNotExist()
        compose.onNodeWithText("ACTIVITY").assertIsDisplayed()
        compose.onNodeWithText("Seller Dashboard").assertDoesNotExist()
        compose.onNodeWithText("PREFERENCES").assertDoesNotExist()
        compose.onNodeWithText("SUPPORT").assertDoesNotExist()

        compose.onNodeWithText("Disputes").performClick()

        assertEquals(listOf(NavRoutes.DisputeList.route), opened)
    }

    @Test
    fun appearance_isListedButOpensNothing() {
        showProfile(mapOf(FeatureFlagKey.PROFILE_APPEARANCE_ENABLED to true, FeatureFlagKey.PROFILE_HELP_SUPPORT to true))

        compose.onNodeWithText("Appearance").performScrollTo().assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText("Help & Support").performScrollTo().performClick()

        assertEquals(listOf(NavRoutes.HelpSupport.route), opened)
    }

    // MARK: Header

    @Test
    fun withoutTheHeaderFlag_theProfileIsNeitherShownNorFetched() {
        showProfile(emptyMap())

        compose.onNodeWithContentDescription("Edit profile").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, loads) }
    }

    @Test
    fun theHeader_fetchesTheProfile_andShowsNameRolesAndTier() {
        showProfile(headerOn, ProfileState(ada, MembershipDTO("PREMIUM", 9.99, null, isCanceled = false)))

        compose.onNodeWithText("Ada").assertIsDisplayed()
        compose.onNodeWithText("USER").assertIsDisplayed()
        compose.onNodeWithText("SELLER").assertIsDisplayed()
        compose.onNodeWithText("Premium").assertIsDisplayed()
        compose.onNodeWithContentDescription("Edit profile").performClick()

        compose.runOnIdle {
            assertEquals(1, loads)
            assertEquals(1, edits)
        }
    }

    @Test
    fun aProfileThatCouldntLoad_saysSo_andOffersARetry() {
        showProfile(headerOn, ProfileState(errorMessage = "No internet connection."))

        compose.onNodeWithText("Profile unavailable").assertIsDisplayed()
        compose.onNodeWithContentDescription("Edit profile").assertDoesNotExist()
        compose.onNodeWithText("Try Again").performClick()

        compose.runOnIdle { assertEquals(2, loads) }
    }

    @Test
    fun whileLoading_thereIsNothingToEditOrChange() {
        showProfile(headerOn, ProfileState(isLoading = true))

        compose.onNodeWithText("Profile unavailable").assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit profile").assertDoesNotExist()
        compose.onNodeWithContentDescription("Profile photo").assertHasNoClickAction()
    }

    @Test
    fun tappingTheAvatar_offersToChooseAPhoto_andToRemoveOnlyAnExistingOne() {
        showProfile(headerOn)

        compose.onNodeWithContentDescription("Profile photo").performClick()
        compose.onNodeWithText("Profile Photo").assertIsDisplayed()
        compose.onNodeWithText("Remove Photo").assertDoesNotExist()
        compose.onNodeWithText("Choose Photo").performClick()

        compose.onNodeWithText("Profile Photo").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, choosePhoto) }
    }

    @Test
    fun anExistingPhoto_canBeRemoved() {
        showProfile(headerOn, ProfileState(ada.copy(avatarUrl = "https://cdn.example/a.jpg")))

        compose.onNodeWithContentDescription("Profile photo").performClick()
        compose.onNodeWithText("Remove Photo").performClick()

        compose.runOnIdle {
            assertEquals(1, removePhoto)
            assertEquals(0, choosePhoto)
        }
    }

    // MARK: Log out

    @Test
    fun logOut_asksFirst() {
        showProfile(emptyMap())

        compose.onNodeWithText("LOG OUT").performScrollTo().performClick()
        compose.onNodeWithText("Log out?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, logouts) }

        compose.onNodeWithText("LOG OUT").performClick()
        compose.onNodeWithText("Log Out").performClick()
        compose.runOnIdle { assertEquals(1, logouts) }
    }

    // MARK: Edit profile

    @Test
    fun editProfile_savesOnlyOnceSomethingChanged_andShowsWhyTheNameWasRefused() {
        var sheet by mutableStateOf(EditProfileState(ada))
        var saves = 0
        compose.setContent {
            FlykPicksTheme {
                EditProfileContent(
                    state = sheet,
                    onFirstNameChange = { sheet = sheet.copy(firstName = it) },
                    onLastNameChange = { sheet = sheet.copy(lastName = it) },
                    onDisplayNameChange = { sheet = sheet.copy(displayName = it, displayNameError = null) },
                    onPublicNameSourceChange = { sheet = sheet.copy(publicNameSource = it) },
                    onSave = { saves++ },
                    onCancel = {},
                )
            }
        }

        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Display Name").performTextReplacement("countess")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, saves)
            assertEquals("countess", sheet.changedDisplayName)
        }

        compose.runOnIdle { sheet = sheet.copy(displayNameError = "That display name is already taken.") }
        compose.onNodeWithText("That display name is already taken.").assertIsDisplayed()
        compose.onNodeWithText("First Name").assertIsDisplayed()
        compose.onNodeWithText("Last Name").assertIsDisplayed()
        compose.onNodeWithText("Shown to others").assertIsDisplayed()
    }

    @Test
    fun whileSaving_nothingCanBeChanged() {
        compose.setContent {
            FlykPicksTheme {
                EditProfileContent(
                    state = EditProfileState(ada, displayName = "countess", isSaving = true),
                    onFirstNameChange = {}, onLastNameChange = {}, onDisplayNameChange = {}, onPublicNameSourceChange = {},
                    onSave = {}, onCancel = {},
                )
            }
        }

        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Display Name").assertIsNotEnabled()
    }

    // MARK: Help & Support

    @Test
    fun helpAndSupport_showsTheVersion_andOffersBothWaysToWriteIn() {
        var contacts = 0
        var reports = 0
        compose.setContent {
            FlykPicksTheme {
                HelpSupportContent("1.0 (1)", onBack = {}, onContactSupport = { contacts++ }, onReportBug = { reports++ })
            }
        }

        compose.onNodeWithText("1.0 (1)").assertIsDisplayed()
        compose.onNodeWithText("Contact Support").performClick()
        compose.onNodeWithText("Report a Bug").performClick()

        compose.runOnIdle {
            assertEquals(1, contacts)
            assertEquals(1, reports)
        }
        assertTrue(appVersionLabel.matches(Regex(""".+ \(\d+\)""")))
    }
}
