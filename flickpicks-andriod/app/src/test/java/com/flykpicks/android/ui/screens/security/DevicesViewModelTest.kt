package com.flykpicks.android.ui.screens.security

import com.flykpicks.android.model.profile.SessionDTO
import com.flykpicks.android.model.profile.TrustedDeviceDTO
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.SESSIONS_PATH
import com.flykpicks.android.testing.TRUSTED_DEVICES_PATH
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.authService
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.listJson
import com.flykpicks.android.testing.securityService
import com.flykpicks.android.testing.sessionJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.trustedJson
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val toasts = ToastStore(appScope)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply {
            signIn()
            tokenStore.saveTrust("trust-1", "2027-01-01T00:00:00Z")
        }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun viewModel() = DevicesViewModel(securityService(net), authService(net), toasts)

    // This phone (trusted, signed in), a trusted laptop not signed in, an untrusted tablet's
    // session, and an admin-portal session with no device id.
    private val sessions = listJson(
        sessionJson("s-phone", "d-phone", current = true, name = "Pixel 9 (Android 17)"),
        sessionJson("s-tablet", "d-tablet", name = "iPad"),
        sessionJson("s-admin", null, name = "Admin portal", lastActive = null),
    )
    private val trusted = listJson(trustedJson("d-phone", current = true, name = "Pixel 9 (Android 17)"), trustedJson("d-laptop", name = "MacBook"))

    private fun loaded() = viewModel().also {
        routes.on(SESSIONS_PATH, json(sessions))
        routes.on(TRUSTED_DEVICES_PATH, json(trusted))
        runBlocking { it.load().join() }
    }

    private fun DevicesViewModel.row(key: String) = state.rows.single { it.key == key }

    @Test
    fun rows_putTrustedDevicesFirst_withTheirSessions_thenUntrustedSessions_thenOnesWithoutADevice() {
        val viewModel = loaded()

        assertEquals(listOf("d-phone", "d-laptop", "s-tablet", "s-admin"), viewModel.state.rows.map { it.key })
        val phone = viewModel.row("d-phone")
        assertEquals("s-phone", phone.session?.id)
        assertTrue(phone.isCurrent)
        assertFalse("this device's session can't be signed out", phone.canSignOut)
        assertTrue(phone.canStopTrusting)
        assertTrue(viewModel.row("s-tablet").canSignOut)
        assertFalse(viewModel.row("s-tablet").canStopTrusting)
        assertEquals("Unknown Device", DeviceRow(null, SessionDTO("x", null, null, false, null)).name)
        assertTrue(viewModel.state.hasOtherSessions)
        assertTrue(viewModel.state.hasTrustedDevices)
    }

    @Test
    fun bothListsLoadInParallel() = runBlocking {
        val viewModel = viewModel()
        routes.on(SESSIONS_PATH, json(sessions))
        routes.on(TRUSTED_DEVICES_PATH, json(trusted))
        val held = routes.hold(SESSIONS_PATH)

        val load = launch(Dispatchers.Default) { viewModel.load().join() }
        routes.awaitRequests(TRUSTED_DEVICES_PATH, 1)
        held.countDown()
        load.join()

        assertTrue(viewModel.state.hasLoaded)
        assertEquals(4, viewModel.state.rows.size)
    }

    @Test
    fun aFailedLoad_keepsWhatWasShowing_andSaysWhy() {
        val viewModel = loaded()
        routes.on(SESSIONS_PATH, status(500))
        routes.on(TRUSTED_DEVICES_PATH, status(500))

        runBlocking { viewModel.load().join() }

        assertEquals(SERVER_FAILURE, viewModel.state.errorMessage)
        assertEquals(4, viewModel.state.rows.size)
    }

    @Test
    fun signingOutAnotherDevice_reloads_andSaysSo() {
        val viewModel = loaded()
        routes.on("$SESSIONS_PATH/s-tablet", status(204))
        routes.on(SESSIONS_PATH, json(listJson(sessionJson("s-phone", "d-phone", current = true))))
        routes.on(TRUSTED_DEVICES_PATH, json(trusted))

        runBlocking { viewModel.signOut(viewModel.row("s-tablet").session!!).join() }

        assertEquals("DELETE", routes.requestsTo("$SESSIONS_PATH/s-tablet").single().method)
        assertFalse(viewModel.state.rows.any { it.key == "s-tablet" })
        assertEquals(ToastMessage("Session signed out"), toasts.current.value)
    }

    @Test
    fun thisDevicesSession_isNeverSignedOutFromHere() {
        val viewModel = loaded()

        runBlocking { viewModel.signOut(viewModel.row("d-phone").session!!).join() }

        assertTrue(routes.requestsTo("$SESSIONS_PATH/s-phone").isEmpty())
    }

    @Test
    fun signingOutEveryOtherDevice_keepsThisDevicesTrust() {
        val viewModel = loaded()
        routes.on(SESSIONS_PATH, status(204), json(listJson(sessionJson("s-phone", "d-phone", current = true))))
        routes.on(TRUSTED_DEVICES_PATH, json(listJson(trustedJson("d-phone", current = true))))

        runBlocking { viewModel.signOutAllOthers().join() }

        val revoke = routes.requestsTo(SESSIONS_PATH).first { it.method == "DELETE" }
        assertEquals("true", revoke.url.queryParameter("exceptCurrent"))
        assertEquals("trust-1", net.tokenStore.trustToken())
        assertFalse(viewModel.state.hasOtherSessions)
        assertFalse(viewModel.state.isRevokingAll)
        assertEquals(ToastMessage("All other sessions revoked"), toasts.current.value)
    }

    @Test
    fun stoppingTrust_forgetsTheLocalTrust_onlyForThisDevice() {
        val viewModel = loaded()
        routes.on("$TRUSTED_DEVICES_PATH/d-laptop", status(204))
        routes.on("$TRUSTED_DEVICES_PATH/d-phone", status(204))
        routes.on(SESSIONS_PATH, json(sessions), json(sessions))
        routes.on(TRUSTED_DEVICES_PATH, json(trusted), json(trusted))

        runBlocking { viewModel.stopTrusting(viewModel.row("d-laptop").trusted!!).join() }
        assertEquals("trust-1", net.tokenStore.trustToken())

        runBlocking { viewModel.stopTrusting(viewModel.row("d-phone").trusted!!).join() }
        assertNull(net.tokenStore.trustToken())
    }

    @Test
    fun stoppingTrustForAll_includesThisDevice() {
        val viewModel = loaded()
        routes.on(TRUSTED_DEVICES_PATH, status(204), json("[]"))
        routes.on(SESSIONS_PATH, json(sessions))

        runBlocking { viewModel.stopTrustingAll().join() }

        assertEquals(listOf("GET", "DELETE", "GET"), routes.requestsTo(TRUSTED_DEVICES_PATH).map { it.method })
        assertNull(net.tokenStore.trustToken())
        assertFalse(viewModel.state.hasTrustedDevices)
    }

    @Test
    fun aRefusedAction_saysWhy() {
        val viewModel = loaded()
        routes.on("$SESSIONS_PATH/s-tablet", status(500))

        runBlocking { viewModel.signOut(viewModel.row("s-tablet").session!!).join() }

        assertEquals(SERVER_FAILURE, viewModel.state.errorMessage)
        assertNull(toasts.current.value)
    }

    @Test
    fun datesRead_asLocalDates_notTheServersTimestamps() {
        val tablet = DeviceRow(null, SessionDTO("s", "iPad", "2026-10-07T20:00:00Z", false, "d"))
        val laptop = DeviceRow(TrustedDeviceDTO("d", "MacBook", null, "2026-10-07T20:00:00.123Z", "2026-11-06T20:00:00Z", false), null)

        assertEquals("Last active: Oct 7, 2026, 8:00 PM", subtitle(tablet, ZoneOffset.UTC, Locale.US).replace(' ', ' '))
        assertEquals("Trusted · not signed in · Last used: Oct 7, 2026, 8:00 PM", subtitle(laptop, ZoneOffset.UTC, Locale.US).replace(' ', ' '))
        assertEquals("Trusted until Nov 6, 2026", trustedUntil(laptop.trusted, ZoneOffset.UTC, Locale.US))
        assertEquals("Trusted", trustedUntil(laptop.trusted!!.copy(expiresAt = "soon"), ZoneOffset.UTC, Locale.US))
        assertNull(trustedUntil(null))
        assertEquals("Last active: —", subtitle(DeviceRow(null, SessionDTO("s", null, null, false, null))))
    }
}
