package com.flykpicks.android.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.SeasonSummaryDTO
import com.flykpicks.android.model.TitleRelease
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.store.RecommendationSection
import com.flykpicks.android.store.RecommendationSectionState
import com.flykpicks.android.store.RecommendationsState
import com.flykpicks.android.store.SearchResults
import com.flykpicks.android.ui.components.AddSheetActions
import com.flykpicks.android.ui.components.AddToLibraryContent
import com.flykpicks.android.ui.components.AddToLibraryState
import com.flykpicks.android.ui.components.ReleaseChoice
import com.flykpicks.android.ui.components.ReleaseList
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Discover screens' layouts and wiring, over fixed state. Their logic is covered by the JVM tests. */
class SearchScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private fun title(id: String, title: String, genre: String, tv: Boolean = false) = MediaItemImpl(
        id = id, flyksId = id, title = title, mediaType = if (tv) MediaType.TV else MediaType.FILM, originalLanguage = "en",
        genre = genre, popularity = 0.0, releaseDate = "1995-12-15", voteAverage = 7.0, voteCount = 10, posterUrl = null,
        overview = "A crew of thieves.",
    )

    private val heat = title("heat", "Heat", "Crime • Drama")
    private val ronin = title("ronin", "Ronin", "Thriller")
    private val peaks = title("peaks", "Twin Peaks", "Mystery", tv = true)

    // MARK: Discover

    private var query by mutableStateOf("")
    private var searches = 0
    private var scans = 0
    private var covered by mutableStateOf(false)
    private var searched by mutableStateOf(false)
    private var inView: Map<String, RowSighting>? = null
    private var opened: Pair<String, String>? = null
    private var retried: RecommendationSection? = null

    private fun showDiscover(
        hasSearched: Boolean = false,
        results: SearchResults = SearchResults(),
        recommendations: RecommendationsState = RecommendationsState(),
    ) {
        compose.setContent {
            FlykPicksTheme {
                SearchContent(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { searches++ },
                    onScanBarcode = { scans++ },
                    hasSearched = hasSearched || searched,
                    results = results,
                    recommendations = recommendations,
                    isRefreshing = false,
                    onRefresh = {},
                    onRetrySection = { retried = it },
                    onOpenTitle = { item, source -> opened = item.flyksId to source },
                    rowsCovered = covered,
                    onRowsInView = { inView = it },
                )
            }
        }
    }

    @Test
    fun beforeASearch_everyRowIsListed_andATitleOpensWithItsRowsSource() {
        showDiscover(
            recommendations = RecommendationsState(
                RecommendationSection.entries.associateWith { RecommendationSectionState() } +
                    (RecommendationSection.TOP_RATED_TV to RecommendationSectionState(items = listOf(peaks))),
            ),
        )

        // The rows' own lists scroll sideways; this is the one that scrolls down.
        val feed = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        for (section in RecommendationSection.entries) {
            feed.performScrollToNode(hasText(section.displayTitle.uppercase()))
            compose.onNodeWithText(section.displayTitle.uppercase()).assertIsDisplayed()
        }
        compose.onNodeWithText("Twin Peaks").performClick()

        assertEquals("peaks" to "recommendation.topRatedTV", opened)
    }

    // MARK: Impressions

    private val manyTitles = (0 until 12).map { title("t$it", "Title $it", "Drama") }

    private fun showRowsWithTitles() {
        showDiscover(
            recommendations = RecommendationsState(
                RecommendationSection.entries.associateWith { RecommendationSectionState() } +
                    (RecommendationSection.INVENTORY_MOVIES to RecommendationSectionState(items = manyTitles)) +
                    (RecommendationSection.TOP_RATED_TV to RecommendationSectionState(items = listOf(peaks))),
            ),
        )
    }

    @Test
    fun theRowsOnScreenWithTitles_areReported_withTheFurthestPosterShown() {
        showRowsWithTitles()

        compose.waitUntil { inView?.isNotEmpty() == true }
        // The first row is on screen; the top-rated TV row is near the bottom of the feed.
        val first = checkNotNull(inView?.get("recommendation.inventoryMovies"))
        assertEquals(manyTitles.map { it.flyksId }, first.itemIds)
        assertTrue("some, not all, posters fit on screen: ${first.furthestIndex}", first.furthestIndex in 0 until 11)
        assertNull(inView?.get("recommendation.topRatedTV"))
        // A row with nothing in it isn't a row-view.
        assertNull(inView?.get("recommendation.searchHistoryMovies"))

        val before = first.furthestIndex
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and hasAnyDescendant(hasText("Title 0")))
            .performScrollToIndex(11)
        compose.waitUntil { (inView?.get("recommendation.inventoryMovies")?.furthestIndex ?: 0) > before }
        assertEquals(11, inView?.get("recommendation.inventoryMovies")?.furthestIndex)
    }

    @Test
    fun coveringTheRows_orLeavingThem_reportsNone() {
        showRowsWithTitles()
        compose.waitUntil { inView?.isNotEmpty() == true }

        compose.runOnIdle { covered = true }
        compose.waitUntil { inView?.isEmpty() == true }

        compose.runOnIdle { covered = false }
        compose.waitUntil { inView?.isNotEmpty() == true }
        // Searching replaces the rows with results.
        compose.runOnIdle { searched = true }
        compose.waitUntil { inView?.isEmpty() == true }
    }

    @Test
    fun typingAndSubmitting_searches_fromTheKeyboardOrTheArrow() {
        showDiscover()

        compose.onNode(hasSetTextAction()).performTextInput("heat")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithContentDescription("Search").performClick()

        assertEquals("heat", query)
        assertEquals(2, searches)
    }

    @Test
    fun theBarcodeButton_opensTheScanner_besideTheField() {
        showDiscover()

        compose.onNodeWithContentDescription("Scan a barcode").assertIsDisplayed().performClick()

        assertEquals(1, scans)
        assertEquals(0, searches)
    }

    @Test
    fun results_showByGenre_andOpenAsSearchResults() {
        showDiscover(hasSearched = true, results = SearchResults("heat", listOf(ronin, heat)))

        compose.onNodeWithText("CRIME").assertIsDisplayed()
        compose.onNodeWithText("THRILLER").assertIsDisplayed()
        compose.onNodeWithText("BECAUSE YOU OWN IT · MOVIES").assertDoesNotExist()
        compose.onNodeWithText("Heat").performClick()

        assertEquals("heat" to "search.results", opened)
    }

    @Test
    fun whileSearching_aSpinnerSaysSo() {
        showDiscover(hasSearched = true, results = SearchResults("heat", isLoading = true))

        compose.onNodeWithText("Searching…").assertIsDisplayed()
    }

    @Test
    fun noResults_andAFailure_areToldApart() {
        var results by mutableStateOf(SearchResults("zzz"))
        compose.setContent {
            FlykPicksTheme {
                SearchContent(
                    query = "zzz", onQueryChange = {}, onSearch = { searches++ }, onScanBarcode = {}, hasSearched = true, results = results,
                    recommendations = RecommendationsState(), isRefreshing = false, onRefresh = {}, onRetrySection = {},
                    onOpenTitle = { _, _ -> },
                    rowsCovered = false, onRowsInView = {},
                )
            }
        }

        compose.onNodeWithText("No results found").assertIsDisplayed()

        compose.runOnIdle { results = SearchResults("zzz", errorMessage = "No internet connection. Check your connection and try again.") }
        compose.onNodeWithText("No internet connection. Check your connection and try again.").assertIsDisplayed()
        compose.onNodeWithText("No results found").assertDoesNotExist()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(1, searches)
    }

    // MARK: A row

    private fun showRow(state: RecommendationSectionState) {
        compose.setContent {
            FlykPicksTheme {
                RecommendationRow(RecommendationSection.INVENTORY_TV, state, onRetry = { retried = RecommendationSection.INVENTORY_TV }, onItemClick = {})
            }
        }
    }

    @Test
    fun aRowWaitingForItsFirstAnswer_saysLoading() {
        showRow(RecommendationSectionState(isLoading = true))

        compose.onNodeWithText("Loading…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Loading").assertIsDisplayed()
        compose.onNodeWithText("See All").assertDoesNotExist()
    }

    @Test
    fun aRowThatFailed_offersRetry() {
        showRow(RecommendationSectionState(errorMessage = "Offline"))

        compose.onNodeWithText("Couldn't load this section.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()

        assertEquals(RecommendationSection.INVENTORY_TV, retried)
    }

    @Test
    fun anEmptyRow_saysSo_andARefreshingRowKeepsItsPosters() {
        var state by mutableStateOf(RecommendationSectionState())
        compose.setContent {
            FlykPicksTheme { RecommendationRow(RecommendationSection.INVENTORY_TV, state, onRetry = {}, onItemClick = {}) }
        }

        compose.onNodeWithText("Nothing to show yet.").assertIsDisplayed()
        compose.onNodeWithText("0 titles").assertIsDisplayed()

        compose.runOnIdle { state = RecommendationSectionState(items = listOf(peaks), isLoading = true) }
        compose.onNodeWithText("Twin Peaks").assertIsDisplayed()
        compose.onNodeWithText("1 title").assertIsDisplayed()
        compose.onNodeWithText("See All").assertIsDisplayed()
    }

    // MARK: Detail

    @Test
    fun theDetail_showsTheTitle_saysWhenItsOwned_andOffersToAddIt() {
        var adds = 0
        var inLibrary by mutableStateOf(false)
        compose.setContent {
            FlykPicksTheme {
                SearchItemDetailContent(heat, inLibrary, loadError = null, onBack = {}, onRetry = {}, onAdd = { adds++ })
            }
        }

        compose.onNodeWithText("Heat").assertIsDisplayed()
        compose.onNodeWithText("1995-12-15 • Crime • Drama").assertIsDisplayed()
        compose.onNodeWithText("Film").assertIsDisplayed()
        compose.onNodeWithText("In Your Library").assertDoesNotExist()

        compose.runOnIdle { inLibrary = true }
        compose.onNodeWithText("In Your Library").assertIsDisplayed()
        compose.onNodeWithText("Add To Inventory").performScrollTo().performClick()
        assertEquals(1, adds)
    }

    @Test
    fun aRestoredDetail_thatCouldntLoad_offersTryAgain() {
        var retries = 0
        compose.setContent {
            FlykPicksTheme {
                SearchItemDetailContent(null, false, loadError = "No media item found.", onBack = {}, onRetry = { retries++ }, onAdd = {})
            }
        }

        compose.onNodeWithText("No media item found.").assertIsDisplayed()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(1, retries)
    }

    // MARK: Add sheet

    private val seasons = listOf(SeasonSummaryDTO(1, 8, null, null, 0.0), SeasonSummaryDTO(2, 22, null, null, 0.0))

    private var sheet by mutableStateOf(AddToLibraryState(isTV = true))

    private fun showSheet(onRetry: () -> Unit = {}, onSave: () -> Unit = {}) {
        compose.setContent {
            FlykPicksTheme {
                AddToLibraryContent(
                    title = "Twin Peaks", posterUrl = null, state = sheet, seasons = seasons, seasonsLoading = false,
                    actions = AddSheetActions(onEdit = { sheet = it(sheet) }, onRetryReleases = onRetry, onSave = onSave),
                )
            }
        }
    }

    @Test
    fun aWholeSeries_savesInOneFormatAndCondition() {
        var saves = 0
        showSheet { saves++ }

        // Nothing preselected (DEC-09): Save waits for a format.
        compose.onNodeWithText("Format").assertIsDisplayed()
        compose.onNodeWithText("Choose a format, or Not sure, to continue.").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Choose").performClick()
        compose.onNodeWithText("4K UHD").performClick()
        compose.onNodeWithText("Save").assertIsEnabled().performClick()

        assertEquals(MediaFormat.UHD_4K, sheet.format)
        assertEquals(1, saves)
    }

    @Test
    fun pickingSeasons_needsAConfirmation_thenEachSeasonGetsItsOwnCopy() {
        showSheet()

        // With "All Seasons" on, its switch is the only toggle in the sheet.
        compose.onNode(isToggleable()).assertIsOn().performClick()
        compose.onNodeWithText("Format").assertDoesNotExist()
        compose.onNodeWithText("Select at least one season to continue.").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.onNodeWithText("Season 1").performClick()
        compose.onNodeWithText("Confirm your season selection above to continue.").assertIsDisplayed()
        compose.onNodeWithText("Confirm 1 Season →").performClick()

        compose.onNodeWithText("1 Season Selected").assertIsDisplayed()
        compose.onNodeWithText("Choose each season’s format, or Not sure, to continue.").assertIsDisplayed()
        compose.onNodeWithText("Choose").performClick()
        compose.onNodeWithText("DVD").performClick()
        compose.onNodeWithText("Save").assertIsEnabled()

        assertEquals(setOf(1), sheet.selectedSeasons)
        assertEquals(MediaFormat.DVD, sheet.formatOf(1))
        assertEquals(ItemCondition.UNKNOWN, sheet.conditionOf(1))
        assertNull(sheet.errorMessage)
    }

    /** CLI-58: the condition starts on "Not sure", and the menu offers every grade with "Not sure" last. */
    @Test
    fun theCondition_startsOnNotSure_andEveryGradeCanBePicked() {
        sheet = AddToLibraryState(isTV = true, format = MediaFormat.DVD)
        showSheet()

        compose.onNodeWithText("Not sure").assertIsDisplayed().performClick()
        listOf("New", "Like New", "Very Good", "Good", "Acceptable").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Good").performClick()
        assertEquals(ItemCondition.GOOD, sheet.condition)

        compose.onNodeWithText("Good").performClick()
        compose.onNodeWithText("Not sure").performClick()
        assertEquals(ItemCondition.UNKNOWN, sheet.condition)
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    // MARK: A title add's releases (CLI-62, as iOS CLI-33)

    private val boxSet = TitleRelease("r1", "012345678905", MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY), null, listOf(1, 2, 3))

    @Test
    fun aTitleAdd_startsOnItsReleases_andAPickShowsItsFormatAndSeasonsReadOnly() {
        sheet = AddToLibraryState(isTV = true, releases = ReleaseList.Loaded(listOf(boxSet)))
        showSheet()

        compose.onNodeWithText("Which release do you have?").assertIsDisplayed()
        compose.onNodeWithText("Match the barcode on your case.").assertIsDisplayed()
        compose.onNodeWithText("None of these").assertIsDisplayed()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNodeWithText("Barcode 012345678905").performClick()

        assertEquals(ReleaseChoice.Picked(boxSet), sheet.choice)
        compose.onNodeWithText("RELEASE").assertIsDisplayed()
        // The release card, then the read-only rows under it.
        compose.onAllNodesWithText("4K UHD + Blu-Ray").assertCountEquals(2)
        compose.onAllNodesWithText("Seasons 1–3").assertCountEquals(2)
        compose.onAllNodesWithText("From the release you chose.").assertCountEquals(2)
        compose.onNodeWithText("Anything else in the case?").assertDoesNotExist()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled()

        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("Which release do you have?").assertIsDisplayed()
    }

    @Test
    fun noneOfThese_choosesTheFormat_asATitleAddDoes() {
        sheet = AddToLibraryState(isTV = false, releases = ReleaseList.Loaded(listOf(boxSet)))
        showSheet()

        compose.onNodeWithText("None of these").performClick()

        compose.onNodeWithText("RELEASE").assertIsDisplayed()
        compose.onNodeWithText("None of these").assertIsDisplayed()
        compose.onNodeWithText("Choose").assertIsDisplayed()
        compose.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun whileTheReleasesLoad_noneOfTheseWaits_andAFailedReadOffersTryAgain() {
        var retries = 0
        sheet = AddToLibraryState(isTV = false, releases = ReleaseList.Loading)
        showSheet(onRetry = { retries++ })

        compose.onNodeWithText("Looking for releases of this title…").assertIsDisplayed()
        compose.onNodeWithText("None of these").assertDoesNotExist()

        compose.runOnIdle { sheet = sheet.copy(releases = ReleaseList.Failed) }
        compose.onNodeWithText("Couldn’t load this title’s releases.").assertIsDisplayed()
        compose.onNodeWithText("None of these").assertIsDisplayed()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun aScansAdd_showsTheBarcode_andTheReleasesFormatReadOnly() {
        sheet = AddToLibraryState(isTV = false, scan = BarcodeScan("012569593466", MediaFormat.BLURAY, listOf(MediaFormat.DIGITAL)))
        showSheet()

        compose.onNodeWithText("Barcode 012569593466").assertIsDisplayed()
        compose.onNodeWithText("Blu-Ray + Digital").assertIsDisplayed()
        compose.onNodeWithText("From this disc’s barcode.").assertIsDisplayed()
        compose.onNodeWithText("RELEASE").assertDoesNotExist()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled()
    }
}
