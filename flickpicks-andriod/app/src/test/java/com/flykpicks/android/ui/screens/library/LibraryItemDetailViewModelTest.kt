package com.flykpicks.android.ui.screens.library

import androidx.lifecycle.SavedStateHandle
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.service.AssetService
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.service.GenreService
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.store.GenreStore
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.testing.HEAT_BLURAY
import com.flykpicks.android.testing.HEAT_DVD
import com.flykpicks.android.testing.LIBRARY_MISSING_PATH
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.LIBRARY_REMOVE_PATH
import com.flykpicks.android.testing.LIBRARY_SEASONS_PATH
import com.flykpicks.android.testing.LIBRARY_UPDATE_PATH
import com.flykpicks.android.testing.PEAKS_BLURAY
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SEASONS_JSON
import com.flykpicks.android.testing.TestCopy
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.heatJson
import com.flykpicks.android.testing.inventoryTitleJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.heatChangedJson
import com.flykpicks.android.testing.twinPeaksChangedJson
import com.flykpicks.android.testing.mutationJson
import com.flykpicks.android.testing.libraryPageJson
import com.flykpicks.android.testing.libraryTitlePath
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.twinPeaksJson
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.ui.screens.search.CaseAnswer
import com.flykpicks.android.ui.screens.search.caseText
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
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val PEAKS_SEASONS_PATH = "v1/media/tv/peaks/seasons"
private const val DISPUTES_PATH = "v1/search/barcode/disputes"

/** The title and season screens' shared ViewModel, against the production networking stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryItemDetailViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var store: LibraryStore
    private lateinit var toasts: ToastStore
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        store = LibraryStore(LibraryService(net.api(), net.genres), GenreStore(GenreService(net.api(), net.genres)), appScope)
        toasts = ToastStore(appScope)
        routes.on(PEAKS_SEASONS_PATH, json(SEASONS_JSON))
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    /** What each title's own read answers, unless a test says otherwise: the title as loaded. */
    private val reads = HashMap<String, String>()

    private fun loadLibrary(vararg titles: String = arrayOf(heatJson(), twinPeaksJson())) {
        routes.on(LIBRARY_PATH, json(libraryPageJson(*titles)))
        runBlocking { store.load() }
        for (title in titles) reads[Regex(""""mediaItemId": "([^"]+)"""").find(title)!!.groupValues[1]] = title
    }

    /**
     * Opens the title screen once its read (CLI-59) has answered [read], which defaults to the
     * title as loaded. With [awaitRead] false, the test waits for whatever it needs itself.
     */
    private fun viewModel(
        titleId: String,
        read: MockResponse? = reads[titleId]?.let(::json),
        awaitRead: Boolean = true,
        source: String? = null,
    ): LibraryItemDetailViewModel {
        read?.let { routes.on(libraryTitlePath(titleId), it) }
        val args = buildMap {
            put(NavRoutes.ARG_TITLE_ID, titleId)
            if (source != null) put(NavRoutes.ARG_SOURCE, source)
        }
        val editions = EditionService(net.api())
        return LibraryItemDetailViewModel(
            SavedStateHandle(args),
            store,
            AssetService(net.api(), net.genres),
            toasts,
            BarcodeService(net.api(), net.genres),
            editions,
            EditionTagStore(editions),
        ).also { vm -> if (awaitRead) eventually { vm.titleKnown || vm.loadError != null } }
    }

    /** The Twin Peaks screen, once its seasons have arrived. */
    private fun peaks() = viewModel("peaks").also { vm -> eventually { vm.seasons.isNotEmpty() } }

    private fun eventually(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Condition not met in time" }
            Thread.sleep(5)
        }
    }

    private fun Job?.await() = runBlocking { this@await?.join() }

    private fun copy(id: String) = store.state.value.item(id)!!

    // MARK: Seasons of the series

    @Test
    fun aSeries_fetchesItsSeasons_attributedToTheLibrary() {
        loadLibrary()

        val vm = peaks()

        assertEquals(listOf(1, 2, 3), vm.seasons.map { it.seasonNumber })
        assertFalse(vm.seasonsLoading)
        assertEquals("library.detail", routes.requestsTo(PEAKS_SEASONS_PATH).single().headers["X-Flyk-Source"])
    }

    @Test
    fun aFilm_neverAsksForSeasons() {
        loadLibrary()

        val vm = viewModel("heat")

        assertTrue(vm.seasons.isEmpty())
        assertFalse(vm.seasonsLoading)
        assertTrue(routes.paths().none { it.endsWith("/seasons") })
    }

    @Test
    fun seasonsThatCannotBeFetched_areLeftEmpty() {
        loadLibrary(inventoryForUnknownSeries())

        val vm = viewModel("lost")
        eventually { routes.requestsTo("v1/media/tv/lost/seasons").size == 1 && !vm.seasonsLoading }

        assertTrue(vm.seasons.isEmpty())
    }

    private fun inventoryForUnknownSeries() = inventoryTitleJson("lost", "Lost", TestCopy("lost-dvd"), tv = true)

    // MARK: The title's own read (CLI-59)

    /**
     * A most-valuable copy on Collection Insights opens this screen (user, 2026-12-24), so the
     * open is a library view that says where it came from. The library needn't have loaded: the
     * read brings the title, and then a series' seasons.
     */
    @Test
    fun openedFromInsights_beforeTheLibraryLoads_isALibraryView_withTheInsightsSource() {
        val vm = viewModel("peaks", read = json(twinPeaksJson()), source = "insights.collection")

        val read = routes.requestsTo(libraryTitlePath("peaks")).single()
        assertEquals("insights.collection", read.headers["X-Flyk-Source"])
        assertTrue("one open, one view (DEC-19)", routes.requestsTo("v1/media/peaks").isEmpty())
        assertEquals(listOf("peaks-bluray"), vm.library.value.items(forTitleId = "peaks").map { it.id })
        assertFalse("one title isn't the library", vm.library.value.hasLoaded)
        eventually { vm.seasons.isNotEmpty() }
        assertFalse(vm.isGone(vm.library.value))
    }

    @Test
    fun opening_readsTheTitleOnce_asALibraryView_andNeverTheCatalogs() {
        loadLibrary()

        val vm = viewModel("heat")

        val read = routes.requestsTo(libraryTitlePath("heat")).single()
        assertEquals("library.detail", read.headers["X-Flyk-Source"])
        assertTrue("one open, one view (DEC-19)", routes.requestsTo("v1/media/heat").isEmpty())
        assertTrue(vm.titleKnown)
        assertFalse(vm.isGone(vm.library.value))
    }

    @Test
    fun theRead_showsTheCopiesTheServerHasNow() {
        loadLibrary(heatJson(HEAT_DVD), twinPeaksJson())

        // The Blu-Ray was added on another device after the library loaded.
        val vm = viewModel("heat", read = json(heatJson(HEAT_DVD, HEAT_BLURAY)))

        assertEquals(listOf("heat-dvd", "heat-bluray"), vm.library.value.items(forTitleId = "heat").map { it.id })
        assertEquals(listOf("peaks-bluray"), vm.library.value.items(forTitleId = "peaks").map { it.id })
    }

    @Test
    fun openedBeforeTheLibraryHasLoaded_showsTheTitleFromItsRead_withoutLoadingTheLibrary() {
        // As after process death: the back stack is restored, the store is empty.
        val vm = viewModel("peaks", read = json(twinPeaksJson()))
        eventually { vm.seasons.isNotEmpty() }

        assertFalse(vm.library.value.hasLoaded)
        assertEquals(listOf("peaks-bluray"), vm.library.value.items(forTitleId = "peaks").map { it.id })
        assertEquals(3, vm.seasons.size)
        assertTrue(routes.requestsTo(LIBRARY_PATH).isEmpty())
        assertFalse(vm.isGone(vm.library.value))
    }

    @Test
    fun whileTheReadIsInFlight_withNothingHeld_theScreenWaits() {
        routes.on(libraryTitlePath("heat"), json(heatJson()))
        val inFlight = routes.hold(libraryTitlePath("heat"))

        val vm = viewModel("heat", read = null, awaitRead = false)
        routes.awaitRequests(libraryTitlePath("heat"), 1)

        assertFalse("not read yet isn't gone", vm.isGone(vm.library.value))
        assertNull(vm.loadError)
        inFlight.countDown()
        eventually { vm.library.value.items(forTitleId = "heat").size == 2 }
        assertFalse(vm.isGone(vm.library.value))
    }

    @Test
    fun aTitleNoLongerOwned_leavesTheLibrary_saysSo_andTheScreenIsGone() {
        loadLibrary()

        val vm = viewModel("heat", read = errorJson(404, "not_found", "No inventory item found for mediaItemId: heat"))

        assertTrue(vm.library.value.items(forTitleId = "heat").isEmpty())
        assertTrue(vm.isGone(vm.library.value))
        assertEquals(ToastMessage("No longer in your library"), toasts.current.value)
        assertNull(vm.loadError)
    }

    @Test
    fun aReadThatFails_keepsTheCopiesHeld_withoutAnError() {
        loadLibrary()

        val vm = viewModel("heat", read = status(500), awaitRead = false)
        eventually { routes.requestsTo(libraryTitlePath("heat")).size == 1 }
        Thread.sleep(100)

        assertNull(vm.loadError)
        assertEquals(2, vm.library.value.items(forTitleId = "heat").size)
        assertFalse(vm.isGone(vm.library.value))
    }

    @Test
    fun aReadThatFails_withNothingHeld_saysWhy_andRetryReadsAgain() {
        routes.on(libraryTitlePath("heat"), status(500), json(heatJson()))

        val vm = viewModel("heat", read = null)
        assertEquals("Something went wrong on our side. Please try again shortly.", vm.loadError)
        assertFalse(vm.isGone(vm.library.value))

        vm.load().await()

        assertNull(vm.loadError)
        assertEquals(2, vm.library.value.items(forTitleId = "heat").size)
        assertEquals(2, routes.requestsTo(libraryTitlePath("heat")).size)
    }

    @Test
    fun removingTheLastCopy_afterAReadThatFailed_stillClosesTheScreen() {
        loadLibrary(heatJson(HEAT_DVD))
        val vm = viewModel("heat", read = status(500), awaitRead = false)
        eventually { routes.requestsTo(libraryTitlePath("heat")).size == 1 }
        Thread.sleep(100)
        assertFalse(vm.titleKnown)
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("heat", title = null)))

        vm.startEditing(copy("heat-dvd"))
        vm.removeEdited().await()

        assertTrue("the removal's answer says no copy is left", vm.titleKnown)
        assertTrue(vm.isGone(vm.library.value))
    }

    // MARK: Edit sheet

    @Test
    fun editing_startsFromTheCopy_andSavesOnlyAChange() {
        loadLibrary()
        val vm = viewModel("heat")
        val saved = HEAT_DVD.copy(format = "BLURAY", condition = "VERY_GOOD")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(saved, HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        val sheet = vm.edit!!.sheet
        assertEquals("Heat", sheet.title)
        assertEquals(MediaFormat.DVD, sheet.format)
        assertTrue(sheet.canRemove)
        assertFalse(sheet.hasChanges)

        vm.saveEdit().await()
        assertEquals("nothing changed, nothing sent", 0, routes.requestsTo(LIBRARY_UPDATE_PATH).size)

        vm.selectFormat(MediaFormat.BLURAY)
        vm.selectCondition(ItemCondition.VERY_GOOD)
        assertTrue(vm.edit!!.sheet.hasChanges)
        vm.saveEdit().await()

        assertNull("the sheet closes once the change is saved", vm.edit)
        assertEquals(
            """{"mediaInventoryItemID":"heat-dvd","format":"BLURAY","condition":"VERY_GOOD","alsoIncludes":[]}""",
            routes.bodyOf(LIBRARY_UPDATE_PATH),
        )
        assertEquals(ItemCondition.VERY_GOOD, copy("heat-dvd").condition)
    }

    /** CLI-58: a "Not sure" copy used to show as New, and changing its format sent `NEW` back. */
    @Test
    fun aNotSureCopy_keepsUnknownWhenOnlyItsFormatChanges_andCanBeGraded() {
        val unsure = HEAT_DVD.copy(condition = "UNKNOWN")
        loadLibrary(heatJson(unsure, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(
            LIBRARY_UPDATE_PATH,
            json(heatChangedJson(unsure.copy(format = "VHS"), HEAT_BLURAY)),
            json(heatChangedJson(unsure.copy(format = "VHS", condition = "GOOD"), HEAT_BLURAY)),
        )

        assertEquals(ItemCondition.UNKNOWN, copy("heat-dvd").condition)
        vm.startEditing(copy("heat-dvd"))
        assertEquals(ItemCondition.UNKNOWN, vm.edit!!.sheet.condition)
        vm.selectFormat(MediaFormat.VHS)
        vm.saveEdit().await()

        vm.startEditing(copy("heat-dvd"))
        vm.selectCondition(ItemCondition.GOOD)
        vm.saveEdit().await()

        assertEquals(
            listOf(
                """{"mediaInventoryItemID":"heat-dvd","format":"VHS","condition":"UNKNOWN","alsoIncludes":[]}""",
                """{"mediaInventoryItemID":"heat-dvd","format":"VHS","condition":"GOOD","alsoIncludes":[]}""",
            ),
            routes.requestsTo(LIBRARY_UPDATE_PATH).map { it.body!!.utf8() },
        )
        assertEquals(ItemCondition.GOOD, copy("heat-dvd").condition)
    }

    /**
     * CLI-61 (iOS CLI-32's rules): a copy added by hand opens on its case, and every save sends
     * the answer, `[]` for No, so the list is never kept by leaving it out.
     */
    @Test
    fun aManualCopysCase_opensOnItsList_andEverySaveSendsTheAnswer() {
        val combo = HEAT_DVD.copy(format = "FOUR_K_ULTRA_HD", alsoIncludes = """["BLURAY","DIGITAL"]""")
        loadLibrary(heatJson(combo, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(
            LIBRARY_UPDATE_PATH,
            json(heatChangedJson(combo.copy(condition = "VERY_GOOD"), HEAT_BLURAY)),
            json(heatChangedJson(combo.copy(condition = "VERY_GOOD", alsoIncludes = "[]"), HEAT_BLURAY)),
        )

        assertEquals("4K UHD + Blu-Ray + Digital", copy("heat-dvd").caseText)
        vm.startEditing(copy("heat-dvd"))
        assertEquals(CaseAnswer(hasMore = true, picked = setOf(MediaFormat.BLURAY, MediaFormat.DIGITAL)), vm.edit!!.sheet.case)
        assertFalse(vm.edit!!.sheet.hasChanges)
        vm.selectCondition(ItemCondition.VERY_GOOD)
        vm.saveEdit().await()

        vm.startEditing(copy("heat-dvd"))
        vm.answerCase(vm.edit!!.sheet.case.answering(false))
        assertTrue("No is a change", vm.edit!!.sheet.hasChanges)
        vm.saveEdit().await()

        assertEquals(
            listOf(
                """{"mediaInventoryItemID":"heat-dvd","format":"FOUR_K_ULTRA_HD","condition":"VERY_GOOD","alsoIncludes":["BLURAY","DIGITAL"]}""",
                """{"mediaInventoryItemID":"heat-dvd","format":"FOUR_K_ULTRA_HD","condition":"VERY_GOOD","alsoIncludes":[]}""",
            ),
            routes.requestsTo(LIBRARY_UPDATE_PATH).map { it.body!!.utf8() },
        )
        assertEquals("4K UHD", copy("heat-dvd").caseText)
    }

    /** CLI-61: "Yes" with nothing picked holds Save until a format is picked or No is answered. */
    @Test
    fun aYesWithNothingPicked_holdsTheSave() {
        loadLibrary()
        val vm = viewModel("heat")
        vm.startEditing(copy("heat-dvd"))
        vm.answerCase(CaseAnswer().answering(true))
        assertFalse(vm.edit!!.sheet.canSave)
        vm.saveEdit().await()
        assertEquals(0, routes.requestsTo(LIBRARY_UPDATE_PATH).size)

        vm.answerCase(vm.edit!!.sheet.case.toggling(MediaFormat.DIGITAL))
        assertTrue(vm.edit!!.sheet.canSave)
    }

    /** CLI-61: a new format drops itself from the case. */
    @Test
    fun anEditsNewFormat_isDroppedFromTheCase() {
        val combo = HEAT_DVD.copy(alsoIncludes = """["DIGITAL","BLURAY"]""")
        loadLibrary(heatJson(combo, HEAT_BLURAY))
        val vm = viewModel("heat")
        vm.startEditing(copy("heat-dvd"))
        vm.selectFormat(MediaFormat.BLURAY)
        assertEquals(setOf(MediaFormat.DIGITAL), vm.edit!!.sheet.case.picked)
        assertEquals(listOf(MediaFormat.DIGITAL), vm.edit!!.sheet.alsoIncludes)
    }

    @Test
    fun aSaveThatFails_keepsTheSheetOpen_withTheReason_andTheOldValuesInTheLibrary() {
        loadLibrary()
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, errorJson(409, "conflict", "That copy is in an open order."))

        vm.startEditing(copy("heat-dvd"))
        vm.selectFormat(MediaFormat.VHS)
        vm.saveEdit().await()

        val sheet = vm.edit!!.sheet
        assertEquals("That copy is in an open order.", sheet.errorMessage)
        assertFalse(sheet.isSaving)
        assertEquals("the choice is kept for another try", MediaFormat.VHS, sheet.format)
        assertEquals(MediaFormat.DVD, copy("heat-dvd").format)
    }

    @Test
    fun cancelEdit_closesTheSheet_withoutSaving() {
        loadLibrary()
        val vm = viewModel("heat")

        vm.startEditing(copy("heat-dvd"))
        vm.selectFormat(MediaFormat.VHS)
        vm.cancelEdit()

        assertNull(vm.edit)
        assertEquals(MediaFormat.DVD, copy("heat-dvd").format)
    }

    @Test
    fun removingTheEditedCopy_toasts_closesTheSheet_andLeavesTheOtherCopies() {
        loadLibrary()
        val vm = viewModel("heat")
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        vm.removeEdited().await()

        assertNull(vm.edit)
        assertEquals("a removal skipping the reason sends none", """{"mediaInventoryItemID":"heat-dvd"}""", routes.bodyOf(LIBRARY_REMOVE_PATH))
        assertEquals(ToastMessage("Moved to Previously Owned"), toasts.current.value)
        assertEquals(listOf("heat-bluray"), vm.library.value.items(forTitleId = "heat").map { it.id })
        assertFalse(vm.isBusy)
    }

    @Test
    fun aRemovalThatFails_keepsTheSheetOpen_withTheReason_andTheCopyInTheLibrary() {
        loadLibrary(heatJson(HEAT_DVD))
        val vm = viewModel("heat")
        routes.on(LIBRARY_REMOVE_PATH, status(500))

        vm.startEditing(copy("heat-dvd"))
        vm.removeEdited().await()

        assertEquals("Something went wrong. Try again.", vm.edit!!.sheet.errorMessage)
        assertFalse(vm.edit!!.sheet.isRemoving)
        assertNull(toasts.current.value)
        assertEquals("the title's last copy is back, so the screen stays", 1, vm.library.value.items(forTitleId = "heat").size)
    }

    @Test
    fun whileTheLastCopysRemovalIsInFlight_theScreenIsBusy_soItDoesNotCloseEarly() {
        loadLibrary(heatJson(HEAT_DVD))
        val vm = viewModel("heat")
        routes.on(LIBRARY_REMOVE_PATH, status(500))
        val inFlight = routes.hold(LIBRARY_REMOVE_PATH)

        vm.startEditing(copy("heat-dvd"))
        val removal = vm.removeEdited()
        assertTrue(vm.library.value.items(forTitleId = "heat").isEmpty())
        assertTrue(vm.isBusy)
        assertTrue(vm.edit!!.sheet.isRemoving)

        inFlight.countDown()
        removal.await()
        assertFalse(vm.isBusy)
    }

    @Test
    fun theSeasonScreensSheet_hasItsOwnTitle_noPoster_andNoRemove() {
        loadLibrary()
        val vm = peaks()

        vm.startEditing(copy("peaks-bluray"), title = "Twin Peaks — Season 2", posterUrl = null, canRemove = false)

        val sheet = vm.edit!!.sheet
        assertEquals("Twin Peaks — Season 2", sheet.title)
        assertNull(sheet.posterUrl)
        assertFalse(sheet.canRemove)
    }

    // MARK: Changing a copy's seasons

    private val peaksWithSeasons123 = json(twinPeaksChangedJson(PEAKS_BLURAY.copy(seasons = listOf(1, 2, 3))))

    @Test
    fun addSeason_sendsTheCopysSeasonsWithTheNewOne_inOrder() {
        loadLibrary(twinPeaksJson(PEAKS_BLURAY.copy(seasons = listOf(3, 1))))
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, peaksWithSeasons123)

        vm.addSeason(copy("peaks-bluray"), 2).await()

        assertEquals(
            """{"mediaInventoryItemID":"peaks-bluray","ownedSeasons":[1,2,3],"selectAllSeasons":false}""",
            routes.bodyOf(LIBRARY_SEASONS_PATH),
        )
        assertTrue(vm.library.value.isSeasonOwned(2, titleId = "peaks"))
        assertFalse(vm.isUpdating)
    }

    @Test
    fun addAllSeasons_asksTheServerForEverySeason() {
        loadLibrary()
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, peaksWithSeasons123)

        vm.addAllSeasons(copy("peaks-bluray")).await()

        assertEquals("""{"mediaInventoryItemID":"peaks-bluray","selectAllSeasons":true}""", routes.bodyOf(LIBRARY_SEASONS_PATH))
        assertTrue(vm.seasons.all { vm.library.value.isSeasonOwned(it.seasonNumber, titleId = "peaks") })
    }

    /** DEC-41: "all seasons" spends the `media` budget; a 429 holds the button until its deadline. */
    @Test
    fun aRateLimitedAddAllSeasons_waitsForTheDeadline_andASuccessClearsIt() {
        loadLibrary()
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, rateLimitedJson("Too many requests in a short time. Try again in a minute."), peaksWithSeasons123)

        vm.addAllSeasons(copy("peaks-bluray")).await()

        assertEquals("Too many requests in a short time. Try again in a minute.", vm.updateError)
        assertEquals(Instant.parse("2026-10-07T21:05:00Z"), vm.allSeasonsRetryAt)
        assertFalse(vm.isUpdating)

        vm.addAllSeasons(copy("peaks-bluray")).await()
        assertNull(vm.allSeasonsRetryAt)
    }

    @Test
    fun removeSeason_sendsWhatIsLeft() {
        loadLibrary()
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, json(twinPeaksChangedJson(PEAKS_BLURAY.copy(seasons = listOf(2)))))

        vm.removeSeason(copy("peaks-bluray"), 1).await()

        assertEquals(
            """{"mediaInventoryItemID":"peaks-bluray","ownedSeasons":[2],"selectAllSeasons":false}""",
            routes.bodyOf(LIBRARY_SEASONS_PATH),
        )
        assertNull(vm.pendingCopyRemoval)
        assertFalse(vm.library.value.isSeasonOwned(1, titleId = "peaks"))
    }

    @Test
    fun removingACopysLastSeason_asksFirst_thenRemovesTheCopy_andClosesTheSeasonScreen() {
        loadLibrary(heatJson(), twinPeaksJson(PEAKS_BLURAY.copy(seasons = listOf(2))))
        val vm = peaks()
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("peaks", title = null)))

        vm.removeSeason(copy("peaks-bluray"), 2).await()
        assertEquals("peaks-bluray", vm.pendingCopyRemoval)
        assertTrue("an empty season list is never sent", routes.requestsTo(LIBRARY_SEASONS_PATH).isEmpty())
        assertTrue(routes.requestsTo(LIBRARY_REMOVE_PATH).isEmpty())

        vm.confirmCopyRemoval().await()

        assertNull(vm.pendingCopyRemoval)
        assertEquals("""{"mediaInventoryItemID":"peaks-bluray"}""", routes.bodyOf(LIBRARY_REMOVE_PATH))
        assertTrue(vm.seasonScreenShouldClose)
        assertTrue(vm.library.value.items(forTitleId = "peaks").isEmpty())

        vm.onSeasonScreenClosed()
        assertFalse(vm.seasonScreenShouldClose)
    }

    @Test
    fun cancellingThatQuestion_keepsTheCopy() {
        loadLibrary(twinPeaksJson(PEAKS_BLURAY.copy(seasons = listOf(2))))
        val vm = peaks()

        vm.removeSeason(copy("peaks-bluray"), 2)
        vm.cancelCopyRemoval()
        vm.confirmCopyRemoval().await()

        assertNull(vm.pendingCopyRemoval)
        assertTrue(routes.requestsTo(LIBRARY_REMOVE_PATH).isEmpty())
        assertFalse(vm.seasonScreenShouldClose)
    }

    @Test
    fun aCopyThatOwnsTheWholeSeries_hasNoSeasonToTakeOff() {
        loadLibrary(twinPeaksJson(PEAKS_BLURAY.copy(seasons = null)))
        val vm = peaks()

        assertNull(vm.removeSeason(copy("peaks-bluray"), 1))

        assertNull(vm.pendingCopyRemoval)
        assertTrue(routes.requestsTo(LIBRARY_SEASONS_PATH).isEmpty())
    }

    @Test
    fun aSeasonChangeThatFails_isReported_untilDismissed_andLeavesTheScreenOpen() {
        loadLibrary(twinPeaksJson(PEAKS_BLURAY.copy(seasons = listOf(2))))
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, errorJson(404, "not_found", "No inventory item found."))
        routes.on(LIBRARY_REMOVE_PATH, status(500))

        vm.addSeason(copy("peaks-bluray"), 1).await()
        assertEquals("No inventory item found.", vm.updateError)
        assertFalse(vm.isUpdating)
        vm.dismissUpdateError()
        assertNull(vm.updateError)

        vm.removeSeason(copy("peaks-bluray"), 2)
        vm.confirmCopyRemoval().await()
        assertEquals("Something went wrong. Try again.", vm.updateError)
        assertFalse(vm.seasonScreenShouldClose)
        assertEquals(1, vm.library.value.items(forTitleId = "peaks").size)
    }

    // MARK: Scanned copies and disputes (CLI-60)

    private val reportJson =
        """{"reviewId":"r1","upc":"00012569593466","status":"OPEN","fields":["TITLE"],"proposed":{"mediaItemFlyksID":"heat2","title":"Heat 2","mediaType":"movie"}}"""

    private val scannedHeat = TestCopy(
        "heat-scan", format = "FOUR_K_ULTRA_HD", condition = "GOOD", addedVia = "SCAN", mediaReleaseId = "rel-1",
        alsoIncludes = """["BLURAY","DIGITAL"]""",
        releaseEdition = """{"editionName":"Director's Definitive Edition","editionTags":[],"studioLabel":"Fox","regionCode":"A","discCount":2,"outOfPrint":null}""",
    )

    private val heatReleasesPath = "v1/media/heat/releases"

    private fun heatReleaseJson(id: String = "rel-1") =
        """[{"mediaReleaseId":"$id","upc":"012569593466","format":"FOUR_K_ULTRA_HD","alsoIncludes":["BLURAY","DIGITAL"],"status":"PROVISIONAL","edition":{"editionName":"Director's Definitive Edition","editionTags":[],"studioLabel":"Fox","regionCode":"A","discCount":2,"outOfPrint":null},"seasons":[]}]"""

    @Test
    fun aScannedCopysSheet_showsItsFormatsAndEditionReadOnly() {
        loadLibrary(heatJson(scannedHeat, HEAT_DVD))
        val vm = viewModel("heat")

        vm.startEditing(copy("heat-scan"))
        val scanned = checkNotNull(vm.edit!!.sheet.scanned)
        assertEquals("4K UHD + Blu-Ray + Digital", scanned.formats)
        assertEquals("Director's Definitive Edition · Fox", scanned.edition)
        assertNull(scanned.openDispute)

        vm.startEditing(copy("heat-dvd"))
        assertNull("a copy added by hand keeps its format picker", vm.edit!!.sheet.scanned)
    }

    @Test
    fun aScannedCopyNobodyNamedTheFormatOf_isNotSure_andGoesBackAsItCame() {
        val unsure = scannedHeat.copy(format = "UNKNOWN", alsoIncludes = "[]")
        loadLibrary(heatJson(unsure))
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(unsure.copy(condition = "VERY_GOOD"))))

        vm.startEditing(copy("heat-scan"))
        assertEquals("Not sure", vm.edit!!.sheet.scanned?.formats)
        vm.selectCondition(ItemCondition.VERY_GOOD)
        vm.saveEdit().await()

        assertEquals(
            """{"mediaInventoryItemID":"heat-scan","format":"UNKNOWN","condition":"VERY_GOOD"}""",
            routes.bodyOf(LIBRARY_UPDATE_PATH),
        )
        assertNull(vm.edit)
    }

    @Test
    fun scannedCopyLocked_isWordedAsOnIOS() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, errorJson(400, "scanned_copy_locked", "A scanned copy's format is its release's"))

        vm.startEditing(copy("heat-scan"))
        vm.selectCondition(ItemCondition.VERY_GOOD)
        vm.saveEdit().await()

        assertEquals(
            "This copy was added by scanning its barcode, so its format is the barcode’s and can’t be changed here.",
            vm.edit!!.sheet.errorMessage,
        )
    }

    @Test
    fun aCopysDispute_readsItsReleaseFromTheTitlesList_neverTheScan() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(heatReleasesPath, json(heatReleaseJson()))

        vm.startEditing(copy("heat-scan"))
        vm.startDispute().await()

        assertNull("the form takes the sheet's place", vm.edit)
        val form = checkNotNull(vm.dispute.form)
        assertEquals("012569593466", form.release.upc)
        assertEquals("Heat", form.fields.title)
        assertEquals("1999", form.release.year)
        assertEquals(MediaFormat.UHD_4K, form.fields.format)
        assertEquals(setOf(MediaFormat.BLURAY, MediaFormat.DIGITAL), form.fields.alsoIncludes)
        assertEquals("2", form.fields.discCount)
        assertTrue("a scan read counts as a scan", routes.requestsTo("v1/search/barcode").isEmpty())
    }

    @Test
    fun backOnTheForm_returnsToTheEditSheetAsItWas() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(heatReleasesPath, json(heatReleaseJson()))

        vm.startEditing(copy("heat-scan"))
        vm.selectCondition(ItemCondition.VERY_GOOD)
        vm.startDispute().await()
        vm.dispute.edit { it.copy(studioLabel = "Criterion") }
        vm.cancelDispute()

        // iOS pushes the form on the sheet, so its Back lands there again.
        assertNull(vm.dispute.form)
        val sheet = checkNotNull(vm.edit).sheet
        assertEquals("heat-scan", vm.edit!!.itemId)
        assertEquals("the sheet keeps what was changed on it", ItemCondition.VERY_GOOD, sheet.condition)
        assertEquals(false, sheet.scanned?.isPreparingDispute)

        vm.cancelEdit()
        vm.cancelDispute()
        assertNull("Back returns to the sheet once", vm.edit)
    }

    @Test
    fun aCopyItsReportMoved_usesItsOwnValues_andTheReportsBarcode() {
        loadLibrary(heatJson(scannedHeat.copy(openDispute = reportJson)))
        val vm = viewModel("heat")
        // The release is mapped to the title the copy left, so this title doesn't list it.
        routes.on(heatReleasesPath, json("[]"))

        vm.startEditing(copy("heat-scan"))
        assertEquals(listOf("TITLE"), vm.edit!!.sheet.scanned?.openDispute?.fields)
        vm.startDispute().await()

        val form = checkNotNull(vm.dispute.form)
        assertEquals("00012569593466", form.release.upc)
        assertNull(form.release.title)
        assertEquals("Heat 2", form.fields.title)
        assertEquals(MediaFormat.UHD_4K, form.fields.format)
        assertEquals("Fox", form.fields.studioLabel)
    }

    @Test
    fun aCopyWhoseBarcodeCantBeFound_saysSoOnTheSheet() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(heatReleasesPath, json(heatReleaseJson(id = "rel-other")))

        vm.startEditing(copy("heat-scan"))
        vm.startDispute().await()

        assertNull(vm.dispute.form)
        assertEquals("We couldn’t find this disc’s barcode. Scan the disc to report a problem.", vm.edit!!.sheet.errorMessage)
        assertEquals(false, vm.edit!!.sheet.scanned?.isPreparingDispute)
    }

    @Test
    fun aReportFromTheLibrary_thanksTheUser_andReadsTheWholeLibraryAgain() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(heatReleasesPath, json(heatReleaseJson()))
        vm.startEditing(copy("heat-scan"))
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, json(reportJson.replace("\"TITLE\"", "\"STUDIO_LABEL\"")))
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(scannedHeat.copy(openDispute = reportJson)))))

        vm.dispute.edit { it.copy(studioLabel = "Criterion") }
        vm.sendDispute().await()

        assertEquals("""{"upc":"012569593466","studioLabel":"Criterion"}""", routes.bodyOf(DISPUTES_PATH))
        assertEquals(ToastMessage("Thanks. We’ll review your report."), toasts.current.value)
        routes.awaitRequests(LIBRARY_PATH, 2)
        eventually { store.state.value.item("heat-scan")?.openDispute != null }
        assertEquals("the title's own read counts a view, so it isn't used", 1, routes.requestsTo(libraryTitlePath("heat")).size)
        assertNull(vm.dispute.form)
        assertNull("the edit sheet closes with the form, as on iOS", vm.edit)
        vm.cancelDispute()
        assertNull("a filed report leaves no sheet to go back to", vm.edit)
    }

    @Test
    fun aTitleReportThatMovesTheLastCopy_closesTheTitle() {
        loadLibrary(heatJson(scannedHeat))
        val vm = viewModel("heat")
        routes.on(heatReleasesPath, json(heatReleaseJson()))
        vm.startEditing(copy("heat-scan"))
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, json(reportJson))
        // The server moved the copy under Heat 2.
        routes.on(LIBRARY_PATH, json(libraryPageJson(inventoryTitleJson("heat2", "Heat 2", scannedHeat.copy(openDispute = reportJson)))))

        vm.dispute.edit { it.copy(title = "Heat 2") }
        vm.sendDispute().await()

        eventually { vm.isGone(vm.library.value) }
        assertEquals(1, vm.library.value.items("heat2").size)
    }

    // MARK: Missing discs, removal reasons and copies removed elsewhere (CLI-63)

    private val heatCombo = HEAT_DVD.copy(format = "FOUR_K_ULTRA_HD", alsoIncludes = """["BLURAY","DIGITAL"]""")
    private val copyGone = errorJson(409, "copy_no_longer_owned", "That copy is no longer owned.")

    @Test
    fun aComboCopysSheet_hasASwitchPerFormat_andSaveSendsOnlyTheMissingSet() {
        loadLibrary(heatJson(heatCombo, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(LIBRARY_MISSING_PATH, json(heatChangedJson(heatCombo.copy(missingFormats = """["DIGITAL"]"""), HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        val sheet = vm.edit!!.sheet
        assertTrue(sheet.showsMissing)
        assertEquals(listOf(MediaFormat.UHD_4K, MediaFormat.BLURAY, MediaFormat.DIGITAL), sheet.caseFormats)
        assertEquals("the title's other copy stays", 1, sheet.otherCopies)
        vm.toggleMissing(MediaFormat.DIGITAL)
        assertTrue(vm.edit!!.sheet.hasChanges)
        vm.saveEdit().await()

        assertNull(vm.edit)
        assertTrue("the format and condition didn't change", routes.requestsTo(LIBRARY_UPDATE_PATH).isEmpty())
        assertEquals("""{"mediaInventoryItemID":"heat-dvd","missingFormats":["DIGITAL"]}""", routes.bodyOf(LIBRARY_MISSING_PATH))
        assertEquals("Digital missing", copy("heat-dvd").missingLine)
    }

    @Test
    fun aSingleFormatCopy_hasNoSwitches() {
        loadLibrary()
        val vm = viewModel("heat")
        vm.startEditing(copy("heat-dvd"))
        assertFalse(vm.edit!!.sheet.showsMissing)
    }

    @Test
    fun aConditionAndAMissingDisc_sendTheUpdateFirst_thenTheMissingSet() {
        loadLibrary(heatJson(heatCombo, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(heatCombo.copy(condition = "ACCEPTABLE"), HEAT_BLURAY)))
        routes.on(LIBRARY_MISSING_PATH, json(heatChangedJson(heatCombo.copy(condition = "ACCEPTABLE", missingFormats = """["BLURAY"]"""), HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        vm.selectCondition(ItemCondition.ACCEPTABLE)
        vm.toggleMissing(MediaFormat.BLURAY)
        vm.saveEdit().await()

        assertEquals(listOf(LIBRARY_UPDATE_PATH, LIBRARY_MISSING_PATH), routes.paths().filter { it == LIBRARY_UPDATE_PATH || it == LIBRARY_MISSING_PATH })
        assertEquals("""{"mediaInventoryItemID":"heat-dvd","missingFormats":["BLURAY"]}""", routes.bodyOf(LIBRARY_MISSING_PATH))
        assertEquals(ItemCondition.ACCEPTABLE, copy("heat-dvd").condition)
        assertEquals("Blu-Ray missing", copy("heat-dvd").missingLine)
    }

    @Test
    fun aFailedMissingSet_afterTheUpdateWentThrough_retriesOnlyTheMissingSet() {
        loadLibrary(heatJson(heatCombo, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(heatCombo.copy(condition = "ACCEPTABLE"), HEAT_BLURAY)))
        routes.on(LIBRARY_MISSING_PATH, status(500), json(heatChangedJson(heatCombo.copy(condition = "ACCEPTABLE", missingFormats = """["BLURAY"]"""), HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        vm.selectCondition(ItemCondition.ACCEPTABLE)
        vm.toggleMissing(MediaFormat.BLURAY)
        vm.saveEdit().await()
        assertTrue(vm.edit!!.sheet.errorMessage != null)
        assertFalse("the update is in", vm.edit!!.sheet.copyChanged)
        assertTrue(vm.edit!!.sheet.canSave)

        vm.saveEdit().await()

        assertNull(vm.edit)
        assertEquals(1, routes.requestsTo(LIBRARY_UPDATE_PATH).size)
        assertEquals(2, routes.requestsTo(LIBRARY_MISSING_PATH).size)
    }

    /** The switches follow the case on the sheet; the saved set is read against the case being saved. */
    @Test
    fun aCaseCutToOneFormat_dropsItsSwitches_andSendsNoMissingSet() {
        val flagged = HEAT_DVD.copy(format = "BLURAY", alsoIncludes = """["DVD"]""", missingFormats = """["DVD"]""")
        loadLibrary(heatJson(flagged, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, json(heatChangedJson(flagged.copy(alsoIncludes = "[]", missingFormats = "[]"), HEAT_BLURAY)))

        assertEquals("DVD missing", copy("heat-dvd").missingLine)
        vm.startEditing(copy("heat-dvd"))
        assertEquals(setOf(MediaFormat.DVD), vm.edit!!.sheet.missing)
        vm.answerCase(vm.edit!!.sheet.case.answering(false))
        val sheet = vm.edit!!.sheet
        assertFalse(sheet.showsMissing)
        assertFalse("the server trims the set itself", sheet.missingChanged)
        vm.saveEdit().await()

        assertEquals(1, routes.requestsTo(LIBRARY_UPDATE_PATH).size)
        assertTrue(routes.requestsTo(LIBRARY_MISSING_PATH).isEmpty())
    }

    @Test
    fun everyFormatFlagged_holdsTheSave() {
        loadLibrary(heatJson(HEAT_DVD.copy(format = "BLURAY", alsoIncludes = """["DVD"]"""), HEAT_BLURAY))
        val vm = viewModel("heat")

        vm.startEditing(copy("heat-dvd"))
        vm.toggleMissing(MediaFormat.BLURAY)
        assertTrue(vm.edit!!.sheet.canSave)
        vm.toggleMissing(MediaFormat.DVD)
        val sheet = vm.edit!!.sheet
        assertTrue(sheet.allMissing)
        assertFalse(sheet.canSave)
        vm.saveEdit().await()

        assertTrue(routes.requestsTo(LIBRARY_MISSING_PATH).isEmpty())
        assertTrue("the sheet stays, offering Remove Instead", vm.edit != null)
    }

    @Test
    fun aScannedCombo_takesTheSwitchesToo_andSendsNoUpdate() {
        val scanned = heatCombo.copy(addedVia = "SCAN", mediaReleaseId = "rel-1")
        loadLibrary(heatJson(scanned, HEAT_BLURAY))
        val vm = viewModel("heat")
        routes.on(LIBRARY_MISSING_PATH, json(heatChangedJson(scanned.copy(missingFormats = """["DIGITAL"]"""), HEAT_BLURAY)))

        vm.startEditing(copy("heat-dvd"))
        assertEquals(listOf(MediaFormat.UHD_4K, MediaFormat.BLURAY, MediaFormat.DIGITAL), vm.edit!!.sheet.caseFormats)
        vm.toggleMissing(MediaFormat.DIGITAL)
        vm.saveEdit().await()

        assertTrue(routes.requestsTo(LIBRARY_UPDATE_PATH).isEmpty())
        assertEquals("""{"mediaInventoryItemID":"heat-dvd","missingFormats":["DIGITAL"]}""", routes.bodyOf(LIBRARY_MISSING_PATH))
    }

    @Test
    fun aSaveOfACopyRemovedOnAnotherDevice_closesTheSheet_dropsTheCopy_andSaysSo() {
        loadLibrary()
        val vm = viewModel("heat")
        routes.on(LIBRARY_UPDATE_PATH, copyGone)

        vm.startEditing(copy("heat-dvd"))
        vm.selectCondition(ItemCondition.ACCEPTABLE)
        vm.saveEdit().await()

        assertNull(vm.edit)
        assertEquals(ToastMessage("This copy was removed on another device."), toasts.current.value)
        assertEquals(listOf("heat-bluray"), vm.library.value.items(forTitleId = "heat").map { it.id })
    }

    @Test
    fun removingWithAReason_sendsIt_andAMistakeSaysRemovedFromLibrary() {
        loadLibrary()
        val vm = viewModel("heat")
        routes.on(LIBRARY_REMOVE_PATH, json(heatChangedJson(HEAT_BLURAY)), json(mutationJson("heat", title = null)))

        vm.startEditing(copy("heat-dvd"))
        vm.removeEdited(NoLongerOwnedReason.TRADED).await()
        assertEquals(ToastMessage("Moved to Previously Owned"), toasts.current.value)

        vm.startEditing(copy("heat-bluray"))
        assertEquals("the last copy has no others", 0, vm.edit!!.sheet.otherCopies)
        vm.removeEdited(NoLongerOwnedReason.ADDED_BY_MISTAKE).await()
        assertEquals(ToastMessage("Removed from library"), toasts.current.value)

        assertEquals(
            listOf(
                """{"mediaInventoryItemID":"heat-dvd","reason":"TRADED"}""",
                """{"mediaInventoryItemID":"heat-bluray","reason":"ADDED_BY_MISTAKE"}""",
            ),
            routes.requestsTo(LIBRARY_REMOVE_PATH).map { it.body!!.utf8() },
        )
    }

    @Test
    fun aCopysLastSeason_removedWithAReason_sendsIt() {
        loadLibrary(twinPeaksJson(PEAKS_BLURAY.copy(seasons = listOf(2))))
        val vm = peaks()
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("peaks", title = null)))

        vm.removeSeason(copy("peaks-bluray"), 2)
        vm.confirmCopyRemoval(NoLongerOwnedReason.DAMAGED).await()

        assertEquals("""{"mediaInventoryItemID":"peaks-bluray","reason":"DAMAGED"}""", routes.bodyOf(LIBRARY_REMOVE_PATH))
        assertEquals(ToastMessage("Moved to Previously Owned"), toasts.current.value)
        assertTrue(vm.seasonScreenShouldClose)
    }

    @Test
    fun aSeasonChangeToACopyRemovedElsewhere_saysSo_withoutTheErrorDialog() {
        loadLibrary(heatJson(), twinPeaksJson(PEAKS_BLURAY))
        val vm = peaks()
        routes.on(LIBRARY_SEASONS_PATH, copyGone)

        vm.addSeason(copy("peaks-bluray"), 3).await()

        assertNull(vm.updateError)
        assertEquals(ToastMessage("This copy was removed on another device."), toasts.current.value)
        assertTrue(vm.library.value.items(forTitleId = "peaks").isEmpty())
    }
}
