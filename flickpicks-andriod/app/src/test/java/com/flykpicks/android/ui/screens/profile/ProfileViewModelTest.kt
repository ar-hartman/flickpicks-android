package com.flykpicks.android.ui.screens.profile

import com.flykpicks.android.image.UnreadablePhotoException
import com.flykpicks.android.model.profile.FeatureFlagKey
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.service.FeatureFlagService
import com.flykpicks.android.store.FeatureFlagStore
import com.flykpicks.android.testing.AVATAR_PATH
import com.flykpicks.android.testing.FakeAvatarEncoder
import com.flykpicks.android.testing.InMemoryFeatureFlagCache
import com.flykpicks.android.testing.PROFILE_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.profileJson
import com.flykpicks.android.testing.profileStore
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.navigation.NavRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.FileNotFoundException

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val encoder = FakeAvatarEncoder()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private val store by lazy { profileStore(net, appScope) }
    private val flags by lazy { FeatureFlagStore(FeatureFlagService(net.api()), InMemoryFeatureFlagCache(), net.moshi) }

    private fun viewModel() = ProfileViewModel(store, flags, encoder)

    private fun loadedViewModel() = viewModel().also {
        routes.on(PROFILE_PATH, json(profileJson()))
        runBlocking { it.loadProfile().join() }
    }

    private fun allOn() = listOf(
        FeatureFlagKey.PROFILE_HEADER_ENABLED, FeatureFlagKey.PROFILE_APPEARANCE_ENABLED,
        FeatureFlagKey.PROFILE_PAYMENT_WALLET, FeatureFlagKey.PROFILE_SHIPPING_ADDRESS, FeatureFlagKey.PROFILE_MEMBERSHIP,
        FeatureFlagKey.PROFILE_ORDER_HISTORY, FeatureFlagKey.PROFILE_DISPUTES, FeatureFlagKey.PROFILE_SELLER_DASHBOARD,
        FeatureFlagKey.PROFILE_COLLECTION_INSIGHTS, FeatureFlagKey.PROFILE_HELP_SUPPORT, FeatureFlagKey.PROFILE_REFERRAL,
    ).associateWith { true }

    // MARK: Menu

    @Test
    fun withNoFlags_onlySecurityAndNotificationsShow() {
        val menu = profileMenu(emptyMap())

        assertFalse(menu.showsHeader)
        assertEquals(listOf(ProfileSection("Account", listOf(ProfileRow.SECURITY, ProfileRow.NOTIFICATIONS))), menu.sections)
    }

    @Test
    fun withEveryFlag_everySectionShows_inIosOrder() {
        val menu = profileMenu(allOn())

        assertTrue(menu.showsHeader)
        assertEquals(listOf("Account", "Activity", "Preferences", "Support"), menu.sections.map { it.title })
        assertEquals(ProfileRow.entries.toList(), menu.sections.flatMap { it.rows })
    }

    @Test
    fun eachRow_followsItsOwnFlag_andAFalseFlagIsOff() {
        val menu = profileMenu(
            mapOf(
                FeatureFlagKey.PROFILE_MEMBERSHIP to true,
                FeatureFlagKey.PROFILE_DISPUTES to true,
                FeatureFlagKey.PROFILE_HELP_SUPPORT to true,
                FeatureFlagKey.PROFILE_HEADER_ENABLED to false,
            ),
        )

        assertFalse(menu.showsHeader)
        assertEquals(
            listOf(
                ProfileSection("Account", listOf(ProfileRow.SECURITY, ProfileRow.NOTIFICATIONS, ProfileRow.MEMBERSHIP)),
                ProfileSection("Activity", listOf(ProfileRow.DISPUTES)),
                ProfileSection("Support", listOf(ProfileRow.HELP_SUPPORT)),
            ),
            menu.sections,
        )
    }

    @Test
    fun inviteFriends_isNeverOffered_sinceTheBackendHasNoReferralEndpoint() {
        val menu = profileMenu(mapOf(FeatureFlagKey.PROFILE_REFERRAL to true))

        assertEquals(listOf("Account"), menu.sections.map { it.title })
    }

    @Test
    fun appearance_isShownButOpensNothing_andEveryOtherRowHasARoute() {
        assertNull(ProfileRow.APPEARANCE.route)
        assertEquals(NavRoutes.HelpSupport.route, ProfileRow.HELP_SUPPORT.route)
        assertTrue(ProfileRow.entries.filter { it != ProfileRow.APPEARANCE }.all { it.route != null })
    }

    @Test
    fun refreshingFlags_updatesTheMenu() {
        val viewModel = viewModel()
        assertFalse(viewModel.menu.value.showsHeader)
        routes.on("v1/feature-flags", json("""{"flags":{"profile_header_enabled":true,"profile_help_support_enabled":true}}"""))

        viewModel.refreshFlags()

        val menu = runBlocking { withTimeout(5_000) { viewModel.menu.first { it.showsHeader } } }
        assertEquals(listOf("Account", "Support"), menu.sections.map { it.title })
    }

    // MARK: Edit profile

    @Test
    fun editing_needsAProfile() {
        val viewModel = viewModel()

        viewModel.startEditing()

        assertNull(viewModel.edit)
    }

    @Test
    fun theSheet_sendsOnlyChangedFields_trimmed() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        assertFalse(viewModel.edit!!.canSave)

        viewModel.onFirstNameChange(" Ada ")
        viewModel.onLastNameChange("Byron ")
        viewModel.onPublicNameSourceChange(PublicNameSource.DISPLAY_NAME)
        routes.on(PROFILE_PATH, json(profileJson(lastName = "Byron", publicNameSource = "DISPLAY_NAME")))
        runBlocking { viewModel.saveProfile().join() }

        assertEquals("""{"lastName":"Byron","publicNameSource":"DISPLAY_NAME"}""", routes.requestsTo(PROFILE_PATH).last().body!!.utf8())
        assertNull(viewModel.edit)
        assertEquals("ada", viewModel.profile.value.profile?.publicName)
    }

    @Test
    fun aFieldThatWasChanged_cantBeLeftBlank() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()

        viewModel.onDisplayNameChange("   ")
        assertFalse(viewModel.edit!!.canSave)
        runBlocking { viewModel.saveProfile().join() }
        assertEquals(1, routes.requestsTo(PROFILE_PATH).size)

        viewModel.onDisplayNameChange("countess")
        assertTrue(viewModel.edit!!.canSave)
    }

    @Test
    fun aTakenDisplayName_keepsTheSheetOpen_withTheReasonUnderTheField_untilItsEdited() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onDisplayNameChange("Countess")
        routes.on(PROFILE_PATH, errorJson(409, "display_name_taken", "That display name is already taken"))

        runBlocking { viewModel.saveProfile().join() }

        val sheet = viewModel.edit!!
        assertEquals("That display name is already taken.", sheet.displayNameError)
        assertNull(sheet.errorMessage)
        assertFalse(sheet.isSaving)
        assertEquals("Countess", sheet.displayName)

        viewModel.onDisplayNameChange("Countess2")
        assertNull(viewModel.edit!!.displayNameError)
    }

    /** CLI-05: SEC-06 refuses a name by field; its message goes under the names, not in the generic card. */
    @Test
    fun aRefusedFirstName_showsTheServersReason_untilItsEdited() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onFirstNameChange("Ada2")
        val reason = "First name must be at most 50 characters, include a letter, and use only letters, spaces, apostrophes, hyphens and periods"
        routes.on(PROFILE_PATH, errorJson(400, "first_name_invalid", reason))

        runBlocking { viewModel.saveProfile().join() }

        val sheet = viewModel.edit!!
        assertEquals(reason, sheet.firstNameError)
        assertNull(sheet.lastNameError)
        assertNull(sheet.displayNameError)
        assertNull(sheet.errorMessage)
        assertFalse(sheet.isSaving)

        viewModel.onFirstNameChange("Ada")
        assertNull(viewModel.edit!!.firstNameError)
    }

    @Test
    fun aRefusedLastName_showsUnderTheLastName() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onLastNameChange("Byron!")
        routes.on(PROFILE_PATH, errorJson(400, "last_name_invalid", "Last name must be at most 50 characters"))

        runBlocking { viewModel.saveProfile().join() }

        assertEquals("Last name must be at most 50 characters", viewModel.edit!!.lastNameError)
        assertNull(viewModel.edit!!.firstNameError)
    }

    /** CLI-05: past 50 characters the server refuses the name, so the field stops there. */
    @Test
    fun nameFields_stopAtFiftyCharacters() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()

        viewModel.onFirstNameChange("a".repeat(60))
        viewModel.onLastNameChange("b".repeat(50))

        assertEquals("a".repeat(50), viewModel.edit!!.firstName)
        assertEquals("b".repeat(50), viewModel.edit!!.lastName)
    }

    @Test
    fun anyOtherFailure_showsInTheSheet() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onFirstNameChange("Augusta")
        routes.on(PROFILE_PATH, status(500))

        runBlocking { viewModel.saveProfile().join() }

        assertEquals(SERVER_FAILURE, viewModel.edit!!.errorMessage)
        assertNull(viewModel.edit!!.displayNameError)
        assertEquals("Ada", viewModel.profile.value.profile?.firstName)
    }

    @Test
    fun whileSaving_theSheetCantBeClosedOrEdited() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onFirstNameChange("Augusta")
        routes.on(PROFILE_PATH, json(profileJson(firstName = "Augusta")))
        val held = routes.hold(PROFILE_PATH)

        val save = viewModel.saveProfile()
        routes.awaitRequests(PROFILE_PATH, 2)
        viewModel.cancelEditing()
        viewModel.onFirstNameChange("Somebody")
        assertTrue(viewModel.edit!!.isSaving)
        assertEquals("Augusta", viewModel.edit!!.firstName)

        held.countDown()
        runBlocking { save.join() }
        assertNull(viewModel.edit)
        assertEquals("Augusta", viewModel.profile.value.profile?.firstName)
    }

    @Test
    fun cancel_closesTheSheet_withoutSending() {
        val viewModel = loadedViewModel()
        viewModel.startEditing()
        viewModel.onFirstNameChange("Augusta")

        viewModel.cancelEditing()

        assertNull(viewModel.edit)
        assertEquals(1, routes.requestsTo(PROFILE_PATH).size)
    }

    // MARK: Avatar

    @Test
    fun aPickedPhoto_isEncodedAndUploaded() {
        val viewModel = loadedViewModel()
        routes.on(AVATAR_PATH, json("""{"avatarUrl":"https://cdn.example/a.jpg"}"""))
        val held = routes.hold(AVATAR_PATH)

        val upload = viewModel.uploadAvatar("content://media/picker/0/42")
        routes.awaitRequests(AVATAR_PATH, 1)
        assertTrue(viewModel.isChangingAvatar)
        held.countDown()
        runBlocking { upload.join() }

        assertEquals(listOf("content://media/picker/0/42"), encoder.encoded)
        assertFalse(viewModel.isChangingAvatar)
        assertEquals("https://cdn.example/a.jpg", viewModel.profile.value.profile?.avatarUrl)
        assertNull(viewModel.avatarError)
    }

    @Test
    fun aPhotoThatCantBeRead_saysSo_andUploadsNothing() {
        val viewModel = loadedViewModel()
        encoder.failure = UnreadablePhotoException(FileNotFoundException())

        runBlocking { viewModel.uploadAvatar("content://gone").join() }

        assertEquals("Couldn't read that photo. Try another one.", viewModel.avatarError)
        assertTrue(routes.requestsTo(AVATAR_PATH).isEmpty())
        viewModel.dismissAvatarError()
        assertNull(viewModel.avatarError)
    }

    @Test
    fun aRefusedRemoval_showsTheServersReason() {
        val viewModel = viewModel().also {
            routes.on(PROFILE_PATH, json(profileJson(avatarUrl = "https://cdn.example/a.jpg")))
            runBlocking { it.loadProfile().join() }
        }
        routes.on(AVATAR_PATH, errorJson(503, "avatar_busy", "Avatar processing is busy; try again shortly"))

        runBlocking { viewModel.removeAvatar().join() }

        assertEquals("Avatar processing is busy; try again shortly", viewModel.avatarError)
        assertEquals("https://cdn.example/a.jpg", viewModel.profile.value.profile?.avatarUrl)
        assertFalse(viewModel.isChangingAvatar)
    }

    @Test
    fun aSecondChange_whileOneIsInFlight_isIgnored() {
        val viewModel = loadedViewModel()
        routes.on(AVATAR_PATH, json("""{"avatarUrl":"https://cdn.example/a.jpg"}"""))
        val held = routes.hold(AVATAR_PATH)

        val upload = viewModel.uploadAvatar("content://one")
        routes.awaitRequests(AVATAR_PATH, 1)
        runBlocking { viewModel.removeAvatar().join() }
        held.countDown()
        runBlocking { upload.join() }

        eventually { !viewModel.isChangingAvatar }
        assertEquals(listOf("PUT"), routes.requestsTo(AVATAR_PATH).map { it.method })
    }
}
