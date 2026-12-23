package com.flykpicks.android.store

import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.service.NotificationSettingsService
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.screens.profile.NotificationsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

private const val PREFS_PATH = "v1/users/me/notification-preferences"

/** One category as the server sends it. */
private fun cat(name: String, push: Boolean, email: Boolean) = """{"category":"$name","push":$push,"email":$email}"""

/** The server's answer: `pushEnabled` is always true, since no endpoint changes it. */
private fun prefsJson(vararg categories: String) = """{"pushEnabled":true,"categories":[${categories.joinToString(",")}]}"""

/** The account defaults (`NotificationPreferences.defaults()`). */
private val DEFAULTS = arrayOf(
    cat("ORDER_UPDATES", push = true, email = true),
    cat("PRICE_DROPS", push = true, email = false),
    cat("NEW_LISTINGS", push = false, email = true),
)

/** Notification choices: shown at once, sent in order, put back when refused; and the screen's error. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationPreferencesStoreTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var store: NotificationPreferencesStore
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        store = NotificationPreferencesStore(NotificationSettingsService(net.api()), appScope)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun loaded(vararg categories: String = DEFAULTS) = store.also {
        routes.on(PREFS_PATH, json(prefsJson(*categories)))
        runBlocking { it.load() }
    }

    private fun shown(name: String) = store.state.value.categories.single { it.category == name }

    private fun patches() = routes.requestsTo(PREFS_PATH).filter { it.method == "PATCH" }.map { it.body!!.utf8() }

    private fun startSet(change: NotificationCategoryDTO) = appScope.async { store.set(change) }

    // MARK: Loading

    @Test
    fun loading_showsTheCategories_inTheServersOrder() {
        loaded()

        val state = store.state.value
        assertEquals(listOf("ORDER_UPDATES", "PRICE_DROPS", "NEW_LISTINGS"), state.categories.map { it.category })
        assertEquals("Order Updates", state.categories[0].displayName)
        assertTrue(state.hasLoaded)
        assertTrue(state.pushOn)
    }

    @Test
    fun aFailedLoad_saysWhy_onlyWhenTheresNothingToShow() {
        routes.on(PREFS_PATH, status(500))
        runBlocking { store.load() }
        assertEquals(SERVER_FAILURE, store.state.value.errorMessage)

        routes.on(PREFS_PATH, json(prefsJson(*DEFAULTS)), status(500))
        runBlocking { store.load() }
        runBlocking { store.load() }
        assertNull(store.state.value.errorMessage)
        assertEquals(3, store.state.value.categories.size)
    }

    // MARK: Changing one

    @Test
    fun aChange_showsAtOnce_andSendsTheCategorysBothChannels() {
        loaded()
        routes.on(PREFS_PATH, json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), *DEFAULTS.drop(1).toTypedArray())))
        val held = routes.hold(PREFS_PATH)

        val sending = startSet(shown("ORDER_UPDATES").copy(push = false))
        assertFalse(shown("ORDER_UPDATES").push)
        held.countDown()
        runBlocking { sending.await() }

        assertEquals(listOf("""{"category":"ORDER_UPDATES","push":false,"email":true}"""), patches())
        assertFalse(shown("ORDER_UPDATES").push)
    }

    @Test
    fun aRefusedChange_putsTheOldValueBack_andThrows() {
        loaded()
        routes.on(PREFS_PATH, errorJson(400, "invalid_request", "Unknown notification category: X"))

        try {
            runBlocking { store.set(shown("PRICE_DROPS").copy(email = true)) }
            fail("Expected the refusal")
        } catch (_: Exception) {
        }

        assertFalse(shown("PRICE_DROPS").email)
    }

    @Test
    fun changes_goOneAtATime_soTheServerCantUndoOneWithAnother() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), *DEFAULTS.drop(1).toTypedArray())),
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), cat("PRICE_DROPS", push = false, email = false), DEFAULTS[2])),
        )
        val held = routes.hold(PREFS_PATH)

        val first = startSet(shown("ORDER_UPDATES").copy(push = false))
        val second = startSet(shown("PRICE_DROPS").copy(push = false))
        routes.awaitRequests(PREFS_PATH, 2)
        Thread.sleep(100)
        assertEquals("the second waits for the first", 1, patches().size)
        assertFalse(shown("PRICE_DROPS").push)

        held.countDown()
        runBlocking { first.await(); second.await() }

        assertEquals(2, patches().size)
        assertFalse(shown("ORDER_UPDATES").push)
        assertFalse(shown("PRICE_DROPS").push)
    }

    @Test
    fun aSecondChangeToTheSameCategory_staysShown_whileTheFirstAnswers() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), *DEFAULTS.drop(1).toTypedArray())),
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = false), *DEFAULTS.drop(1).toTypedArray())),
        )
        val held = routes.hold(PREFS_PATH)

        val first = startSet(shown("ORDER_UPDATES").copy(push = false))
        val second = startSet(shown("ORDER_UPDATES").copy(email = false))
        assertEquals(NotificationCategoryDTO("ORDER_UPDATES", push = false, email = false), shown("ORDER_UPDATES"))
        held.countDown()
        runBlocking { first.await() }
        assertFalse("the first answer doesn't bring email back", shown("ORDER_UPDATES").email)
        runBlocking { second.await() }

        assertEquals(NotificationCategoryDTO("ORDER_UPDATES", push = false, email = false), shown("ORDER_UPDATES"))
    }

    // MARK: The master switch

    @Test
    fun pushOff_turnsOffEveryCategorysPush_andStaysOff_thoughTheServerKeepsPushEnabled() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), DEFAULTS[1], DEFAULTS[2])),
            json(prefsJson(cat("ORDER_UPDATES", push = false, email = true), cat("PRICE_DROPS", push = false, email = false), DEFAULTS[2])),
        )

        runBlocking { store.setPushForAll(false) }

        assertEquals(
            listOf(
                """{"category":"ORDER_UPDATES","push":false,"email":true}""",
                """{"category":"PRICE_DROPS","push":false,"email":false}""",
            ),
            patches(),
        )
        assertFalse(store.state.value.pushOn)
        assertTrue(store.state.value.categories.none { it.push })
    }

    @Test
    fun pushOn_turnsOnEveryCategorysPush() {
        loaded(cat("ORDER_UPDATES", push = false, email = true), cat("PRICE_DROPS", push = false, email = false))
        routes.on(
            PREFS_PATH,
            json(prefsJson(cat("ORDER_UPDATES", push = true, email = true), cat("PRICE_DROPS", push = false, email = false))),
            json(prefsJson(cat("ORDER_UPDATES", push = true, email = true), cat("PRICE_DROPS", push = true, email = false))),
        )

        runBlocking { store.setPushForAll(true) }

        assertEquals(2, patches().size)
        assertTrue(store.state.value.categories.all { it.push })
    }

    @Test
    fun aMasterChange_thatPartlyFails_putsBackOnlyWhatWasRefused() {
        loaded()
        routes.on(
            PREFS_PATH,
            status(500),
            json(prefsJson(DEFAULTS[0], cat("PRICE_DROPS", push = false, email = false), DEFAULTS[2])),
        )

        val failed = runCatching { runBlocking { store.setPushForAll(false) } }

        assertTrue(failed.isFailure)
        assertEquals(2, patches().size)
        assertTrue("refused, so back on", shown("ORDER_UPDATES").push)
        assertFalse(shown("PRICE_DROPS").push)
    }

    // MARK: Accounts

    @Test
    fun aChangeOfAccount_dropsEverything_includingAnAnswerOnItsWay() {
        loaded()
        routes.on(PREFS_PATH, json(prefsJson(cat("ORDER_UPDATES", push = false, email = true))))
        val held = routes.hold(PREFS_PATH)
        val sending = startSet(shown("ORDER_UPDATES").copy(push = false))

        store.reset()
        held.countDown()
        runBlocking { sending.await() }

        assertEquals(NotificationPreferencesState(), store.state.value)
    }

    // MARK: The screen

    @Test
    fun theScreen_loadsOnOpening_andSaysWhenAChangeIsRefused() {
        routes.on(PREFS_PATH, json(prefsJson(*DEFAULTS)), status(500))
        val vm = NotificationsViewModel(store)
        eventually { vm.state.value.hasLoaded }

        runBlocking { vm.setEmail(vm.state.value.categories[1], true).join() }

        assertEquals(NotificationsViewModel.UPDATE_FAILED, vm.updateError)
        assertFalse(vm.state.value.categories[1].email)
        vm.dismissError()
        assertNull(vm.updateError)
    }
}
