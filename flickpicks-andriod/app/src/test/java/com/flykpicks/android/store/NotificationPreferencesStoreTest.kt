package com.flykpicks.android.store

import com.flykpicks.android.service.NotificationSettingsService
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.status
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

internal const val PREFS_PATH = "v1/users/me/notification-preferences"

/** One category as the server sends it. */
internal fun cat(name: String, push: Boolean, email: Boolean) = """{"category":"$name","push":$push,"email":$email}"""

internal fun prefsJson(pushEnabled: Boolean, vararg categories: String) =
    """{"pushEnabled":$pushEnabled,"categories":[${categories.joinToString(",")}]}"""

/** The account defaults the server lists while the marketplace is off (`NotificationPreferences.defaults()`). */
internal val LIBRARY = cat("LIBRARY_REMINDERS", push = true, email = false)
internal val PROMOTIONS = cat("PROMOTIONS", push = false, email = false)

/**
 * The notification switches (CLI-50), iOS's rules (CLI-17): the master switch is `pushEnabled`,
 * each change sends only its own flag, nothing is queued, and a failure puts back only its own
 * switch.
 */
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

    private fun loaded(json: String = prefsJson(true, LIBRARY, PROMOTIONS)) = store.also {
        routes.on(PREFS_PATH, json(json))
        runBlocking { it.load() }
    }

    private fun shown(flag: NotificationFlag) = store.state.value.value(flag)

    private fun patches() = routes.requestsTo(PREFS_PATH).filter { it.method == "PATCH" }.map { it.body!!.utf8() }

    private fun startChange(flag: NotificationFlag, value: Boolean) = appScope.async { store.change(flag, value) }

    private val master = NotificationFlag.Master
    private val promotionsPush = NotificationFlag.Push("PROMOTIONS")
    private val libraryPush = NotificationFlag.Push("LIBRARY_REMINDERS")
    private val libraryEmail = NotificationFlag.Email("LIBRARY_REMINDERS")

    // MARK: Loading

    @Test
    fun showsTheServersList_inItsOrder_withTheMasterSwitch() {
        loaded(prefsJson(false, PROMOTIONS, LIBRARY))

        val state = store.state.value
        assertEquals(listOf("PROMOTIONS", "LIBRARY_REMINDERS"), state.categories.map { it.category })
        assertFalse(state.pushEnabled)
        assertTrue("a category keeps its own push while the master is off", state.categories[1].push)
        assertTrue(state.hasLoaded)
    }

    @Test
    fun aFailedLoad_saysWhy_onlyWhenTheresNothingToShow() {
        routes.on(PREFS_PATH, status(500))
        runBlocking { store.load() }
        assertEquals(SERVER_FAILURE, store.state.value.errorMessage)

        routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, PROMOTIONS)), status(500))
        runBlocking { store.load() }
        runBlocking { store.load() }
        assertNull(store.state.value.errorMessage)
        assertEquals(2, store.state.value.categories.size)
    }

    // MARK: One flag per change

    @Test
    fun theMasterSwitch_sendsPushEnabledAlone_andLeavesTheCategoriesAsTheyAre() {
        loaded()
        routes.on(PREFS_PATH, json(prefsJson(false, LIBRARY, PROMOTIONS)))

        runBlocking { store.change(master, false) }

        assertEquals(listOf("""{"pushEnabled":false}"""), patches())
        assertEquals(false, shown(master))
        assertEquals("the categories keep their choices", true, shown(libraryPush))
    }

    @Test
    fun theMasterSwitch_staysWhereItsPut_whenTheServerSaysSo() {
        loaded(prefsJson(false, LIBRARY, PROMOTIONS))
        routes.on(PREFS_PATH, json(prefsJson(true, LIBRARY, PROMOTIONS)))

        runBlocking { store.change(master, true) }

        assertEquals(listOf("""{"pushEnabled":true}"""), patches())
        assertEquals(true, shown(master))
    }

    @Test
    fun aCategorySwitch_sendsOnlyItsOwnFlag() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(true, LIBRARY, cat("PROMOTIONS", push = true, email = false))),
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), cat("PROMOTIONS", push = true, email = false))),
        )

        runBlocking { store.change(promotionsPush, true) }
        runBlocking { store.change(libraryEmail, true) }

        assertEquals(
            listOf("""{"category":"PROMOTIONS","push":true}""", """{"category":"LIBRARY_REMINDERS","email":true}"""),
            patches(),
        )
        assertEquals(true, shown(promotionsPush))
        assertEquals(true, shown(libraryEmail))
    }

    @Test
    fun settingASwitchToWhatItShows_sendsNothing() {
        loaded()

        runBlocking { store.change(libraryPush, true) }
        runBlocking { store.change(master, true) }
        runBlocking { store.change(NotificationFlag.Push("ORDER_UPDATES"), true) }

        assertTrue(patches().isEmpty())
    }

    @Test
    fun beforeALoad_theMasterSwitchSendsNothing() {
        runBlocking { store.change(master, true) }

        assertTrue(patches().isEmpty())
    }

    // MARK: Nothing queued

    @Test
    fun changesSentTogether_allGoAtOnce() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(true, LIBRARY, cat("PROMOTIONS", push = true, email = false))),
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), cat("PROMOTIONS", push = true, email = false))),
        )
        val held = routes.hold(PREFS_PATH)

        val first = startChange(promotionsPush, true)
        routes.awaitRequests(PREFS_PATH, 2)
        val second = startChange(libraryEmail, true)
        routes.awaitRequests(PREFS_PATH, 3)
        assertEquals("the second didn't wait for the first", 2, patches().size)

        held.countDown()
        runBlocking { first.await(); second.await() }
        assertEquals(true, shown(promotionsPush))
        assertEquals(true, shown(libraryEmail))
    }

    // MARK: Failures

    @Test
    fun aFailedChange_putsBackOnlyItsOwnSwitch_andThrows() {
        loaded()
        routes.on(
            PREFS_PATH,
            errorJson(400, "invalid_request", "Unknown notification category"),
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), PROMOTIONS)),
        )
        val held = routes.hold(PREFS_PATH)

        val failing = startChange(promotionsPush, true)
        routes.awaitRequests(PREFS_PATH, 2)
        runBlocking { store.change(libraryEmail, true) }
        held.countDown()

        try {
            runBlocking { failing.await() }
            fail("Expected the refusal")
        } catch (_: Exception) {
        }
        assertEquals(false, shown(promotionsPush))
        assertEquals("the other change stands", true, shown(libraryEmail))
    }

    @Test
    fun anAnswer_doesntOverwriteASwitchStillInFlight() {
        loaded()
        routes.on(
            PREFS_PATH,
            // The held one's answer, then the other's, which doesn't know of the held one yet.
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), cat("PROMOTIONS", push = true, email = false))),
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), PROMOTIONS)),
        )
        val held = routes.hold(PREFS_PATH)

        val inFlight = startChange(promotionsPush, true)
        routes.awaitRequests(PREFS_PATH, 2)
        runBlocking { store.change(libraryEmail, true) }
        assertEquals("still showing what the user chose", true, shown(promotionsPush))

        held.countDown()
        runBlocking { inFlight.await() }
        assertEquals(true, shown(promotionsPush))
        assertEquals(true, shown(libraryEmail))
    }

    @Test
    fun anOlderChangesFailure_leavesANewerChangeAlone() {
        loaded()
        routes.on(PREFS_PATH, status(500), json(prefsJson(true, LIBRARY, PROMOTIONS)))
        val heldOlder = routes.hold(PREFS_PATH)
        val older = startChange(libraryPush, false)
        routes.awaitRequests(PREFS_PATH, 2)
        val heldNewer = routes.hold(PREFS_PATH)
        val newer = startChange(libraryPush, true)
        routes.awaitRequests(PREFS_PATH, 3)

        heldOlder.countDown()
        runBlocking { older.await() } // no refusal thrown, so the screen shows no error
        assertEquals("the newer change still shows", true, shown(libraryPush))

        heldNewer.countDown()
        runBlocking { newer.await() }
        assertEquals(true, shown(libraryPush))
    }

    @Test
    fun aFailedChange_goesBackToTheServersLastAnswer() {
        loaded()
        routes.on(
            PREFS_PATH,
            status(500),
            // Another device turned Promotions on meanwhile; this answer says so.
            json(prefsJson(true, cat("LIBRARY_REMINDERS", push = true, email = true), cat("PROMOTIONS", push = true, email = false))),
        )
        val held = routes.hold(PREFS_PATH)

        val failing = startChange(promotionsPush, true)
        routes.awaitRequests(PREFS_PATH, 2)
        runBlocking { store.change(libraryEmail, true) }
        held.countDown()

        runCatching { runBlocking { failing.await() } }
        assertEquals("the server's last answer, not what showed before", true, shown(promotionsPush))
    }

    // MARK: Loads

    @Test
    fun aLoadSentBeforeAChangesAnswer_doesntUndoIt() {
        loaded()
        routes.on(
            PREFS_PATH,
            json(prefsJson(true, LIBRARY, PROMOTIONS)),
            json(prefsJson(true, LIBRARY, cat("PROMOTIONS", push = true, email = false))),
        )
        val held = routes.hold(PREFS_PATH)

        val loading = appScope.async { store.load() }
        routes.awaitRequests(PREFS_PATH, 2)
        runBlocking { store.change(promotionsPush, true) }
        held.countDown()
        runBlocking { loading.await() }

        assertEquals(true, shown(promotionsPush))
    }

    // MARK: Accounts

    @Test
    fun aChangeOfAccount_dropsEverything_includingAnAnswerOnItsWay() {
        loaded()
        routes.on(PREFS_PATH, json(prefsJson(false, LIBRARY, PROMOTIONS)))
        val held = routes.hold(PREFS_PATH)
        val sending = startChange(master, false)

        store.reset()
        held.countDown()
        runBlocking { sending.await() }

        assertEquals(NotificationPreferencesState(), store.state.value)
    }
}
