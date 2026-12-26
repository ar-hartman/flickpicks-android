package com.flykpicks.android.store

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.model.LibraryTitleChange
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.GenreService
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.service.LibraryRestoreError
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.service.LibraryUpdateError
import com.flykpicks.android.testing.LIBRARY_MISSING_PATH
import com.flykpicks.android.testing.LIBRARY_RESTORE_PATH
import com.flykpicks.android.testing.HEAT_BLURAY
import com.flykpicks.android.testing.HEAT_DVD
import com.flykpicks.android.testing.LIBRARY_ADD_PATH
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.LIBRARY_REMOVE_PATH
import com.flykpicks.android.testing.LIBRARY_SEASONS_PATH
import com.flykpicks.android.testing.LIBRARY_UPDATE_PATH
import com.flykpicks.android.testing.PEAKS_BLURAY
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.TestCopy
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.heatChangedJson
import com.flykpicks.android.testing.heatJson
import com.flykpicks.android.testing.inventoryTitleJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.libraryPageJson
import com.flykpicks.android.testing.libraryTitlePath
import com.flykpicks.android.testing.mutationJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.twinPeaksChangedJson
import com.flykpicks.android.testing.twinPeaksJson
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** The library's shared state, against the production networking stack. */
class LibraryStoreTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()

    // Stands in for the application scope: requests keep running whatever the caller does.
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
    }

    private val genreStore by lazy { GenreStore(GenreService(net.api(), net.genres)) }

    private fun store() = LibraryStore(LibraryService(net.api(), net.genres), genreStore, appScope)

    /** A store that has loaded Heat (DVD and Blu-Ray) and Twin Peaks. */
    private fun loadedStore(): LibraryStore = store().also {
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))
        runBlocking { it.load() }
    }

    private val LibraryStore.ids: List<String> get() = state.value.items.map { it.id }

    private val heat = MediaItemImpl(
        id = "heat", flyksId = "heat", title = "Heat", mediaType = MediaType.FILM, originalLanguage = "en",
        genre = "Crime", popularity = 0.0, releaseDate = "1995-12-15", voteAverage = 0.0, voteCount = 0,
        posterUrl = null, overview = "",
    )
    private val twinPeaks = heat.copy(id = "peaks", flyksId = "peaks", title = "Twin Peaks", mediaType = MediaType.TV)

    private fun failureOf(block: suspend () -> Unit): Throwable? = runBlocking { runCatching { block() }.exceptionOrNull() }

    // MARK: Loading

    @Test
    fun load_readsEveryPage_afterTheGenres_andFlattensToOneItemPerCopy() {
        routes.on(
            LIBRARY_PATH,
            json(libraryPageJson(heatJson(), page = 1, totalPages = 2)),
            json(libraryPageJson(twinPeaksJson(), page = 2, totalPages = 2)),
        )
        val store = store()

        runBlocking { store.load() }

        val state = store.state.value
        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), state.items.map { it.id })
        assertEquals("Crime • Drama", state.items.first().genre)
        assertEquals("Mystery • Drama", state.items.last().genre)
        assertTrue(state.hasLoaded)
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertEquals(listOf("v1/genres", LIBRARY_PATH, LIBRARY_PATH), routes.paths())
        assertEquals(
            listOf("page=1&limit=100", "page=2&limit=100"),
            routes.requestsTo(LIBRARY_PATH).map { it.url.encodedQuery },
        )
    }

    @Test
    fun load_keepsATitleOnce_whenItShowsUpOnTwoPages() {
        routes.on(
            LIBRARY_PATH,
            json(libraryPageJson(heatJson(), page = 1, totalPages = 2)),
            json(libraryPageJson(heatJson(), twinPeaksJson(), page = 2, totalPages = 2)),
        )
        val store = store()

        runBlocking { store.load() }

        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun emptyLibrary_isLoaded_notMissing() {
        routes.on(LIBRARY_PATH, json(libraryPageJson()))
        val store = store()
        assertFalse(store.state.value.hasLoaded)

        runBlocking { store.load() }

        assertTrue(store.state.value.hasLoaded)
        assertTrue(store.state.value.items.isEmpty())
        assertEquals(1, routes.requestsTo(LIBRARY_PATH).size)
    }

    @Test
    fun failedLoad_setsTheMessage_andKeepsWhatWasThere() {
        val store = loadedStore()
        routes.on(LIBRARY_PATH, status(500))

        runBlocking { store.load() }

        assertEquals("Couldn't load your library. Please try again.", store.state.value.errorMessage)
        assertEquals(3, store.state.value.items.size)
        assertFalse(store.state.value.isLoading)
    }

    @Test
    fun failedFirstLoad_isNotLoaded_andTheNextLoadClearsTheMessage() {
        val store = store()
        routes.on(LIBRARY_PATH, status(500), json(libraryPageJson(heatJson())))

        runBlocking { store.load() }
        assertFalse(store.state.value.hasLoaded)
        assertEquals("Couldn't load your library. Please try again.", store.state.value.errorMessage)

        runBlocking { store.load() }
        assertTrue(store.state.value.hasLoaded)
        assertNull(store.state.value.errorMessage)
    }

    @Test
    fun loadWithoutAConnection_saysSo() {
        val store = store()
        server.close()

        runBlocking { store.load() }

        assertEquals("No internet connection. Check your connection and try again.", store.state.value.errorMessage)
        assertFalse(store.state.value.isLoading)
    }

    @Test
    fun loadsThatOverlap_shareOneFetch() {
        val store = store()
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson())))
        val inFlight = routes.hold(LIBRARY_PATH)

        val first = appScope.async { store.load() }
        val second = appScope.async { store.load() }
        assertTrue(store.state.value.isLoading)
        inFlight.countDown()
        runBlocking { first.await(); second.await() }

        assertEquals(1, routes.requestsTo(LIBRARY_PATH).size)
        assertEquals(listOf("heat-dvd", "heat-bluray"), store.ids)
    }

    @Test
    fun genres_areRetriedByTheNextLoad_whenTheyFailed() {
        val store = store()
        routes.on("v1/genres", status(500))
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson())), json(libraryPageJson(heatJson())))

        runBlocking { store.load() }
        assertEquals("—", store.state.value.items.first().genre)

        runBlocking { store.load() }
        assertEquals("Crime • Drama", store.state.value.items.first().genre)
        assertEquals(2, routes.requestsTo("v1/genres").size)
    }

    // MARK: Lookups

    @Test
    fun lookups_byCopy_byTitle_andBySeason() {
        val state = loadedStore().state.value

        assertEquals(MediaFormat.BLURAY, state.item("heat-bluray")?.format)
        assertNull(state.item("heat"))
        assertEquals(listOf("heat-dvd", "heat-bluray"), state.items(forTitleId = "heat").map { it.id })
        assertTrue(state.isSeasonOwned(2, titleId = "peaks"))
        assertFalse(state.isSeasonOwned(3, titleId = "peaks"))
        assertFalse(state.isSeasonOwned(1, titleId = "nope"))
    }

    // MARK: Removing

    @Test
    fun removeItem_hidesTheCopyAtOnce_thenTakesTheServersTitle() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))
        val inFlight = routes.hold(LIBRARY_REMOVE_PATH)

        val removal = appScope.async { store.removeItem("heat-dvd") }
        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        inFlight.countDown()
        runBlocking { removal.await() }

        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        assertEquals("""{"mediaInventoryItemID":"heat-dvd"}""", routes.bodyOf(LIBRARY_REMOVE_PATH))
    }

    @Test
    fun removeItem_refused_bringsTheCopyBack_whereItWas() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, errorJson(400, "bad_request", "Listed for sale."))

        val error = failureOf { store.removeItem("heat-bluray") }

        assertEquals(LibraryRemoveError.CantRemove, error)
        assertEquals("Couldn't remove this item.", (error as LibraryRemoveError).userMessage)
        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun removeItem_anyOtherFailure_isRetryable_andAlsoRollsBack() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, status(500))
        assertEquals(LibraryRemoveError.Retryable, failureOf { store.removeItem("heat-dvd") })
        assertEquals(3, store.state.value.items.size)

        server.close()
        val offline = failureOf { store.removeItem("heat-dvd") }
        assertEquals(LibraryRemoveError.Retryable, offline)
        assertEquals("Something went wrong. Try again.", (offline as LibraryRemoveError).userMessage)
        assertEquals(3, store.state.value.items.size)
    }

    // MARK: Editing

    @Test
    fun updateItem_showsTheChangeAtOnce_thenTakesTheServersTitle() {
        val store = loadedStore()
        val saved = HEAT_DVD.copy(format = "FOUR_K_ULTRA_HD", condition = "NEW")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(saved, HEAT_BLURAY)))
        val inFlight = routes.hold(LIBRARY_UPDATE_PATH)

        val update = appScope.async { store.updateItem("heat-dvd", MediaFormat.UHD_4K, ItemCondition.NEW) }
        assertEquals(MediaFormat.UHD_4K, store.state.value.item("heat-dvd")?.format)
        assertEquals(ItemCondition.NEW, store.state.value.item("heat-dvd")?.condition)
        inFlight.countDown()
        runBlocking { update.await() }

        assertEquals(MediaFormat.UHD_4K, store.state.value.item("heat-dvd")?.format)
        assertEquals(3, store.state.value.items.size)
    }

    @Test
    fun updateItem_failure_putsTheOldValuesBack_andPassesTheErrorOn() {
        val store = loadedStore()
        routes.on(LIBRARY_UPDATE_PATH, errorJson(409, "conflict", "That copy is in an open order."))

        val error = failureOf { store.updateItem("heat-dvd", MediaFormat.VHS, ItemCondition.ACCEPTABLE) }

        assertEquals("That copy is in an open order.", (error as ApiError.Http).userMessage)
        assertEquals(MediaFormat.DVD, store.state.value.item("heat-dvd")?.format)
        assertEquals(ItemCondition.GOOD, store.state.value.item("heat-dvd")?.condition)
    }

    @Test
    fun updateOwnedSeasons_sendsTheSeasons_andTakesTheServersTitle() {
        val store = loadedStore()
        routes.on(
            LIBRARY_SEASONS_PATH,
            json(twinPeaksChangedJson(PEAKS_BLURAY.copy(seasons = listOf(1, 2, 3)))),
            json(twinPeaksChangedJson(PEAKS_BLURAY.copy(seasons = null))),
        )

        runBlocking { store.updateOwnedSeasons("peaks-bluray", listOf(1, 2, 3), selectAllSeasons = false) }
        assertTrue(store.state.value.isSeasonOwned(3, titleId = "peaks"))
        runBlocking { store.updateOwnedSeasons("peaks-bluray", ownedSeasons = null, selectAllSeasons = true) }
        assertNull(store.state.value.item("peaks-bluray")?.ownedSeasons)

        assertEquals(
            listOf(
                """{"mediaInventoryItemID":"peaks-bluray","ownedSeasons":[1,2,3],"selectAllSeasons":false}""",
                """{"mediaInventoryItemID":"peaks-bluray","selectAllSeasons":true}""",
            ),
            routes.requestsTo(LIBRARY_SEASONS_PATH).map { it.body!!.utf8() },
        )
    }

    @Test
    fun addFromSearchItem_beforeTheLibraryHasLoaded_sendsTheTitle_andHoldsOnlyThatTitle() {
        val store = store()
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson(HEAT_DVD), 201))
        runBlocking { store.addFromSearchItem(heat, MediaFormat.DVD, ItemCondition.GOOD) }

        assertEquals(listOf("heat-dvd"), store.ids)
        assertFalse("a mutation's answer is one title, not the library", store.state.value.hasLoaded)
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"DVD","condition":"GOOD","selectAllSeasons":false}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    // MARK: Applying one title (DEC-40)

    private val arrivalDvd = TestCopy("arrival-dvd")

    private fun arrivalJson(vararg copies: TestCopy = arrayOf(arrivalDvd)) =
        inventoryTitleJson("arrival", "Arrival", *copies, genreIds = "[35]")

    @Test
    fun aChange_replacesOnlyItsTitlesCopies_whereTheTitleWas() {
        val store = store()
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson(), arrivalJson())))
        runBlocking { store.load() }
        val heatBefore = store.state.value.items(forTitleId = "heat")
        val peaksDvd = TestCopy("peaks-dvd", format = "DVD", seasons = listOf(3))
        routes.on(LIBRARY_ADD_PATH, json(twinPeaksChangedJson(PEAKS_BLURAY, peaksDvd)))

        runBlocking { store.addFromSearchItem(twinPeaks, MediaFormat.DVD, ItemCondition.GOOD, listOf(3), selectAllSeasons = false) }

        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray", "peaks-dvd", "arrival-dvd"), store.ids)
        assertEquals("the other titles are the ones the load brought", heatBefore, store.state.value.items(forTitleId = "heat"))
        assertTrue(store.state.value.isSeasonOwned(3, titleId = "peaks"))
    }

    @Test
    fun removingATitlesLastCopy_dropsTheTitle_andNothingElse() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("peaks", title = null)))

        runBlocking { store.removeItem("peaks-bluray") }

        assertEquals(listOf("heat-dvd", "heat-bluray"), store.ids)
        assertTrue(store.state.value.items(forTitleId = "peaks").isEmpty())
    }

    @Test
    fun addingATitleTheLibraryDoesNotHave_putsItLast() {
        val store = loadedStore()
        routes.on(LIBRARY_ADD_PATH, json(mutationJson("arrival", arrivalJson()), 201))
        val arrival = heat.copy(id = "arrival", flyksId = "arrival", title = "Arrival")

        runBlocking { store.addFromSearchItem(arrival, MediaFormat.DVD, ItemCondition.GOOD) }

        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray", "arrival-dvd"), store.ids)
        assertEquals("genres resolve as on a load", "Comedy", store.state.value.item("arrival-dvd")?.genre)
    }

    @Test
    fun aMutationAnswer_withoutTheSixFieldsCli16Removed_decodes() {
        // inventoryTitleJson already leaves them out; this pins it against the field list.
        listOf("\"id\"", "poster_path", "backdrop_path", "\"adult\"", "date_created", "date_refreshed").forEach {
            assertFalse("$it is no longer sent", heatJson().contains(it))
        }
        val store = loadedStore()
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(HEAT_DVD.copy(condition = "NEW"), HEAT_BLURAY)))

        runBlocking { store.updateItem("heat-dvd", MediaFormat.DVD, ItemCondition.NEW) }

        assertEquals(ItemCondition.NEW, store.state.value.item("heat-dvd")?.condition)
    }

    // MARK: Staying consistent

    @Test
    fun aLoadStartedBeforeAChangeWasAccepted_cannotBringTheOldListBack() {
        val store = loadedStore()
        // The reload reads the library before the removal reaches the server, and lands after it.
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))
        val staleRead = routes.hold(LIBRARY_PATH)
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))

        val reload = appScope.async { store.load() }
        runBlocking { store.removeItem("heat-dvd") }
        staleRead.countDown()
        runBlocking { reload.await() }

        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        assertFalse(store.state.value.isLoading)
    }

    @Test
    fun aLoadThatAChangeOvertook_isStillKept_withTheChangeOnTop() {
        val store = loadedStore()
        // Another device added Arrival; the reload brings it, but read Heat before the removal.
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson(), arrivalJson())))
        val staleRead = routes.hold(LIBRARY_PATH)
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))

        val reload = appScope.async { store.load() }
        routes.awaitRequests(LIBRARY_PATH, 1)
        runBlocking { store.removeItem("heat-dvd") }
        staleRead.countDown()
        runBlocking { reload.await() }

        assertEquals(listOf("heat-bluray", "peaks-bluray", "arrival-dvd"), store.ids)
    }

    @Test
    fun aChangeBeforeAnyLoad_isKeptByTheLoadThatFollows() {
        val store = store()
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson(HEAT_DVD), 201))
        runBlocking { store.addFromSearchItem(heat, MediaFormat.DVD, ItemCondition.GOOD) }
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(HEAT_DVD), twinPeaksJson())))

        runBlocking { store.load() }

        assertEquals(listOf("heat-dvd", "peaks-bluray"), store.ids)
        assertTrue(store.state.value.hasLoaded)
    }

    @Test
    fun aLoadThatLandsWhileARemovalIsInFlight_stillHidesTheCopy() {
        val store = loadedStore()
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))
        routes.on(LIBRARY_REMOVE_PATH, status(500))
        val inFlight = routes.hold(LIBRARY_REMOVE_PATH)

        val removal = appScope.async { runCatching { store.removeItem("heat-dvd") } }
        runBlocking { store.load() }
        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)

        // The removal then fails: the copy comes back, from the list the load brought.
        inFlight.countDown()
        runBlocking { removal.await() }
        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun changes_emitsOncePerChangeTheServerAccepted() {
        val store = loadedStore()
        val changes = AtomicInteger()
        appScope.launch { store.changes.collect { changes.incrementAndGet() } }
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson()), status(500))
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson()), status(500))
        routes.on(LIBRARY_SEASONS_PATH, json(twinPeaksChangedJson()))

        runBlocking {
            store.updateItem("heat-dvd", MediaFormat.VHS, ItemCondition.GOOD)
            store.removeItem("heat-dvd")
            store.updateOwnedSeasons("peaks-bluray", listOf(1), selectAllSeasons = false)
        }
        assertEquals(3, changes.get())

        failureOf { store.updateItem("heat-dvd", MediaFormat.VHS, ItemCondition.GOOD) }
        failureOf { store.removeItem("heat-dvd") }
        assertEquals("a refused change is not a change", 3, changes.get())
    }

    // MARK: One title's read (CLI-59)

    private val heatRead = libraryTitlePath("heat")

    private fun LibraryStore.followTitles(): ConcurrentLinkedQueue<LibraryTitleChange> =
        ConcurrentLinkedQueue<LibraryTitleChange>().also { updates -> appScope.launch { titleUpdates.collect(updates::add) } }

    @Test
    fun refreshTitle_readsTheTitleAsALibraryView_andReplacesOnlyItsCopies() {
        val store = loadedStore()
        val changes = AtomicInteger()
        appScope.launch { store.changes.collect { changes.incrementAndGet() } }
        val updates = store.followTitles()
        // Another device removed the DVD since the load.
        routes.on(heatRead, json(heatJson(HEAT_BLURAY)))

        val read = runBlocking { store.refreshTitle("heat") }

        assertEquals(listOf("heat-bluray"), read?.items?.map { it.id })
        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        assertEquals("library.detail", routes.requestsTo(heatRead).single().headers["X-Flyk-Source"])
        eventually { updates.isNotEmpty() }
        assertEquals("a read is not a change", 0, changes.get())
        assertEquals(listOf("heat"), updates.map { it.titleId })
    }

    @Test
    fun refreshTitle_beforeAnyLoad_holdsOnlyThatTitle_withItsGenreNames() {
        val store = store()
        routes.on(libraryTitlePath("peaks"), json(twinPeaksJson()))

        runBlocking { store.refreshTitle("peaks") }

        assertEquals(listOf("peaks-bluray"), store.ids)
        assertEquals("Mystery • Drama", store.state.value.items.single().genre)
        assertFalse("one title isn't the library", store.state.value.hasLoaded)
        assertEquals(listOf("v1/genres", libraryTitlePath("peaks")), routes.paths())
    }

    @Test
    fun refreshTitle_ofATitleNoLongerOwned_dropsIt() {
        val store = loadedStore()
        routes.on(heatRead, errorJson(404, "not_found", "No inventory item found for mediaItemId: heat"))

        val read = runBlocking { store.refreshTitle("heat") }

        assertEquals(LibraryTitleChange("heat", emptyList()), read)
        assertEquals(listOf("peaks-bluray"), store.ids)
    }

    @Test
    fun refreshTitle_thatFails_throws_andKeepsTheCopiesHeld() {
        val store = loadedStore()
        // A 404 that isn't the route's own answer, such as a proxy's, says nothing about the title.
        routes.on(heatRead, status(500), status(404))

        assertTrue(failureOf { store.refreshTitle("heat") } is ApiError.Http)
        assertTrue(failureOf { store.refreshTitle("heat") } is ApiError.Http)

        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
        assertNull(store.state.value.errorMessage)
    }

    @Test
    fun aReadThatAChangeOvertook_isDropped() {
        val store = loadedStore()
        val updates = store.followTitles()
        // The read sees Heat before the removal reaches the server, and lands after its answer.
        routes.on(heatRead, json(heatJson()))
        val staleRead = routes.hold(heatRead)
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))

        val read = appScope.async { store.refreshTitle("heat") }
        routes.awaitRequests(heatRead, 1)
        runBlocking { store.removeItem("heat-dvd") }
        staleRead.countDown()

        assertNull(runBlocking { read.await() })
        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        eventually { updates.isNotEmpty() }
        assertEquals("only the removal's answer", listOf(listOf("heat-bluray")), updates.map { u -> u.items.map { it.id } })
    }

    @Test
    fun aChangeToAnotherTitle_doesNotDropTheRead() {
        val store = loadedStore()
        routes.on(heatRead, json(heatJson(HEAT_BLURAY)))
        val inFlight = routes.hold(heatRead)
        routes.on(LIBRARY_SEASONS_PATH, json(twinPeaksChangedJson()))

        val read = appScope.async { store.refreshTitle("heat") }
        routes.awaitRequests(heatRead, 1)
        runBlocking { store.updateOwnedSeasons("peaks-bluray", listOf(1, 2), selectAllSeasons = false) }
        inFlight.countDown()

        assertEquals("heat", runBlocking { read.await() }?.titleId)
        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun aReadThatLandsDuringALoad_isKeptByTheLoad() {
        val store = loadedStore()
        // The reload read Heat's two copies; the title's read, after it, finds one.
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))
        val staleLoad = routes.hold(LIBRARY_PATH)
        routes.on(heatRead, json(heatJson(HEAT_BLURAY)))

        val reload = appScope.async { store.load() }
        routes.awaitRequests(LIBRARY_PATH, 1)
        runBlocking { store.refreshTitle("heat") }
        staleLoad.countDown()
        runBlocking { reload.await() }

        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun titleUpdates_carryEachAcceptedChange_butNotARefusedOne() {
        val store = loadedStore()
        val updates = store.followTitles()
        routes.on(LIBRARY_UPDATE_PATH, status(500))
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("peaks", title = null)))

        failureOf { store.updateItem("heat-dvd", MediaFormat.VHS, ItemCondition.GOOD) }
        runBlocking { store.removeItem("peaks-bluray") }

        eventually { updates.isNotEmpty() }
        assertEquals(listOf(LibraryTitleChange("peaks", emptyList())), updates.toList())
    }

    @Test
    fun aReadStillInFlightAtReset_doesNotReachTheNextAccount() {
        val store = loadedStore()
        routes.on(heatRead, json(heatJson()))
        val inFlight = routes.hold(heatRead)

        val read = appScope.async { store.refreshTitle("heat") }
        routes.awaitRequests(heatRead, 1)
        store.reset()
        inFlight.countDown()

        assertNull(runBlocking { read.await() })
        assertEquals(LibraryState(), store.state.value)
    }

    // MARK: Changing accounts

    @Test
    fun reset_emptiesTheStore() {
        val store = loadedStore()

        store.reset()

        assertEquals(LibraryState(), store.state.value)
    }

    @Test
    fun aChangeStillInFlightAtReset_doesNotReachTheNextAccount() {
        val store = loadedStore()
        val changes = AtomicInteger()
        appScope.launch { store.changes.collect { changes.incrementAndGet() } }
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))
        val inFlight = routes.hold(LIBRARY_REMOVE_PATH)

        val removal = appScope.async { store.removeItem("heat-dvd") }
        store.reset()
        inFlight.countDown()
        runBlocking { removal.await() }

        assertEquals(LibraryState(), store.state.value)
        assertEquals(0, changes.get())
    }

    @Test
    fun aLoadStillInFlightAtReset_doesNotReachTheNextAccount() {
        val store = store()
        runBlocking { genreStore.loadIfNeeded() }
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson())), json(libraryPageJson(twinPeaksJson())))
        val previousAccountsRead = routes.hold(LIBRARY_PATH)

        val abandoned = appScope.async { store.load() }
        routes.awaitRequests(LIBRARY_PATH, 1)
        store.reset()
        // The next account's own load is a new fetch, not a wait on the abandoned one.
        val next = appScope.async { store.load() }
        routes.awaitRequests(LIBRARY_PATH, 2)
        previousAccountsRead.countDown()
        runBlocking { abandoned.await(); next.await() }

        assertEquals(listOf("peaks-bluray"), store.ids)
        assertTrue(store.state.value.hasLoaded)
    }

    // MARK: Previously owned copies and missing discs (LIB-14, CLI-63)

    @Test
    fun removeItem_sendsTheReasonGiven_andLeavesOneOutWhenSkipped() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)), json(mutationJson("heat", title = null)))

        assertEquals(RemoveOutcome.REMOVED, runBlocking { store.removeItem("heat-dvd", NoLongerOwnedReason.SOLD) })
        assertEquals(RemoveOutcome.REMOVED, runBlocking { store.removeItem("heat-bluray") })

        assertEquals(
            listOf("""{"mediaInventoryItemID":"heat-dvd","reason":"SOLD"}""", """{"mediaInventoryItemID":"heat-bluray"}"""),
            routes.requestsTo(LIBRARY_REMOVE_PATH).map { it.body!!.utf8() },
        )
        assertEquals(listOf("peaks-bluray"), store.ids)
    }

    @Test
    fun removeItem_ofACopyAnotherDeviceRemoved_dropsIt_asDone_andTellsTheTitlesFollowers() {
        val store = loadedStore()
        val updates = ConcurrentLinkedQueue<LibraryTitleChange>()
        appScope.launch { store.titleUpdates.collect { updates.add(it) } }
        routes.on(LIBRARY_REMOVE_PATH, errorJson(409, "copy_no_longer_owned", "That copy is no longer owned."))

        assertEquals(RemoveOutcome.ALREADY_GONE, runBlocking { store.removeItem("heat-dvd", NoLongerOwnedReason.LOST) })

        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
        assertEquals(listOf("heat-bluray"), updates.single().items.map { it.id })
    }

    @Test
    fun eachByCopyEdit_ofACopyAnotherDeviceRemoved_dropsIt_andSaysSo() {
        val store = loadedStore()
        val gone = errorJson(409, "copy_no_longer_owned", "That copy is no longer owned.")
        routes.on(LIBRARY_UPDATE_PATH, gone)
        routes.on(LIBRARY_MISSING_PATH, gone)
        routes.on(LIBRARY_SEASONS_PATH, gone)

        val update = failureOf { store.updateItem("heat-dvd", MediaFormat.BLURAY, ItemCondition.GOOD) }
        assertEquals(LibraryUpdateError.CopyNoLongerOwned, update)
        assertEquals("This copy was removed on another device.", (update as LibraryUpdateError).userMessage)
        assertEquals("the pending format change goes with the copy", listOf("heat-bluray", "peaks-bluray"), store.ids)

        assertEquals(LibraryUpdateError.CopyNoLongerOwned, failureOf { store.updateMissingFormats("heat-bluray", emptyList()) })
        assertEquals(LibraryUpdateError.CopyNoLongerOwned, failureOf { store.updateOwnedSeasons("peaks-bluray", listOf(1), false) })
        assertTrue(store.state.value.items.isEmpty())
    }

    @Test
    fun aCopyDroppedWhileALoadIsInFlight_staysDropped() {
        val store = loadedStore()
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))
        val load = routes.hold(LIBRARY_PATH)
        routes.on(LIBRARY_UPDATE_PATH, errorJson(409, "copy_no_longer_owned", "That copy is no longer owned."))

        val reading = appScope.async { store.load() }
        routes.awaitRequests(LIBRARY_PATH, 2)
        failureOf { store.updateItem("heat-dvd", MediaFormat.DVD, ItemCondition.ACCEPTABLE) }
        load.countDown()
        runBlocking { reading.await() }

        assertEquals(listOf("heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun updateMissingFormats_sendsTheWholeSet_andTakesTheServersTitle() {
        val combo = HEAT_DVD.copy(format = "FOUR_K_ULTRA_HD", alsoIncludes = """["BLURAY","DVD"]""")
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(combo, HEAT_BLURAY))))
        val store = store().also { runBlocking { it.load() } }
        routes.on(
            LIBRARY_MISSING_PATH,
            json(heatChangedJson(combo.copy(missingFormats = """["BLURAY","DVD"]"""), HEAT_BLURAY)),
            json(heatChangedJson(combo, HEAT_BLURAY)),
        )

        runBlocking { store.updateMissingFormats("heat-dvd", listOf(MediaFormat.BLURAY, MediaFormat.DVD)) }
        val copy = store.state.value.item("heat-dvd")!!
        assertEquals(listOf(MediaFormat.BLURAY, MediaFormat.DVD), copy.missingFormats)
        assertEquals("Blu-Ray and DVD missing", copy.missingLine)

        runBlocking { store.updateMissingFormats("heat-dvd", emptyList()) }
        assertNull(store.state.value.item("heat-dvd")!!.missingLine)
        assertEquals(
            listOf(
                """{"mediaInventoryItemID":"heat-dvd","missingFormats":["BLURAY","DVD"]}""",
                """{"mediaInventoryItemID":"heat-dvd","missingFormats":[]}""",
            ),
            routes.requestsTo(LIBRARY_MISSING_PATH).map { it.body!!.utf8() },
        )
    }

    @Test
    fun updateMissingFormats_refusals_areWordedAsOnIOS() {
        val store = loadedStore()
        routes.on(
            LIBRARY_MISSING_PATH,
            errorJson(400, "all_formats_missing", "Remove the copy instead."),
            errorJson(400, "format_not_in_case", "Not in the case."),
        )

        val all = failureOf { store.updateMissingFormats("heat-dvd", listOf(MediaFormat.DVD)) }
        assertEquals(LibraryUpdateError.AllFormatsMissing, all)
        assertEquals(
            "Every disc can’t be missing. If nothing is left in the case, remove the copy instead.",
            (all as LibraryUpdateError).userMessage,
        )
        val notInCase = failureOf { store.updateMissingFormats("heat-dvd", listOf(MediaFormat.VHS)) }
        assertEquals("This copy’s case has changed. Close this and open it again.", (notInCase as LibraryUpdateError).userMessage)
        assertEquals("a refusal changes nothing", listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun restoreItem_putsTheServersTitleInPlace_withTheCopyBack() {
        val store = loadedStore()
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))
        runBlocking { store.removeItem("heat-dvd") }
        routes.on(LIBRARY_RESTORE_PATH, json(heatChangedJson()))

        runBlocking { store.restoreItem("heat-dvd") }

        assertEquals("""{"mediaInventoryItemID":"heat-dvd"}""", routes.bodyOf(LIBRARY_RESTORE_PATH))
        assertEquals(listOf("heat-dvd", "heat-bluray", "peaks-bluray"), store.ids)
    }

    @Test
    fun restoreItem_ofACopyAlreadyBack_throwsItsOwnError_andChangesNothing() {
        val store = loadedStore()
        routes.on(LIBRARY_RESTORE_PATH, errorJson(409, "copy_still_owned", "That copy is owned."))

        val error = failureOf { store.restoreItem("gone-copy") }

        assertEquals(LibraryRestoreError.AlreadyRestored, error)
        assertEquals("This copy is already back in your library.", (error as LibraryRestoreError).userMessage)
        assertEquals(3, store.state.value.items.size)
    }
}
