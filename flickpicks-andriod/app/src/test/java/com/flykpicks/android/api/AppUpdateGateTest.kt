package com.flykpicks.android.api

import com.flykpicks.android.api.endpoints.AuthApi
import com.flykpicks.android.api.endpoints.ProfileApi
import com.flykpicks.android.model.auth.JWTLoginRequest
import com.flykpicks.android.testing.PROFILE_JSON
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** DEC-36 (CLI-49): `426 app_update_required` trips the update gate, and nothing else goes out. */
class AppUpdateGateTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        net = TestNetwork(server)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private suspend fun fetchProfileError(): ApiError.Http =
        try {
            net.api<ProfileApi>().fetchProfile()
            fail("expected an HTTP error")
            error("unreachable")
        } catch (e: ApiError.Http) {
            e
        }

    @Test
    fun updateRequired_tripsTheGate_withTheServersMessage_andIsNotRefreshed() = runBlocking {
        net.signIn(access = "access-1", refresh = "refresh-1")
        server.enqueue(json(UPDATE_REQUIRED_BODY, code = 426))

        val error = fetchProfileError()

        assertEquals(426, error.status)
        assertEquals("app_update_required", error.serverCode)
        assertEquals(SERVER_MESSAGE, error.userMessage)
        assertEquals(UpdateRequired(SERVER_MESSAGE), net.updateGate.required.value)
        assertEquals("no refresh, no retry", 1, server.requestCount)
        assertEquals("the session is kept", "access-1", net.tokenStore.accessToken())
        assertEquals("refresh-1", net.tokenStore.refreshToken())
    }

    @Test
    fun onceTripped_laterApiCallsAreRefusedOnTheDevice() = runBlocking {
        net.signIn()
        server.enqueue(json(UPDATE_REQUIRED_BODY, code = 426))
        fetchProfileError()

        val error = fetchProfileError()
        val loginError = try {
            net.api<AuthApi>().login(JWTLoginRequest("a@b.c", "pw", "device-123", "Pixel"))
            fail("expected an HTTP error")
            error("unreachable")
        } catch (e: ApiError.Http) {
            e
        }

        assertEquals("nothing more is sent", 1, server.requestCount)
        assertEquals(426, error.status)
        assertEquals("app_update_required", error.serverCode)
        assertEquals(SERVER_MESSAGE, error.userMessage)
        assertEquals(426, loginError.status)
    }

    @Test
    fun aSignInRefused_tripsTheGate_too() = runBlocking {
        server.enqueue(json(UPDATE_REQUIRED_BODY, code = 426))

        try {
            net.api<AuthApi>().login(JWTLoginRequest("a@b.c", "pw", "device-123", "Pixel"))
            fail("expected an HTTP error")
        } catch (e: ApiError.Http) {
            assertEquals(426, e.status)
        }

        assertEquals(UpdateRequired(SERVER_MESSAGE), net.updateGate.required.value)
    }

    @Test
    fun a426WithoutTheCode_doesNotTripTheGate() = runBlocking {
        net.signIn()
        server.enqueue(status(426))
        server.enqueue(json("""{"code":"something_else","message":"Nope."}""", code = 426))
        server.enqueue(json(PROFILE_JSON))

        assertNull(fetchProfileError().serverCode)
        assertEquals("something_else", fetchProfileError().serverCode)
        net.api<ProfileApi>().fetchProfile()

        assertNull(net.updateGate.required.value)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aMessageThatIsOnlyTheCode_fallsBackToTheAppsSentence() = runBlocking {
        net.signIn()
        server.enqueue(json("""{"code":"app_update_required","message":"app_update_required"}""", code = 426))

        fetchProfileError()
        val refusedLocally = fetchProfileError()

        assertEquals(UpdateRequired(null), net.updateGate.required.value)
        assertEquals(UPDATE_REQUIRED_MESSAGE, refusedLocally.userMessage)
    }

    @Test
    fun aRefreshAnswered426_keepsTheSession_andTripsTheGate() = runBlocking {
        // The minimum was set between a request's 401 and its refresh.
        net.signIn(access = "access-1", refresh = "refresh-1")
        server.enqueue(json("""{"code":"invalid_token"}""", code = 401))
        server.enqueue(json(UPDATE_REQUIRED_BODY, code = 426))
        val events = mutableListOf<SessionEvent>()
        val collector = launch(Dispatchers.Unconfined) { net.sessionEvents.events.toList(events) }

        fetchProfileError()

        collector.cancel()
        assertEquals("not signed out", emptyList<SessionEvent>(), events)
        assertEquals("access-1", net.tokenStore.accessToken())
        assertEquals("refresh-1", net.tokenStore.refreshToken())
        assertEquals(UpdateRequired(SERVER_MESSAGE), net.updateGate.required.value)
        assertEquals("the request isn't resent", 2, server.requestCount)
        server.takeRequest(5, TimeUnit.SECONDS) // the profile call
        assertEquals("/base/v2/auth/refresh", server.takeRequest(5, TimeUnit.SECONDS)!!.url.encodedPath)
    }

    @Test
    fun onceTripped_imagesOnOtherOriginsStillLoad_butApiImagesDont() {
        val cdn = MockWebServer().apply { start() }
        try {
            net.updateGate.trip(UpdateRequired(SERVER_MESSAGE))
            cdn.enqueue(status(200))

            val cdnCode = fetchImage(cdn.url("/posters/w500/abc.jpg").toString())
            val apiCode = fetchImage(server.url("/base/v1/some/image.jpg").toString())

            assertEquals(200, cdnCode)
            assertEquals(426, apiCode)
            assertEquals(0, server.requestCount)
        } finally {
            cdn.close()
        }
    }

    private fun fetchImage(url: String): Int =
        net.imageClient.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    @Test
    fun theFirstRefusalWins() {
        val gate = AppUpdateGate()
        gate.trip(UpdateRequired("first"))
        gate.trip(UpdateRequired("second"))

        assertEquals(UpdateRequired("first"), gate.required.value)
    }

    @Test
    fun anEnvelopeWithoutAMessage_isShownWithTheFallbackSentence() {
        val mapped = ApiErrorMapper(net.moshi, net.clock).httpError(426, """{"code":"app_update_required"}""", null)

        assertEquals(UPDATE_REQUIRED_MESSAGE, mapped.userMessage)
        assertEquals(UPDATE_REQUIRED_MESSAGE, ApiErrorMapper(net.moshi, net.clock).httpError(426, null, null).userMessage)
    }

    private companion object {
        const val SERVER_MESSAGE = "This version of the app is no longer supported. Update to version 1.2 or later."
        const val UPDATE_REQUIRED_BODY =
            """{"status":426,"error":"Upgrade Required","code":"app_update_required","message":"$SERVER_MESSAGE"}"""
    }
}
