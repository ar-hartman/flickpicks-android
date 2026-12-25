package com.flykpicks.android.ui.screens.search

import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.TitleRelease
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.seasonRunsText
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.store.RecommendationSection
import com.flykpicks.android.testing.LIBRARY_ADD_PATH
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.LIBRARY_REMOVE_PATH
import com.flykpicks.android.testing.PEAKS_BLURAY
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SEARCH_PATH
import com.flykpicks.android.testing.SEASONS_JSON
import com.flykpicks.android.testing.TestCopy
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.TestStores
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.heatJson
import com.flykpicks.android.testing.inventoryTitleJson
import com.flykpicks.android.testing.libraryPageJson
import com.flykpicks.android.testing.libraryTitlePath
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.heatChangedJson
import com.flykpicks.android.testing.twinPeaksChangedJson
import com.flykpicks.android.testing.mediaListJson
import com.flykpicks.android.testing.movieItemJson
import com.flykpicks.android.testing.mutationJson
import com.flykpicks.android.testing.partsOf
import com.flykpicks.android.testing.path
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.tvItemJson
import com.flykpicks.android.testing.twinPeaksJson
import com.flykpicks.android.testing.FakeBackPhotoReader
import com.flykpicks.android.testing.FakePhotoEncoder
import com.flykpicks.android.ui.components.AddToLibraryRequest
import com.flykpicks.android.ui.components.AddToLibraryState
import com.flykpicks.android.ui.components.ReleaseChoice
import com.flykpicks.android.ui.components.ReleaseLines
import com.flykpicks.android.ui.components.ReleaseList
import com.flykpicks.android.ui.components.lines
import com.flykpicks.android.ui.components.SaveHint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

private const val HEAT_ITEM_PATH = "v1/media/heat"
private const val PEAKS_ITEM_PATH = "v1/media/peaks"
private const val PEAKS_SEASONS_PATH = "v1/media/tv/peaks/seasons"
private const val RONIN_ITEM_PATH = "v1/media/ronin"
private const val HEAT_RELEASES_PATH = "v1/media/heat/releases"
private const val PEAKS_RELEASES_PATH = "v1/media/peaks/releases"
private const val SCAN_UPC = "012569593466"

/** A title opened from Discover and its add sheet, against the production networking stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchItemDetailViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var stores: TestStores
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val encoder = FakePhotoEncoder()
    private val backReader = FakeBackPhotoReader()

    private val heat = movieItemJson("heat", "Heat", "[80, 18]")
    private val peaks = tvItemJson("peaks", "Twin Peaks")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        stores = TestStores(net, appScope)
        routes.on(HEAT_ITEM_PATH, json(heat))
        routes.on(PEAKS_ITEM_PATH, json(peaks))
        routes.on(PEAKS_SEASONS_PATH, json(SEASONS_JSON))
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    /** Opens [flyksId] as a search result, as the Search screen does. */
    private fun openFromSearch(flyksId: String, source: String = FlykSource.SEARCH_RESULTS): SearchItemDetailViewModel {
        routes.on(SEARCH_PATH, json(mediaListJson(heat, peaks)))
        runBlocking { stores.search.search("anything") }
        return viewModel(flyksId, source)
    }

    private fun viewModel(flyksId: String, source: String) = stores.searchDetail(flyksId, source, encoder, backReader)

    private fun SearchItemDetailViewModel.save() = runBlocking { saveToLibrary().join() }

    /** "Add To Inventory", and its release list's read (EP-030b; none on file here unless routed). */
    private fun SearchItemDetailViewModel.openSheet() = runBlocking { openAddSheet()?.join() }

    // MARK: Showing the title

    @Test
    fun aSearchResult_showsAtOnce_andReportsTheViewWithItsSource() {
        val vm = openFromSearch("heat")

        assertEquals("Heat", vm.item?.title)
        routes.awaitRequests(HEAT_ITEM_PATH, 1)
        assertEquals(FlykSource.SEARCH_RESULTS, routes.requestsTo(HEAT_ITEM_PATH).single().headers[FlykSource.HEADER])
        assertTrue(routes.requestsTo(PEAKS_SEASONS_PATH).isEmpty())
    }

    @Test
    fun aRecommendation_isFoundInItsRow_andAttributedToIt() {
        for (section in RecommendationSection.entries - RecommendationSection.POPULAR_TV) routes.on(section.path, json("[]"))
        routes.on(RecommendationSection.POPULAR_TV.path, json(mediaListJson(peaks)))
        runBlocking { stores.recommendations.loadIfNeeded() }

        val vm = viewModel("peaks", RecommendationSection.POPULAR_TV.source)

        assertEquals("Twin Peaks", vm.item?.title)
        routes.awaitRequests(PEAKS_ITEM_PATH, 1)
        assertEquals("recommendation.popularTV", routes.requestsTo(PEAKS_ITEM_PATH).single().headers[FlykSource.HEADER])
    }

    @Test
    fun aSeries_fetchesItsSeasons_withTheSameSource() {
        val vm = openFromSearch("peaks")

        routes.awaitRequests(PEAKS_SEASONS_PATH, 1)
        assertEquals(FlykSource.SEARCH_RESULTS, routes.requestsTo(PEAKS_SEASONS_PATH).single().headers[FlykSource.HEADER])
        eventually { vm.seasons.size == 3 }
        assertFalse(vm.seasonsLoading)
    }

    @Test
    fun afterProcessDeath_theTitleComesFromTheServer() {
        val vm = viewModel("peaks", FlykSource.SEARCH_RESULTS)

        eventually { vm.item != null }
        assertEquals("Twin Peaks", vm.item?.title)
        assertEquals(1, routes.requestsTo(PEAKS_ITEM_PATH).size)
        routes.awaitRequests(PEAKS_SEASONS_PATH, 1)
    }

    // CLI-24. Ronin has no response queued by setUp, so each test answers its detail fetch itself.

    private val listedBackdrop = "https://cdn.example/backdrops/w1280/listed.jpg"

    private fun openRoninFromSearch(): SearchItemDetailViewModel {
        val ronin = movieItemJson("ronin", "Ronin", "[80]", backdropUrl = listedBackdrop)
        routes.on(SEARCH_PATH, json(mediaListJson(ronin, heat)))
        runBlocking { stores.search.search("anything") }
        return viewModel("ronin", FlykSource.SEARCH_RESULTS)
    }

    @Test
    fun theBackdrop_isTheRowsAtOnce_thenTheTitlesOwnWhenItDiffers() {
        val pinned = "https://cdn.example/backdrops/w1280/pinned.jpg"
        routes.on(RONIN_ITEM_PATH, json(movieItemJson("ronin", "Ronin", "[80]", backdropUrl = pinned)))
        val detail = routes.hold(RONIN_ITEM_PATH)

        val vm = openRoninFromSearch()

        routes.awaitRequests(RONIN_ITEM_PATH, 1)
        assertEquals("shown before the title's own answer", listedBackdrop, vm.item?.backdropUrl)
        detail.countDown()
        eventually { vm.item?.backdropUrl == pinned }
        assertEquals("Ronin", vm.item?.title)
    }

    @Test
    fun theRowsBackdrop_stays_whenTheTitlesOwnFetchFails() {
        routes.on(RONIN_ITEM_PATH, errorJson(500, "internal_error", "Something went wrong."))

        val vm = openRoninFromSearch()

        routes.awaitRequests(RONIN_ITEM_PATH, 1)
        Thread.sleep(200)
        assertEquals(listedBackdrop, vm.item?.backdropUrl)
        assertNull(vm.loadError)
    }

    @Test
    fun aRestoredTitleTheServerCantFind_saysWhy_andRetryAsksAgain() {
        routes.on("v1/media/gone", errorJson(404, "not_found", "No media item found."), json(movieItemJson("gone", "Found it")))

        val vm = viewModel("gone", FlykSource.SEARCH_RESULTS)
        eventually { vm.loadError != null }
        assertNull(vm.item)
        assertEquals("No media item found.", vm.loadError)

        runBlocking { vm.retry().join() }

        assertEquals("Found it", vm.item?.title)
        assertNull(vm.loadError)
    }

    // MARK: "In Your Library" (CLI-59). Ronin again: each test answers its detail fetch itself.

    private val roninDvd = TestCopy("ronin-dvd")
    private val fetchedBackdrop = "https://cdn.example/backdrops/w1280/fetched.jpg"

    private fun roninTitleJson() = inventoryTitleJson("ronin", "Ronin", roninDvd, genreIds = "[80]")

    /** Ronin's own fetch. Its backdrop differs from the row's, so a test can see when it has landed. */
    private fun roninDetail(ownedCopies: Int?) =
        json(movieItemJson("ronin", "Ronin", "[80]", backdropUrl = fetchedBackdrop, ownedCopies = ownedCopies))

    /** The app holds a copy of Ronin, as after the Library tab loaded. */
    private fun holdRonin() {
        routes.on(LIBRARY_PATH, json(libraryPageJson(roninTitleJson())))
        runBlocking { stores.library.load() }
    }

    private fun SearchItemDetailViewModel.awaitDetail() = eventually { item?.backdropUrl == fetchedBackdrop }

    private val SearchItemDetailViewModel.owned: Boolean get() = isInLibrary(library.value)

    @Test
    fun anOwnedTitle_isInTheLibrary_fromTheServersCount_beforeTheLibraryHasLoaded() {
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 2))

        val vm = openRoninFromSearch()
        vm.awaitDetail()

        assertEquals(2, vm.ownedCopies)
        assertTrue(vm.owned)
        assertFalse(vm.library.value.hasLoaded)
        assertTrue("never the library's read as well (DEC-19)", routes.requestsTo(libraryTitlePath("ronin")).isEmpty())
        assertTrue(routes.requestsTo(LIBRARY_PATH).isEmpty())
    }

    @Test
    fun aCountOfZero_winsOverACopyTheAppStillHolds() {
        holdRonin()
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 0))
        val count = routes.hold(RONIN_ITEM_PATH)

        val vm = openRoninFromSearch()
        routes.awaitRequests(RONIN_ITEM_PATH, 1)
        assertTrue("until the count comes, the held library guesses", vm.owned)
        count.countDown()
        vm.awaitDetail()

        assertEquals(0, vm.ownedCopies)
        assertFalse(vm.owned)
    }

    @Test
    fun withoutACount_theHeldLibraryStillGuesses() {
        holdRonin()
        // The server couldn't count, so it left the field out.
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = null))

        val vm = openRoninFromSearch()
        vm.awaitDetail()

        assertNull(vm.ownedCopies)
        assertTrue(vm.owned)
    }

    @Test
    fun anAddFromThisScreen_showsTheTitleOwned_afterACountOfZero() {
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 0))
        routes.on(LIBRARY_ADD_PATH, json(mutationJson("ronin", roninTitleJson())))
        val vm = openRoninFromSearch()
        vm.awaitDetail()
        assertFalse(vm.owned)

        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.DVD) }
        vm.save()

        eventually { vm.ownedCopies == 1 }
        assertTrue(vm.owned)
    }

    @Test
    fun aCountThatLandsAfterAnAdd_cannotTakeTheChipOff() {
        // The count was read before the add reached the server, and arrives after its answer.
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 0))
        val staleCount = routes.hold(RONIN_ITEM_PATH)
        routes.on(LIBRARY_ADD_PATH, json(mutationJson("ronin", roninTitleJson())))
        val vm = openRoninFromSearch()
        routes.awaitRequests(RONIN_ITEM_PATH, 1)

        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.DVD) }
        vm.save()
        staleCount.countDown()
        vm.awaitDetail()

        assertEquals(1, vm.ownedCopies)
        assertTrue(vm.owned)
    }

    @Test
    fun aRemovalElsewhere_takesTheChipOff() {
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 1))
        routes.on(LIBRARY_REMOVE_PATH, json(mutationJson("ronin", title = null)))
        val vm = openRoninFromSearch()
        vm.awaitDetail()
        assertTrue(vm.owned)

        // As from the Library tab, while this screen waits in Discover's back stack.
        runBlocking { stores.library.removeItem("ronin-dvd") }

        eventually { vm.ownedCopies == 0 }
        assertFalse(vm.owned)
    }

    @Test
    fun aRestoredTitle_takesItsCountFromTheFetch() {
        routes.on(RONIN_ITEM_PATH, roninDetail(ownedCopies = 1))

        val vm = viewModel("ronin", FlykSource.SEARCH_RESULTS)
        eventually { vm.item != null && vm.ownedCopies != null }

        assertEquals(1, vm.ownedCopies)
        assertTrue(vm.owned)
    }

    // MARK: Adding

    @Test
    fun addingAFilm_sendsOneCopy_closesTheSheet_andTheLibraryHasIt() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openFromSearch("heat")

        vm.openSheet()
        assertEquals("no release on file skips the list", AddToLibraryState(isTV = false), vm.addSheet)
        vm.editAddSheet { it.withFormat(MediaFormat.DVD) }
        vm.save()

        // CLI-74: a movie never asks for all seasons (400 invalid_seasons since LIB-03).
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"DVD","condition":"UNKNOWN","selectAllSeasons":false,"alsoIncludes":[]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
        assertEquals(FlykSource.LIBRARY_DETAIL, routes.requestsTo(LIBRARY_ADD_PATH).single().headers[FlykSource.HEADER])
        assertNull(vm.addSheet)
        assertTrue(vm.library.value.items("heat").isNotEmpty())
    }

    @Test
    fun addingAWholeSeries_sendsAllSeasons() {
        routes.on(LIBRARY_ADD_PATH, json(twinPeaksChangedJson()))
        val vm = openFromSearch("peaks")

        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.BLURAY) }
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"peaks","format":"BLURAY","condition":"UNKNOWN","selectAllSeasons":true,"alsoIncludes":[]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
        assertNull(vm.addSheet)
    }

    @Test
    fun pickedSeasons_goOneCopyPerFormatAndCondition_lowestSeasonFirst() {
        routes.on(LIBRARY_ADD_PATH, json(twinPeaksChangedJson()), json(twinPeaksChangedJson()))
        val vm = openFromSearch("peaks")

        vm.openSheet()
        vm.editAddSheet { it.withAllSeasons(false).toggling(3).toggling(1).toggling(2) }
        assertFalse(vm.addSheet!!.canSave)
        vm.editAddSheet { it.copy(seasonsConfirmed = true).withSeasonFormat(2, MediaFormat.DVD).withSeasonCondition(2, ItemCondition.GOOD) }
        assertFalse("each season's format is picked (DEC-09)", vm.addSheet!!.canSave)
        vm.editAddSheet { it.withSeasonFormat(1, MediaFormat.BLURAY).withSeasonFormat(3, MediaFormat.BLURAY) }
        vm.save()

        assertEquals(
            listOf(
                """{"mediaItemFlyksID":"peaks","format":"BLURAY","condition":"UNKNOWN","ownedSeasons":[1,3],"selectAllSeasons":false,"alsoIncludes":[]}""",
                """{"mediaItemFlyksID":"peaks","format":"DVD","condition":"GOOD","ownedSeasons":[2],"selectAllSeasons":false,"alsoIncludes":[]}""",
            ),
            routes.requestsTo(LIBRARY_ADD_PATH).map { it.body!!.utf8() },
        )
        assertNull(vm.addSheet)
    }

    @Test
    fun whenALaterCopyFails_theSeasonsAlreadyAddedLeaveTheSelection_soSavingAgainSendsOnlyTheRest() {
        routes.on(
            LIBRARY_ADD_PATH,
            json(twinPeaksChangedJson()),
            errorJson(500, "server_error", "Couldn't add that."),
            json(twinPeaksChangedJson(PEAKS_BLURAY)),
        )
        val vm = openFromSearch("peaks")
        vm.openSheet()
        vm.editAddSheet {
            it.withAllSeasons(false).toggling(1).toggling(2).copy(seasonsConfirmed = true)
                .withSeasonFormat(1, MediaFormat.BLURAY).withSeasonFormat(2, MediaFormat.DVD)
        }

        vm.save()

        val sheet = vm.addSheet!!
        assertEquals("Added Season 1. Couldn't add that.", sheet.errorMessage)
        assertEquals(setOf(2), sheet.selectedSeasons)
        assertFalse(sheet.isSaving)

        vm.save()

        assertEquals(3, routes.requestsTo(LIBRARY_ADD_PATH).size)
        assertTrue(routes.requestsTo(LIBRARY_ADD_PATH).last().body!!.utf8().contains(""""ownedSeasons":[2]"""))
        assertNull(vm.addSheet)
    }

    /** DEC-41: adding a whole series spends the `media` budget; a 429 keeps the picks and Save waits. */
    @Test
    fun aRateLimitedAdd_keepsTheSelection_andSaveWaitsForTheDeadline() {
        routes.on(LIBRARY_ADD_PATH, rateLimitedJson("Too many requests in a short time. Try again in a minute."))
        val vm = openFromSearch("peaks")
        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.DVD).copy(condition = ItemCondition.GOOD) }

        vm.save()

        val sheet = vm.addSheet!!
        assertEquals("Too many requests in a short time. Try again in a minute.", sheet.errorMessage)
        assertEquals(Instant.parse("2026-10-07T21:05:00Z"), sheet.retryAt)
        assertEquals(MediaFormat.DVD, sheet.format)
        assertEquals(ItemCondition.GOOD, sheet.condition)
        assertTrue(sheet.allSeasons)
        assertFalse(sheet.isSaving)
    }

    @Test
    fun aFailedAdd_keepsTheSheetOpen_withTheMessage() {
        routes.on(LIBRARY_ADD_PATH, errorJson(400, "bad_request", "Received null media item!"))
        val vm = openFromSearch("heat")
        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.UNKNOWN) }

        vm.save()

        assertEquals("Received null media item!", vm.addSheet?.errorMessage)
        assertFalse(vm.library.value.items.any { it.titleId == "heat" })
    }

    @Test
    fun theSheet_cantBeClosedOrChangedWhileSaving() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val inFlight = routes.hold(LIBRARY_ADD_PATH)
        val vm = openFromSearch("heat")
        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.BLURAY) }

        val save = vm.saveToLibrary()
        routes.awaitRequests(LIBRARY_ADD_PATH, 1)
        vm.cancelAddSheet()
        vm.editAddSheet { it.copy(format = MediaFormat.VHS) }

        assertNotNull(vm.addSheet)
        assertTrue(vm.addSheet!!.isSaving)
        assertEquals(MediaFormat.BLURAY, vm.addSheet!!.format)
        inFlight.countDown()
        runBlocking { save.join() }
        assertNull(vm.addSheet)
    }

    /** CLI-61: the answer to "Anything else in the case?" goes as alsoIncludes, in tier order. */
    @Test
    fun aComboPacksAdd_sendsTheCasesOtherFormats() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openFromSearch("heat")

        vm.openSheet()
        vm.editAddSheet {
            it.withFormat(MediaFormat.UHD_4K).copy(case = CaseAnswer().answering(true).toggling(MediaFormat.DIGITAL).toggling(MediaFormat.BLURAY))
        }
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"FOUR_K_ULTRA_HD","condition":"UNKNOWN","selectAllSeasons":false,"alsoIncludes":["BLURAY","DIGITAL"]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    // MARK: Sheet state

    @Test
    fun turningAllSeasonsBackOn_forgetsThePicks() {
        val picked = AddToLibraryState(isTV = true).withAllSeasons(false).toggling(1).copy(seasonsConfirmed = true)
            .withSeasonFormat(1, MediaFormat.DVD)

        assertEquals(AddToLibraryState(isTV = true), picked.withAllSeasons(true))
    }

    @Test
    fun aSeriesNeedsConfirmedSeasons_beforeItCanBeSaved_butAFilmNeedsOnlyItsFormat() {
        val series = AddToLibraryState(isTV = true).withAllSeasons(false)
        assertFalse(series.canSave)
        assertFalse(series.toggling(2).canSave)
        assertFalse(series.toggling(2).copy(seasonsConfirmed = true).canSave)
        assertTrue(series.toggling(2).copy(seasonsConfirmed = true).withSeasonFormat(2, MediaFormat.UNKNOWN).canSave)
        assertFalse(series.copy(seasonsConfirmed = true).canSave)
        assertFalse("nothing is preselected (DEC-09)", AddToLibraryState(isTV = false).canSave)
        assertTrue(AddToLibraryState(isTV = false).withFormat(MediaFormat.UNKNOWN).canSave)
        assertEquals(
            listOf(AddToLibraryRequest(MediaFormat.BLURAY, ItemCondition.UNKNOWN, seasons = null)),
            AddToLibraryState(isTV = false, allSeasons = false).withFormat(MediaFormat.BLURAY).requests(),
        )
    }

    /** The footer says what Save waits for, in iOS's order and words (CLI-27, CLI-33). */
    @Test
    fun theSaveHint_namesWhatsLeft() {
        assertEquals(SaveHint("Choose a format, or Not sure, to continue."), AddToLibraryState(isTV = false).saveHint(photosReady = false))
        val series = AddToLibraryState(isTV = true).withAllSeasons(false)
        assertEquals(SaveHint("Select at least one season to continue.", isProblem = true), series.saveHint(false))
        assertEquals(SaveHint("Confirm your season selection above to continue."), series.toggling(1).saveHint(false))
        assertEquals(
            SaveHint("Choose each season’s format, or Not sure, to continue."),
            series.toggling(1).copy(seasonsConfirmed = true).saveHint(false),
        )
        assertEquals(
            SaveHint(CaseAnswer.HOLD_HINT),
            AddToLibraryState(isTV = false).withFormat(MediaFormat.DVD).copy(case = CaseAnswer().answering(true)).saveHint(false),
        )
        assertNull(AddToLibraryState(isTV = false).withFormat(MediaFormat.DVD).saveHint(false))
        assertNull("the list moves on by itself", AddToLibraryState(isTV = false, releases = ReleaseList.Loading).saveHint(false))
    }

    /** CLI-58 (user, 2026-12-24): the menus start on "Not sure", so an untouched add claims no grade. */
    @Test
    fun aNewAdd_startsOnNotSure_forTheCopyAndForEachPickedSeason() {
        val series = AddToLibraryState(isTV = true)
        assertEquals(ItemCondition.UNKNOWN, series.condition)

        val picked = series.withAllSeasons(false).toggling(2).toggling(1).copy(seasonsConfirmed = true)
            .withSeasonCondition(1, ItemCondition.GOOD)

        assertEquals(ItemCondition.UNKNOWN, picked.conditionOf(2))
        assertEquals(
            listOf(
                AddToLibraryRequest(MediaFormat.BLURAY, ItemCondition.GOOD, seasons = listOf(1)),
                AddToLibraryRequest(MediaFormat.BLURAY, ItemCondition.UNKNOWN, seasons = listOf(2)),
            ),
            picked.withSeasonFormat(1, MediaFormat.BLURAY).withSeasonFormat(2, MediaFormat.BLURAY).requests(),
        )
    }

    @Test
    fun seasonList_namesOneOrMany() {
        assertEquals("Season 2", seasonList(listOf(2)))
        assertEquals("Seasons 1, 3", seasonList(listOf(3, 1)))
    }

    // MARK: A title add's releases (CLI-62, as iOS CLI-33)

    private fun releaseJson(
        id: String,
        upc: String,
        format: String,
        alsoIncludes: String = "[]",
        seasons: String = "[]",
        region: String? = null,
        discs: Int? = null,
    ) = """{"mediaReleaseId":"$id","upc":"$upc","format":"$format","alsoIncludes":$alsoIncludes,"status":"PROVISIONAL",
        |"edition":{"editionName":null,"editionTags":[],"studioLabel":null,"regionCode":${region?.let { "\"$it\"" } ?: "null"},
        |"discCount":${discs ?: "null"},"outOfPrint":null},"seasons":$seasons}""".trimMargin()

    private val heat4k = releaseJson("r4k", "012345678905", "FOUR_K_ULTRA_HD", alsoIncludes = """["BLURAY"]""", region = "A", discs = 2)
    private val heatUnnamed = releaseJson("rU", "5012345678900", "UNKNOWN")

    @Test
    fun aTitleAdd_readsTheTitlesReleases_whenTheSheetOpens_andListsThemFirst() {
        routes.on(HEAT_RELEASES_PATH, json("[$heat4k,$heatUnnamed]"))
        val vm = openFromSearch("heat")
        assertTrue("not when the screen opens", routes.requestsTo(HEAT_RELEASES_PATH).isEmpty())

        vm.openSheet()

        val sheet = vm.addSheet!!
        assertTrue(sheet.showsReleaseList)
        val releases = (sheet.releases as ReleaseList.Loaded).releases
        assertEquals(
            TitleRelease(
                "r4k", "012345678905", MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY),
                EditionDTO(editionName = null, editionTags = emptyList(), studioLabel = null, regionCode = "A", discCount = 2, outOfPrint = null),
                emptyList(),
            ),
            releases[0],
        )
        assertEquals("a format nobody named", MediaFormat.UNKNOWN, releases[1].format)
        assertFalse("the list's rows move on; there's no Save", sheet.canSave)
        assertNull(sheet.saveHint(photosReady = false))
        assertEquals(
            ReleaseLines("4K UHD + Blu-Ray", "Barcode 012345678905", null, "Region A · 2 discs", null),
            releases[0].lines(emptyMap(), isSeries = false),
        )
        assertEquals("Format not named yet", releases[1].lines(emptyMap(), isSeries = false).formats)
    }

    @Test
    fun pickingAKnownRelease_sendsItsId_andTakesItsFormats_withNoCaseQuestion() {
        routes.on(HEAT_RELEASES_PATH, json("[$heat4k]"))
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openFromSearch("heat")
        vm.openSheet()
        val release = (vm.addSheet!!.releases as ReleaseList.Loaded).releases.single()

        vm.editAddSheet { it.choosing(ReleaseChoice.Picked(release)).copy(condition = ItemCondition.GOOD) }

        val sheet = vm.addSheet!!
        assertEquals(MediaFormat.UHD_4K, sheet.releaseFormat)
        assertEquals("From the release you chose.", sheet.releaseFormatSource)
        assertFalse(sheet.asksCase)
        assertTrue(sheet.canChangeRelease)
        vm.save()
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"FOUR_K_ULTRA_HD","condition":"GOOD","selectAllSeasons":false,"mediaReleaseId":"r4k"}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
        assertNull(vm.addSheet)
    }

    @Test
    fun pickingAReleaseNobodyNamed_asksForTheFormatAndCase_butNeverPhotos() {
        routes.on(HEAT_RELEASES_PATH, json("[$heatUnnamed]"))
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openFromSearch("heat")
        vm.openSheet()
        val release = (vm.addSheet!!.releases as ReleaseList.Loaded).releases.single()

        vm.editAddSheet { it.choosing(ReleaseChoice.Picked(release)) }
        assertNull(vm.addSheet!!.releaseFormat)
        assertEquals(SaveHint("Choose a format, or Not sure, to continue."), vm.addSheet!!.saveHint(false))
        vm.editAddSheet { it.withFormat(MediaFormat.DVD).copy(case = CaseAnswer().answering(true).toggling(MediaFormat.DIGITAL)) }
        assertFalse(vm.addSheet!!.namesReleaseFormat)
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"DVD","condition":"UNKNOWN","selectAllSeasons":false,"mediaReleaseId":"rU","alsoIncludes":["DIGITAL"]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    @Test
    fun aSeriesRelease_withSeasons_givesTheCopyThem() {
        routes.on(PEAKS_RELEASES_PATH, json("[${releaseJson("rS", "012345678905", "BLURAY", seasons = "[3,1,2]")}]"))
        routes.on(LIBRARY_ADD_PATH, json(twinPeaksChangedJson()))
        val vm = openFromSearch("peaks")
        vm.openSheet()
        val release = (vm.addSheet!!.releases as ReleaseList.Loaded).releases.single()
        assertEquals("Seasons 1–3", release.lines(emptyMap(), isSeries = true).seasons)

        vm.editAddSheet { it.choosing(ReleaseChoice.Picked(release)) }
        assertEquals(listOf(1, 2, 3), vm.addSheet!!.fixedSeasons)
        assertFalse(vm.addSheet!!.picksPerSeason)
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"peaks","format":"BLURAY","condition":"UNKNOWN","ownedSeasons":[1,2,3],"selectAllSeasons":false,"mediaReleaseId":"rS"}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    @Test
    fun aSeriesRelease_withoutSeasons_picksThemUnderOneFormat() {
        val release = TitleRelease("rD", "012345678905", MediaFormat.DVD, emptyList(), null, emptyList())
        val picked = AddToLibraryState(isTV = true, releases = ReleaseList.Loaded(listOf(release)))
            .choosing(ReleaseChoice.Picked(release))
            .withAllSeasons(false).toggling(2).toggling(1).copy(seasonsConfirmed = true)

        assertNull(picked.fixedSeasons)
        assertFalse("a release is one case", picked.picksPerSeason)
        assertEquals(
            listOf(AddToLibraryRequest(MediaFormat.DVD, ItemCondition.UNKNOWN, seasons = listOf(1, 2), alsoIncludes = null, mediaReleaseId = "rD")),
            picked.requests(),
        )
        assertEquals(
            "or every season",
            listOf(AddToLibraryRequest(MediaFormat.DVD, ItemCondition.UNKNOWN, seasons = null, alsoIncludes = null, selectAllSeasons = true, mediaReleaseId = "rD")),
            picked.withAllSeasons(true).requests(),
        )
    }

    @Test
    fun noneOfThese_isATitleAddAsBefore() {
        routes.on(HEAT_RELEASES_PATH, json("[$heat4k]"))
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openFromSearch("heat")
        vm.openSheet()

        vm.editAddSheet { it.choosing(ReleaseChoice.NoneOfThese).withFormat(MediaFormat.VHS) }
        assertTrue(vm.addSheet!!.canChangeRelease)
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"VHS","condition":"UNKNOWN","selectAllSeasons":false,"alsoIncludes":[]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    /** Agreed with iOS CLI-33: Change (and a pick) forgets what was picked under the last choice, but not the condition. */
    @Test
    fun changingTheRelease_forgetsTheFormatCaseAndSeasons_butKeepsTheCondition() {
        val release = TitleRelease("rU", "012345678905", MediaFormat.UNKNOWN, emptyList(), null, emptyList())
        val listed = AddToLibraryState(isTV = true, releases = ReleaseList.Loaded(listOf(release)))
        val picked = listed.choosing(ReleaseChoice.Picked(release))
            .withFormat(MediaFormat.DVD).copy(case = CaseAnswer().answering(true), condition = ItemCondition.GOOD)
            .withAllSeasons(false).toggling(1)

        val back = picked.changingRelease()
        assertEquals(listed.copy(condition = ItemCondition.GOOD), back)
        assertTrue(back.showsReleaseList)
        assertEquals(
            listed.copy(condition = ItemCondition.GOOD, choice = ReleaseChoice.NoneOfThese),
            picked.choosing(ReleaseChoice.NoneOfThese),
        )
    }

    @Test
    fun aFailedRead_offersTryAgain() {
        routes.on(HEAT_RELEASES_PATH, errorJson(500, "server_error", "Oops"), json("[$heat4k]"))
        val vm = openFromSearch("heat")
        vm.openSheet()
        assertEquals(ReleaseList.Failed, vm.addSheet!!.releases)
        assertTrue(vm.addSheet!!.showsReleaseList)
        assertTrue("None of these, then Change, can come back to it", vm.addSheet!!.canChangeRelease)

        runBlocking { vm.retryReleases()?.join() }

        assertEquals(1, (vm.addSheet!!.releases as ReleaseList.Loaded).releases.size)
    }

    @Test
    fun aTitleWithNoReleases_skipsTheStep() {
        routes.on(HEAT_RELEASES_PATH, json("[]"))
        val vm = openFromSearch("heat")
        vm.openSheet()
        assertEquals(AddToLibraryState(isTV = false), vm.addSheet)
    }

    @Test
    fun aReleaseThatMoved_readsTheListAgain_andSaysWhy() {
        val other = releaseJson("rB", "012345678912", "BLURAY")
        routes.on(HEAT_RELEASES_PATH, json("[$heat4k]"), json("[$other]"))
        routes.on(LIBRARY_ADD_PATH, errorJson(422, "release_not_for_title", "That release isn't one of this title's."))
        val vm = openFromSearch("heat")
        vm.openSheet()
        val release = (vm.addSheet!!.releases as ReleaseList.Loaded).releases.single()
        vm.editAddSheet { it.choosing(ReleaseChoice.Picked(release)).copy(condition = ItemCondition.GOOD) }

        vm.save()
        eventually { vm.addSheet?.releases is ReleaseList.Loaded && vm.addSheet?.releases != ReleaseList.Loaded(listOf(release)) }

        val sheet = vm.addSheet!!
        assertTrue(sheet.showsReleaseList)
        assertEquals("rB", (sheet.releases as ReleaseList.Loaded).releases.single().mediaReleaseId)
        assertEquals("That release has moved to another title. Choose again from the list as it is now.", sheet.releaseNotice)
        assertEquals(ItemCondition.GOOD, sheet.condition)
        assertFalse(sheet.isSaving)
        assertNull(sheet.errorMessage)
        assertNull("a new pick clears it", sheet.choosing(ReleaseChoice.NoneOfThese).releaseNotice)
    }

    @Test
    fun aReleaseThatMoved_withNoneLeft_letsTheUserChooseTheFormat() {
        routes.on(HEAT_RELEASES_PATH, json("[$heat4k]"), json("[]"))
        routes.on(LIBRARY_ADD_PATH, errorJson(422, "release_not_for_title", "That release isn't one of this title's."))
        val vm = openFromSearch("heat")
        vm.openSheet()
        val release = (vm.addSheet!!.releases as ReleaseList.Loaded).releases.single()
        vm.editAddSheet { it.choosing(ReleaseChoice.Picked(release)) }

        vm.save()
        eventually { vm.addSheet?.releases == null }

        val sheet = vm.addSheet!!
        assertNull("no release card", sheet.choice)
        assertFalse(sheet.showsReleaseList)
        assertEquals("That release has moved to another title. Choose the format yourself.", sheet.releaseNotice)
    }

    // MARK: A scan's add (CLI-62, as iOS CLI-27)

    /** Opens Heat as the barcode sheet does after a scan of [scan]. */
    private fun openScanned(scan: BarcodeScan): SearchItemDetailViewModel {
        openFromSearch("heat")
        stores.search.showScanned(checkNotNull(stores.search.item("heat")), scan)
        return viewModel("heat", FlykSource.SEARCH_BARCODE)
    }

    @Test
    fun aScansAdd_sendsTheBarcode_andTheReleasesFormatsReadOnly() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openScanned(BarcodeScan(SCAN_UPC, MediaFormat.BLURAY, listOf(MediaFormat.DIGITAL)))

        vm.openSheet()

        val sheet = vm.addSheet!!
        assertTrue("no release list on a scan's add", routes.requestsTo(HEAT_RELEASES_PATH).isEmpty())
        assertFalse(sheet.showsReleaseList)
        assertEquals(MediaFormat.BLURAY, sheet.releaseFormat)
        assertEquals(listOf(MediaFormat.DIGITAL), sheet.releaseAlsoIncludes)
        assertEquals("From this disc’s barcode.", sheet.releaseFormatSource)
        assertTrue(sheet.canSave)
        vm.save()
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"BLURAY","condition":"UNKNOWN","selectAllSeasons":false,"upc":"$SCAN_UPC"}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    @Test
    fun aTitleOpenedAnyOtherWay_hasNoScan() {
        openFromSearch("heat")
        stores.search.showScanned(checkNotNull(stores.search.item("heat")), BarcodeScan(SCAN_UPC, MediaFormat.BLURAY))
        assertNull(viewModel("heat", FlykSource.SEARCH_RESULTS).scan)
    }

    @Test
    fun aScanOfAReleaseNobodyNamed_addsNotSurePlainly() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openScanned(BarcodeScan(SCAN_UPC, MediaFormat.UNKNOWN))
        vm.openSheet()
        assertNull(vm.addSheet!!.releaseFormat)

        vm.editAddSheet { it.withFormat(MediaFormat.UNKNOWN) }
        assertFalse(vm.addSheet!!.namesReleaseFormat)
        vm.save()

        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"UNKNOWN","condition":"UNKNOWN","selectAllSeasons":false,"upc":"$SCAN_UPC","alsoIncludes":[]}""",
            routes.bodyOf(LIBRARY_ADD_PATH),
        )
    }

    /** DEC-45 (7): naming the format of a release nobody had named takes photos of the case's front and back. */
    @Test
    fun namingAScannedReleasesFormat_sendsPhotosOfTheCase() {
        routes.on(LIBRARY_ADD_PATH, json(heatChangedJson()))
        val vm = openScanned(BarcodeScan(SCAN_UPC, MediaFormat.UNKNOWN))
        vm.openSheet()
        vm.editAddSheet { it.withFormat(MediaFormat.DVD).copy(case = CaseAnswer().answering(true).toggling(MediaFormat.UHD_4K)) }

        assertTrue(vm.addSheet!!.namesReleaseFormat)
        assertEquals(SaveHint("Add both photos to continue, or choose Not sure."), vm.addSheet!!.saveHint(photosReady = false))
        vm.save()
        assertTrue("Save waits for the photos", routes.requestsTo(LIBRARY_ADD_PATH).isEmpty())

        runBlocking {
            vm.attachPhoto(DiscPhotoKind.FRONT, "content://front")?.join()
            vm.attachPhoto(DiscPhotoKind.BACK, "content://back")?.join()
        }
        assertNull(vm.addSheet!!.saveHint(photosReady = vm.photos.fillIn != null))
        vm.save()

        val parts = partsOf(routes.requestsTo(LIBRARY_ADD_PATH).single())
        assertEquals(listOf("add", "front", "back"), parts.keys.toList())
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"DVD","condition":"UNKNOWN","selectAllSeasons":false,"upc":"$SCAN_UPC","alsoIncludes":["FOUR_K_ULTRA_HD"]}""",
            parts.getValue("add").text,
        )
        assertEquals("jpeg:content://front", parts.getValue("front").text)
        assertEquals("jpeg:content://back", parts.getValue("back").text)
        assertNull(vm.addSheet)
        assertTrue("the photos are forgotten with the sheet", vm.photos.photos.isEmpty())
    }

    @Test
    fun aScannedReleaseWithNoFormatAfterAll_opensThePicker_onTheScansCase() {
        routes.on(LIBRARY_ADD_PATH, errorJson(400, "photo_required", "Nobody has named this disc's format yet."))
        val vm = openScanned(BarcodeScan(SCAN_UPC, MediaFormat.DVD, listOf(MediaFormat.DIGITAL)))
        vm.openSheet()

        vm.save()

        val sheet = vm.addSheet!!
        assertEquals(
            "Nobody has named this disc’s format yet. Add photos of the case’s front and back to name it, or choose Not sure.",
            sheet.errorMessage,
        )
        assertTrue(sheet.releaseFormatOpen)
        assertNull(sheet.releaseFormat)
        assertEquals(MediaFormat.DVD, sheet.format)
        assertEquals(CaseAnswer(hasMore = true, picked = setOf(MediaFormat.DIGITAL)), sheet.case)
        assertTrue(sheet.namesReleaseFormat)
    }

    /** Agreed with iOS CLI-33 (g): a barcode gone from the catalog opens the disc form, over this title. */
    @Test
    fun aScannedBarcodeThatsGone_closesTheSheet_forTheDiscForm_andTheFormsMatchReopensTheAdd() {
        routes.on(LIBRARY_ADD_PATH, errorJson(422, "barcode_not_on_file", "That barcode isn't on file."))
        val vm = openScanned(BarcodeScan(SCAN_UPC, MediaFormat.BLURAY))
        vm.openSheet()

        vm.save()

        assertNull(vm.addSheet)
        assertEquals(SCAN_UPC, vm.discFormFor)
        vm.discFormOpened()
        assertNull(vm.discFormFor)

        vm.addScanned(BarcodeScan(SCAN_UPC, MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY)))
        assertEquals(BarcodeScan(SCAN_UPC, MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY)), vm.addSheet?.scan)
        assertEquals(MediaFormat.UHD_4K, vm.addSheet?.releaseFormat)
    }

    @Test
    fun seasonRuns_rangeEveryRunOfTwoOrMore() {
        assertEquals("Season 3", seasonRunsText(listOf(3)))
        assertEquals("Seasons 1–2", seasonRunsText(listOf(2, 1)))
        assertEquals("Seasons 1–3, 5", seasonRunsText(listOf(5, 1, 2, 3)))
        assertEquals("Seasons 1, 3, 5–7", seasonRunsText(listOf(1, 3, 5, 6, 7)))
    }
}
