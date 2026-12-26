package com.flykpicks.android.ui.screens.library

import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.testing.HEAT_BLURAY
import com.flykpicks.android.testing.HEAT_DVD
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.LIBRARY_RESTORE_PATH
import com.flykpicks.android.testing.PEAKS_BLURAY
import com.flykpicks.android.testing.PREVIOUSLY_OWNED_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.TestStores
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.heatChangedJson
import com.flykpicks.android.testing.heatJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.libraryPageJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.twinPeaksJson
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.util.DateFormatting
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

/** The Previously Owned screen (CLI-63), against the production networking stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class PreviouslyOwnedViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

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

    private val stores by lazy { TestStores(net, appScope) }
    private val toasts by lazy { ToastStore(appScope) }

    private val soldDvd = HEAT_DVD.copy(noLongerOwnedAt = "\"2026-12-03T12:00:00Z\"", noLongerOwnedReason = "\"SOLD\"")
    private val removedBluray = HEAT_BLURAY.copy(
        format = "BLURAY", alsoIncludes = """["DVD"]""", missingFormats = """["DVD"]""",
        noLongerOwnedAt = "\"2026-11-20T12:00:00Z\"",
    )
    private val gaveAwayPeaks = PEAKS_BLURAY.copy(noLongerOwnedAt = "\"2026-10-01T12:00:00Z\"", noLongerOwnedReason = "\"gave_away\"")

    /** The screen, once its first read is in. */
    private fun viewModel(): PreviouslyOwnedViewModel {
        // The genre names fill in as titles are mapped.
        runBlocking { stores.genres.loadIfNeeded() }
        return PreviouslyOwnedViewModel(LibraryService(net.api(), net.genres), stores.library, toasts)
            .also { vm -> eventually { vm.hasLoaded || vm.loadError != null } }
    }

    private fun Job?.await() = runBlocking { this@await?.join() }

    @Test
    fun opening_readsTheFirstPage_oneEntryPerTitle_withEachCopysReasonAndDate() {
        routes.on(PREVIOUSLY_OWNED_PATH, json(libraryPageJson(heatJson(soldDvd, removedBluray), twinPeaksJson(gaveAwayPeaks))))

        val vm = viewModel()

        assertEquals("page=1&limit=100", routes.requestsTo(PREVIOUSLY_OWNED_PATH).single().url.encodedQuery)
        assertEquals("library.detail", routes.requestsTo(PREVIOUSLY_OWNED_PATH).single().headers["X-Flyk-Source"])
        assertEquals(listOf("heat", "peaks"), vm.titles.map { it.titleId })
        val (sold, removed) = vm.titles[0].copies
        assertEquals(NoLongerOwnedReason.SOLD, sold.reason)
        assertEquals("Sold ${DateFormatting.displayDate("2026-12-03T12:00:00Z")}", PreviouslyOwnedText.leftLine(sold))
        assertNull("no reason given", removed.reason)
        assertEquals("Removed ${DateFormatting.displayDate("2026-11-20T12:00:00Z")}", PreviouslyOwnedText.leftLine(removed))
        assertEquals("DVD missing", removed.item.missingLine)
        assertEquals(listOf(MediaFormat.DVD), removed.item.missingFormats)
        val gaveAway = vm.titles[1].copies.single()
        assertEquals("a reason in any case", NoLongerOwnedReason.GAVE_AWAY, gaveAway.reason)
        assertTrue(PreviouslyOwnedText.leftLine(gaveAway).startsWith("Gave away "))
        assertFalse(vm.hasMore)
        assertTrue("the library isn't read for this", routes.requestsTo(LIBRARY_PATH).isEmpty())
    }

    @Test
    fun nothingRemoved_isTheEmptyState() {
        routes.on(PREVIOUSLY_OWNED_PATH, json(libraryPageJson()))

        val vm = viewModel()

        assertTrue(vm.hasLoaded)
        assertTrue(vm.titles.isEmpty())
        assertNull(vm.loadError)
    }

    @Test
    fun theNextPage_isReadOnRequest_andATitleAlreadyShownIsShownOnce() {
        routes.on(
            PREVIOUSLY_OWNED_PATH,
            json(libraryPageJson(heatJson(soldDvd), page = 1, totalPages = 2)),
            json(libraryPageJson(heatJson(soldDvd), twinPeaksJson(gaveAwayPeaks), page = 2, totalPages = 2)),
        )
        val vm = viewModel()
        assertTrue(vm.hasMore)

        vm.loadMore().await()

        assertEquals(listOf("page=1&limit=100", "page=2&limit=100"), routes.requestsTo(PREVIOUSLY_OWNED_PATH).map { it.url.encodedQuery })
        assertEquals(listOf("heat", "peaks"), vm.titles.map { it.titleId })
        assertFalse(vm.hasMore)
        assertNull("no page after the last", vm.loadMore())
    }

    @Test
    fun aFirstPageThatFails_saysSo_andTryAgainReadsIt() {
        routes.on(PREVIOUSLY_OWNED_PATH, status(500), json(libraryPageJson(heatJson(soldDvd))))

        val vm = viewModel()
        assertEquals("Couldn't load your previously owned copies.", vm.loadError)

        vm.load().await()
        assertNull(vm.loadError)
        assertEquals(listOf("heat"), vm.titles.map { it.titleId })
    }

    @Test
    fun aLaterPageThatFails_keepsWhatIsShown_andCanBeTriedAgain() {
        routes.on(
            PREVIOUSLY_OWNED_PATH,
            json(libraryPageJson(heatJson(soldDvd), page = 1, totalPages = 2)),
            status(500),
            json(libraryPageJson(twinPeaksJson(gaveAwayPeaks), page = 2, totalPages = 2)),
        )
        val vm = viewModel()

        vm.loadMore().await()
        assertTrue(vm.moreFailed)
        assertEquals(listOf("heat"), vm.titles.map { it.titleId })

        vm.loadMore().await()
        assertFalse(vm.moreFailed)
        assertEquals(listOf("heat", "peaks"), vm.titles.map { it.titleId })
    }

    @Test
    fun restore_putsTheCopyBackInTheLibrary_takesItOffTheList_andSaysSo() {
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(HEAT_BLURAY))))
        runBlocking { stores.library.load() }
        routes.on(PREVIOUSLY_OWNED_PATH, json(libraryPageJson(heatJson(soldDvd), twinPeaksJson(gaveAwayPeaks))))
        routes.on(LIBRARY_RESTORE_PATH, json(heatChangedJson(HEAT_DVD, HEAT_BLURAY)))
        val vm = viewModel()

        vm.restore(vm.titles[0].copies.single()).await()

        assertEquals("""{"mediaInventoryItemID":"heat-dvd"}""", routes.bodyOf(LIBRARY_RESTORE_PATH))
        assertEquals("library.detail", routes.requestsTo(LIBRARY_RESTORE_PATH).single().headers["X-Flyk-Source"])
        assertEquals(listOf("heat-dvd", "heat-bluray"), stores.library.state.value.items.map { it.id })
        assertEquals("the title's last copy here takes the title with it", listOf("peaks"), vm.titles.map { it.titleId })
        assertEquals(ToastMessage("Back in your library"), toasts.current.value)
        assertTrue(vm.restoring.isEmpty())
    }

    @Test
    fun aCopyAnotherDeviceRestoredFirst_leavesTheList_andTheLibraryIsReadAgain() {
        routes.on(PREVIOUSLY_OWNED_PATH, json(libraryPageJson(heatJson(soldDvd, removedBluray))))
        routes.on(LIBRARY_RESTORE_PATH, errorJson(409, "copy_still_owned", "That copy is owned."))
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(HEAT_DVD))))
        val vm = viewModel()

        vm.restore(vm.titles[0].copies[0]).await()

        assertNull(vm.restoreError)
        assertEquals(ToastMessage("This copy is already back in your library."), toasts.current.value)
        assertEquals(listOf("heat-bluray"), vm.titles.single().copies.map { it.item.id })
        assertEquals("EP-043, never the title's own read", 1, routes.requestsTo(LIBRARY_PATH).size)
        assertEquals(listOf("heat-dvd"), stores.library.state.value.items.map { it.id })
    }

    @Test
    fun aRestoreThatFails_keepsTheCopyListed_andSaysWhy_untilDismissed() {
        routes.on(PREVIOUSLY_OWNED_PATH, json(libraryPageJson(heatJson(soldDvd))))
        routes.on(LIBRARY_RESTORE_PATH, status(500))
        val vm = viewModel()

        vm.restore(vm.titles[0].copies[0]).await()

        assertTrue(vm.restoreError != null)
        assertEquals(1, vm.titles.single().copies.size)
        assertNull(toasts.current.value)
        vm.dismissRestoreError()
        assertNull(vm.restoreError)
    }
}
