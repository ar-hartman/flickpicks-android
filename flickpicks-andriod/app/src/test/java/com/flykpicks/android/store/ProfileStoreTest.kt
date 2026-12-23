package com.flykpicks.android.store

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.ProfileError
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.testing.AVATAR_PATH
import com.flykpicks.android.testing.InMemoryProfileCache
import com.flykpicks.android.testing.MEMBERSHIP_PATH
import com.flykpicks.android.testing.PROFILE_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.membershipJson
import com.flykpicks.android.testing.profileJson
import com.flykpicks.android.testing.profileStore
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProfileStoreTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val cache = InMemoryProfileCache()

    @Before
    fun setUp() {
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn(userId = "user-1") }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
    }

    private fun store() = profileStore(net, appScope, cache)

    private fun loadedStore() = store().also {
        routes.on(PROFILE_PATH, json(profileJson()))
        routes.on(MEMBERSHIP_PATH, json(membershipJson()))
        runBlocking { it.load() }
    }

    private fun failure(block: suspend () -> Unit): Throwable? = runBlocking { runCatching { block() }.exceptionOrNull() }

    // MARK: Load

    @Test
    fun load_fetchesProfileAndMembershipInParallel() = runBlocking {
        val store = store()
        routes.on(PROFILE_PATH, json(profileJson()))
        routes.on(MEMBERSHIP_PATH, json(membershipJson("VIP")))
        val profileHeld = routes.hold(PROFILE_PATH)

        val load = launch(Dispatchers.Default) { store.load() }
        // The membership request goes out while the profile request is still unanswered.
        routes.awaitRequests(MEMBERSHIP_PATH, 1)
        assertTrue(store.state.value.isLoading)
        profileHeld.countDown()
        load.join()

        val state = store.state.value
        assertEquals("Ada", state.profile?.publicName)
        assertEquals(MembershipTier.VIP, state.membership?.membershipTier)
        assertEquals(false, state.isLoading)
        assertNull(state.errorMessage)
    }

    @Test
    fun callersArrivingMidLoad_shareOneFetch() = runBlocking {
        val store = store()
        routes.on(PROFILE_PATH, json(profileJson()))
        val held = routes.hold(PROFILE_PATH)

        val first = launch(Dispatchers.Default) { store.load() }
        routes.awaitRequests(PROFILE_PATH, 1)
        val second = launch(Dispatchers.Default) { store.load() }
        held.countDown()
        first.join()
        second.join()

        assertEquals(1, routes.requestsTo(PROFILE_PATH).size)
    }

    @Test
    fun theFetchedProfileIsCached_andShownFirstOnTheNextLaunch() = runBlocking {
        loadedStore()
        assertTrue(cache.json!!.contains("\"userId\":\"user-1\""))

        // Next launch: the cached profile shows while the fetch is still out.
        val relaunched = store()
        routes.on(PROFILE_PATH, json(profileJson(firstName = "Augusta")))
        val held = routes.hold(PROFILE_PATH)
        val load = launch(Dispatchers.Default) { relaunched.load() }
        routes.awaitRequests(PROFILE_PATH, 2)
        assertEquals("Ada", relaunched.state.value.profile?.firstName)

        held.countDown()
        load.join()
        assertEquals("Augusta", relaunched.state.value.profile?.firstName)
    }

    @Test
    fun aCachedProfileOfAnotherAccount_isNeverShown() = runBlocking {
        cache.json = profileJson(userId = "someone-else", firstName = "Mallory")
        val store = store()
        routes.on(PROFILE_PATH, status(500))

        store.load()

        assertNull(store.state.value.profile)
        assertTrue(store.state.value.errorMessage != null)
    }

    @Test
    fun aFailedFetch_keepsTheProfileShowing_withoutAnError() = runBlocking {
        val store = loadedStore()
        routes.on(PROFILE_PATH, status(500))
        routes.on(MEMBERSHIP_PATH, status(500))

        store.load()

        assertEquals("Ada", store.state.value.profile?.firstName)
        assertEquals(MembershipTier.PREMIUM, store.state.value.membership?.membershipTier)
        assertNull(store.state.value.errorMessage)
    }

    @Test
    fun aFailedFetch_withNothingToShow_saysWhy() = runBlocking {
        val store = store()
        routes.on(PROFILE_PATH, status(500))
        routes.on(MEMBERSHIP_PATH, json(membershipJson()))

        store.load()

        assertNull(store.state.value.profile)
        assertEquals(SERVER_FAILURE, store.state.value.errorMessage)
        // Membership still arrives on its own.
        assertEquals(MembershipTier.PREMIUM, store.state.value.membership?.membershipTier)
    }

    @Test
    fun aMembershipFailure_stillShowsTheProfile() = runBlocking {
        val store = store()
        routes.on(PROFILE_PATH, json(profileJson()))
        routes.on(MEMBERSHIP_PATH, status(503))

        store.load()

        assertEquals("Ada", store.state.value.profile?.firstName)
        assertNull(store.state.value.membership)
        assertNull(store.state.value.errorMessage)
    }

    // MARK: Edits

    @Test
    fun updateProfile_sendsOnlyTheGivenFields_andShowsAndCachesTheAnswer() = runBlocking {
        val store = loadedStore()
        routes.on(PROFILE_PATH, json(profileJson(displayName = "countess", publicNameSource = "DISPLAY_NAME")))

        store.updateProfile(displayName = "countess", publicNameSource = PublicNameSource.DISPLAY_NAME)

        val patch = routes.requestsTo(PROFILE_PATH).last()
        assertEquals("PATCH", patch.method)
        assertEquals("""{"displayName":"countess","publicNameSource":"DISPLAY_NAME"}""", patch.body!!.utf8())
        assertEquals("countess", store.state.value.profile?.publicName)
        assertTrue(cache.json!!.contains("countess"))
    }

    @Test
    fun aTakenOrInvalidDisplayName_failsWithItsOwnError_andChangesNothing() {
        val store = loadedStore()
        routes.on(
            PROFILE_PATH,
            errorJson(409, "display_name_taken", "That display name is already taken"),
            errorJson(400, "display_name_invalid", "Display name must be 2-30 characters"),
        )

        assertEquals(ProfileError.DisplayNameTaken, failure { store.updateProfile(displayName = "Ada") })
        val invalid = failure { store.updateProfile(displayName = "!") }
        assertEquals(ProfileError.InvalidDisplayName("Display name must be 2-30 characters"), invalid)
        assertEquals("Display name must be 2-30 characters", (invalid as ProfileError).userMessage)
        assertEquals("ada", store.state.value.profile?.displayName)
    }

    @Test
    fun aLoadThatStartedBeforeAnEdit_doesntPutTheOldProfileBack() = runBlocking {
        val store = loadedStore()
        routes.on(PROFILE_PATH, json(profileJson(firstName = "Old")))
        val held = routes.hold(PROFILE_PATH)
        val load = launch(Dispatchers.Default) { store.load() }
        routes.awaitRequests(PROFILE_PATH, 2)

        // The edit is answered while the load's GET is still out.
        routes.on(PROFILE_PATH, json(profileJson(firstName = "New")))
        store.updateProfile(firstName = "New")
        held.countDown()
        load.join()

        assertEquals("New", store.state.value.profile?.firstName)
    }

    // MARK: Avatar

    @Test
    fun uploadAvatar_sendsTheImageAsTheAvatarPart_andShowsTheNewUrl() = runBlocking {
        val store = loadedStore()
        routes.on(AVATAR_PATH, json("""{"avatarUrl":"https://cdn.example/a.jpg","userId":"user-1"}"""))

        store.uploadAvatar(byteArrayOf(1, 2, 3), "image/jpeg")

        val upload = routes.requestsTo(AVATAR_PATH).single()
        assertEquals("PUT", upload.method)
        assertTrue(upload.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = upload.body!!.utf8()
        assertTrue(body.contains("""Content-Disposition: form-data; name="avatar"; filename="avatar.jpg""""))
        assertTrue(body.contains("Content-Type: image/jpeg"))
        assertEquals("https://cdn.example/a.jpg", store.state.value.profile?.avatarUrl)
        assertTrue(cache.json!!.contains("https://cdn.example/a.jpg"))
    }

    @Test
    fun removeAvatar_clearsTheUrl() = runBlocking {
        val store = store().also {
            routes.on(PROFILE_PATH, json(profileJson(avatarUrl = "https://cdn.example/a.jpg")))
            it.load()
        }
        routes.on(AVATAR_PATH, json(profileJson()))

        store.removeAvatar()

        assertEquals("DELETE", routes.requestsTo(AVATAR_PATH).single().method)
        assertNull(store.state.value.profile?.avatarUrl)
    }

    @Test
    fun aRefusedUpload_throwsTheServersReason_andKeepsTheOldPhoto() {
        val store = loadedStore()
        routes.on(AVATAR_PATH, errorJson(400, "avatar_unsupported_type", "Avatars must be JPEG or PNG images"))

        val error = failure { store.uploadAvatar(byteArrayOf(1), "image/jpeg") }

        assertEquals("Avatars must be JPEG or PNG images", (error as ApiError.Http).userMessage)
        assertNull(store.state.value.profile?.avatarUrl)
    }

    // MARK: Per user

    @Test
    fun reset_forgetsTheProfile_andDeletesTheCache() {
        val store = loadedStore()

        store.reset()

        assertEquals(ProfileState(), store.state.value)
        assertNull(cache.json)
    }

    @Test
    fun answersForThePreviousAccount_areDroppedAfterAReset() = runBlocking {
        val store = store()
        routes.on(PROFILE_PATH, json(profileJson(userId = "user-1")))
        val loadHeld = routes.hold(PROFILE_PATH)
        val load = launch(Dispatchers.Default) { store.load() }
        routes.awaitRequests(PROFILE_PATH, 1)

        routes.on(AVATAR_PATH, json("""{"avatarUrl":"https://cdn.example/old.jpg"}"""))
        val uploadHeld = routes.hold(AVATAR_PATH)
        val upload = async(Dispatchers.Default) { store.uploadAvatar(byteArrayOf(1), "image/jpeg") }
        routes.awaitRequests(AVATAR_PATH, 1)

        store.reset()
        net.signIn(userId = "user-2")
        loadHeld.countDown()
        uploadHeld.countDown()
        load.join()
        upload.await()

        assertEquals(ProfileState(), store.state.value)
        assertNull(cache.json)
    }
}
