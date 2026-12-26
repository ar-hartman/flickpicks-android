package com.flykpicks.android.push

import com.flykpicks.android.service.PushDeviceService
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal const val DEVICES_PATH = "v1/users/me/push-devices"
internal const val DEVICE_JSON = """{"id":"pd-1","platform":"ANDROID","appVersion":"1.0","current":true}"""

/** FCM token registration (CLI-50), the cases of iOS's "Push registration (CLI-17)" suite. */
class PushRegistrarTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var registrar: PushRegistrar
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /** What FCM hands over; null is a build without a Firebase config. */
    private var fcmToken: String? = FIRST
    private var tokenAsks = 0

    @Before
    fun setUp() {
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server)
        registrar = PushRegistrar(PushDeviceService(net.api()), { tokenAsks++; fcmToken }, net.tokenStore, appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
    }

    private fun registrations() = routes.requestsTo(DEVICES_PATH).map { it.body!!.utf8() }

    private fun body(token: String) = """{"platform":"ANDROID","token":"$token","appVersion":"1.0"}"""

    private fun answering(times: Int = 1) = routes.on(DEVICES_PATH, *Array(times) { json(DEVICE_JSON) })

    private fun kotlinx.coroutines.Job?.done() = runBlocking { this@done?.join() }

    @Test
    fun aSignedInLaunch_sendsTheToken_asAndroid_withTheAppVersion_andNoApnsEnvironment() {
        net.signIn()
        answering()

        registrar.appLaunched().done()

        assertEquals(listOf(body(FIRST)), registrations())
        assertEquals("POST", routes.requestsTo(DEVICES_PATH).single().method)
    }

    @Test
    fun aSignedOutLaunch_asksForNothing_andSendsNothing() {
        assertNull(registrar.appLaunched())

        assertEquals(0, tokenAsks)
        assertTrue(registrations().isEmpty())
    }

    @Test
    fun theSameToken_isSentOncePerSession() {
        net.signIn()
        answering()

        registrar.appLaunched().done()
        registrar.onNewToken(FIRST).done()
        registrar.appLaunched().done()

        assertEquals(1, registrations().size)
    }

    @Test
    fun aNewToken_isSentAtOnce() {
        net.signIn()
        answering(2)

        registrar.appLaunched().done()
        registrar.onNewToken(SECOND).done()

        assertEquals(listOf(body(FIRST), body(SECOND)), registrations())
    }

    @Test
    fun everySignIn_sendsTheTokenAgain_withTheNewSession() {
        net.signIn()
        answering(2)
        registrar.appLaunched().done()

        // Signed out, then in as someone else: the per-user reset, then the sign-in.
        net.tokenStore.clear()
        registrar.reset()
        net.signIn(access = "access-other", refresh = "refresh-other", userId = "user-2")
        registrar.reset()
        registrar.onSignedIn().done()

        assertEquals(listOf(body(FIRST), body(FIRST)), registrations())
        assertEquals("Bearer access-other", routes.requestsTo(DEVICES_PATH).last().headers["Authorization"])
    }

    @Test
    fun signingOut_sendsNothing_andATokenArrivingSignedOut_waitsForTheNextSignIn() {
        net.signIn()
        answering(2)
        registrar.appLaunched().done()

        net.tokenStore.clear()
        registrar.reset()
        assertNull(registrar.onNewToken(SECOND))
        assertEquals(1, registrations().size)

        fcmToken = SECOND
        net.signIn()
        registrar.onSignedIn().done()
        assertEquals(listOf(body(FIRST), body(SECOND)), registrations())
    }

    @Test
    fun aFailedRegistration_isSentAgain_atTheNextChance() {
        net.signIn()
        routes.on(DEVICES_PATH, status(500), json(DEVICE_JSON))

        registrar.appLaunched().done()
        registrar.onNewToken(FIRST).done()

        assertEquals(listOf(body(FIRST), body(FIRST)), registrations())
    }

    @Test
    fun renew_sendsAgain_inTheSameSession() {
        net.signIn()
        answering(2)
        registrar.appLaunched().done()

        registrar.renew().done()

        assertEquals(2, registrations().size)
    }

    @Test
    fun aBuildWithoutFirebase_sendsNothing() {
        fcmToken = null
        net.signIn()

        registrar.appLaunched().done()
        registrar.onSignedIn().done()

        assertEquals(2, tokenAsks)
        assertTrue(registrations().isEmpty())
    }

    @Test
    fun anEarlierSessionsFailure_doesntMakeTheNextOneSendTwice() {
        net.signIn()
        routes.on(DEVICES_PATH, status(500), json(DEVICE_JSON))
        val held = routes.hold(DEVICES_PATH)
        val first = registrar.appLaunched()
        routes.awaitRequests(DEVICES_PATH, 1)

        registrar.reset()
        registrar.onSignedIn().done()
        held.countDown()
        first.done()
        registrar.onNewToken(FIRST).done()

        assertEquals("the new session's registration stands", 2, registrations().size)
    }

    private companion object {
        // FCM tokens: an instance id and a base64url string, joined by a colon.
        const val FIRST = "dKx9fLq2Rk6:APA91bH-first-token-of-this-install_0123456789"
        const val SECOND = "dKx9fLq2Rk6:APA91bH-second-token-after-a-refresh_9876543210"
    }
}
