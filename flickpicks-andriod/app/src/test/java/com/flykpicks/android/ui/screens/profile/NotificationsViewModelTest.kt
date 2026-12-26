package com.flykpicks.android.ui.screens.profile

import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.model.profile.PushTestResultDTO
import com.flykpicks.android.push.DEVICES_PATH
import com.flykpicks.android.push.DEVICE_JSON
import com.flykpicks.android.push.NotificationPermission
import com.flykpicks.android.push.PushRegistrar
import com.flykpicks.android.service.NotificationSettingsService
import com.flykpicks.android.service.PushDeviceService
import com.flykpicks.android.store.LIBRARY
import com.flykpicks.android.store.NotificationFlag
import com.flykpicks.android.store.NotificationPreferencesStore
import com.flykpicks.android.store.PREFS_PATH
import com.flykpicks.android.store.PROMOTIONS
import com.flykpicks.android.store.cat
import com.flykpicks.android.store.prefsJson
import com.flykpicks.android.testing.FIXED_NOW
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

private const val TEST_PATH = "v1/users/me/push-devices/test"

private fun testResult(sendingEnabled: Boolean = true, devices: Int = 1, delivered: Int = 1, removed: Int = 0, failed: Int = 0) =
    """{"sendingEnabled":$sendingEnabled,"devices":$devices,"delivered":$delivered,"removed":$removed,"failed":$failed}"""

/** The screen's own rules (CLI-50), the cases of iOS's "Notification settings (CLI-17)" suite. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var vm: NotificationsViewModel
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, PROMOTIONS)))
        val registrar = PushRegistrar(PushDeviceService(net.api()), { TOKEN }, net.tokenStore, appScope)
        vm = NotificationsViewModel(
            NotificationPreferencesStore(NotificationSettingsService(net.api()), appScope),
            PushDeviceService(net.api()),
            registrar,
            net.clock,
        )
        eventually { vm.state.value.hasLoaded }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.done() = runBlocking { this@done?.join() }

    private val promotionsPush = NotificationFlag.Push("PROMOTIONS")

    // MARK: Asking for the permission

    @Test
    fun turningAPushSwitchOn_asksForThePermission_ifNeverAsked() {
        vm.onPermissionRead(NotificationPermission.NOT_ASKED)
        routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, cat("PROMOTIONS", push = true, email = false))))

        vm.change(promotionsPush, true).done()

        assertTrue(vm.wantsPermissionPrompt)
        assertEquals("the change doesn't wait for the answer", true, vm.state.value.value(promotionsPush))
        vm.onPermissionPromptShown()
        assertFalse(vm.wantsPermissionPrompt)
    }

    @Test
    fun theMasterSwitchOn_asksToo_butNotAnEmailSwitchOrTurningOff() {
        vm.onPermissionRead(NotificationPermission.NOT_ASKED)
        routes.on(PREFS_PATH, json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), PROMOTIONS)))
        routes.on(PREFS_PATH, json(prefsJson(true, cat("LIBRARY_REMINDERS", push = false, email = true), PROMOTIONS)))

        vm.change(NotificationFlag.Email("LIBRARY_REMINDERS"), true).done()
        vm.change(NotificationFlag.Push("LIBRARY_REMINDERS"), false).done()
        assertFalse(vm.wantsPermissionPrompt)

        routes.on(PREFS_PATH, json(prefsJson(false, LIBRARY, PROMOTIONS)), json(prefsJson(true, LIBRARY, PROMOTIONS)))
        vm.change(NotificationFlag.Master, false).done()
        vm.change(NotificationFlag.Master, true).done()
        assertTrue(vm.wantsPermissionPrompt)
    }

    @Test
    fun aRefusedPermission_isNeverAskedForByItself() {
        for (permission in listOf(NotificationPermission.ASK_AGAIN, NotificationPermission.BLOCKED)) {
            vm.onPermissionRead(permission)
            routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, cat("PROMOTIONS", push = true, email = false))))
            routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, PROMOTIONS)))

            vm.change(promotionsPush, true).done()
            vm.change(promotionsPush, false).done()

            assertFalse(permission.name, vm.wantsPermissionPrompt)
        }
    }

    @Test
    fun allowNotifications_asks_evenAfterARefusal() {
        vm.onPermissionRead(NotificationPermission.ASK_AGAIN)

        vm.askPermission()

        assertTrue(vm.wantsPermissionPrompt)
    }

    // MARK: The test push

    @Test
    fun theTestPush_asksForThePermissionFirst_thenSends() {
        vm.onPermissionRead(NotificationPermission.NOT_ASKED)
        routes.on(TEST_PATH, json(testResult()))

        val sending = vm.sendTest()
        assertTrue(vm.wantsPermissionPrompt)
        assertTrue(vm.isSendingTest)
        Thread.sleep(50)
        assertTrue("nothing sent before the answer", routes.requestsTo(TEST_PATH).isEmpty())

        vm.onPermissionPromptShown()
        vm.onPermissionAnswered(NotificationPermission.ALLOWED)
        sending.done()

        assertEquals(1, routes.requestsTo(TEST_PATH).size)
        assertEquals("Sent. It should arrive in a few seconds.", vm.testMessage)
        assertFalse(vm.isSendingTest)
    }

    @Test
    fun aTestThatArrivesUnseen_saysWhere_toTurnNotificationsOn() {
        vm.onPermissionRead(NotificationPermission.BLOCKED)
        routes.on(TEST_PATH, json(testResult()))

        vm.sendTest().done()

        assertFalse(vm.wantsPermissionPrompt)
        assertEquals("Sent, but notifications are turned off for this app in Android Settings, so it won't be shown.", vm.testMessage)
    }

    @Test
    fun aServerThatSendsNothing_saysSo() {
        vm.onPermissionRead(NotificationPermission.ALLOWED)
        routes.on(TEST_PATH, json(testResult(sendingEnabled = false, devices = 1, delivered = 0)))

        vm.sendTest().done()

        assertEquals("This server isn't sending notifications yet, so nothing was sent.", vm.testMessage)
        assertTrue("nothing to register again for", routes.requestsTo(DEVICES_PATH).isEmpty())
    }

    @Test
    fun noInstall_orADeadOne_registersAgain() {
        vm.onPermissionRead(NotificationPermission.ALLOWED)
        routes.on(TEST_PATH, json(testResult(devices = 0, delivered = 0)), json(testResult(delivered = 0, removed = 1)))
        routes.on(DEVICES_PATH, json(DEVICE_JSON), json(DEVICE_JSON))

        vm.sendTest().done()
        assertEquals("This device wasn't registered for notifications yet. It's registering now: try again in 30 seconds.", vm.testMessage)
        routes.awaitRequests(DEVICES_PATH, 1)

        vm.sendTest().done()
        assertEquals("This device's registration had expired. It's registering again: try again in 30 seconds.", vm.testMessage)
        routes.awaitRequests(DEVICES_PATH, 2)
        assertTrue(routes.requestsTo(DEVICES_PATH).all { it.body!!.utf8().contains("\"token\":\"$TOKEN\"") })
    }

    @Test
    fun aRateLimit_saysHowLongToWait() {
        vm.onPermissionRead(NotificationPermission.ALLOWED)
        routes.on(TEST_PATH, rateLimitedJson())

        vm.sendTest().done()

        assertEquals("Wait 300 seconds before sending another test notification.", vm.testMessage)
    }

    @Test
    fun aSecondTap_whileSending_doesNothing() {
        vm.onPermissionRead(NotificationPermission.ALLOWED)
        routes.on(TEST_PATH, json(testResult()))
        val held = routes.hold(TEST_PATH)

        val first = vm.sendTest()
        assertNull(vm.sendTest())
        held.countDown()
        first.done()

        assertEquals(1, routes.requestsTo(TEST_PATH).size)
    }

    @Test
    fun theTestPushWording() {
        fun message(result: String, alerts: Boolean = true) = PushTestText.message(
            net.moshi.adapter(PushTestResultDTO::class.java).fromJson(result)!!,
            alertsAllowed = alerts,
        )
        assertEquals("The notification couldn't be sent. Please try again later.", message(testResult(delivered = 0, failed = 1)))
        assertEquals("Wait 1 second before sending another test notification.", PushTestText.wait(FIXED_NOW.plusMillis(200), FIXED_NOW))
        assertEquals("Wait 2 seconds before sending another test notification.", PushTestText.wait(FIXED_NOW.plusMillis(1200), FIXED_NOW))
        assertEquals("Wait 1 second before sending another test notification.", PushTestText.wait(FIXED_NOW.minusSeconds(5), FIXED_NOW))
    }

    // MARK: The rest

    @Test
    fun aRefusedChange_saysSo_untilDismissed() {
        routes.on(PREFS_PATH, status(500))

        vm.change(promotionsPush, true).done()

        assertEquals(NotificationsViewModel.UPDATE_FAILED, vm.updateError)
        assertEquals(false, vm.state.value.value(promotionsPush))
        vm.dismissError()
        assertNull(vm.updateError)
    }

    @Test
    fun onlyPromotions_carriesConsentWording() {
        assertEquals(
            "News and offers from us. Off unless you turn it on, and you can turn it off here at any time.",
            NotificationCategoryDTO("PROMOTIONS", push = false, email = false).explanation,
        )
        assertNull(NotificationCategoryDTO("LIBRARY_REMINDERS", push = true, email = false).explanation)
        assertNull(NotificationCategoryDTO("ORDER_UPDATES", push = true, email = true).explanation)
    }

    private companion object {
        const val TOKEN = "dKx9fLq2Rk6:APA91bH-the-token-of-this-install_0123456789"
    }
}
