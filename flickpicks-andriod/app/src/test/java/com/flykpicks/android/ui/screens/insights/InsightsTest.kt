package com.flykpicks.android.ui.screens.insights

import com.flykpicks.android.model.profile.FranchiseProgress
import com.flykpicks.android.model.profile.InsightsPending
import com.flykpicks.android.model.profile.MissingTitle
import com.flykpicks.android.model.profile.ThemeTitle
import com.flykpicks.android.service.AccountInsightsService
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.screens.library.formatUsd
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

private const val INSIGHTS_PATH = "v1/users/me/collection/insights"
private const val TAGS_PATH = "v1/editions/tags"

/*
 * EP-088 bodies: the backend's own records serialized by its Jackson mapper (Jackson 2 defaults,
 * DEC-27), so nulls are written out. They cover every list, a franchise still being fetched, a
 * rule theme, a finished label line, and UNKNOWN format and condition tokens the app has no case for.
 */
private const val FULL_INSIGHTS = """{"titles":7,"movies":6,"series":1,"items":9,"value":{"appraisedItems":2,"total":41.50},"formats":[{"format":"BLURAY","items":5},{"format":"DVD","items":3},{"format":"UNKNOWN","items":1}],"editions":[{"edition":"STEELBOOK","items":2},{"edition":"DIRECTORS_CUT","items":1}],"labels":[{"labelId":"lbl-criterion","label":"The Criterion Collection","items":3},{"labelId":null,"label":"Arrow Video","items":1}],"genres":[{"genre":"Science Fiction","titles":4},{"genre":"Horror","titles":2}],"decades":[{"decade":1980,"titles":2},{"decade":1990,"titles":3},{"decade":2010,"titles":2}],"franchises":[{"id":2344,"name":"The Matrix Collection","owned":2,"total":4,"complete":false,"ownedTitles":["fp-matrix","fp-reloaded"],"missing":[{"tmdbId":605,"flyksId":"fp-revolutions","title":"The Matrix Revolutions","releaseDate":"2003-11-05"},{"tmdbId":624860,"flyksId":null,"title":"The Matrix Resurrections","releaseDate":"2021-12-16"}]},{"id":1575,"name":null,"owned":1,"total":null,"complete":false,"ownedTitles":["fp-alien"],"missing":[]}],"themes":[{"themeId":"th-disney","name":"Core Disney animated films","description":"The Walt Disney Animation Studios canon","owned":2,"total":60,"complete":false,"ownedTitles":["fp-lionking","fp-aladdin"],"missing":[{"tmdbId":408,"mediaType":"movie","flyksId":"fp-snowwhite","title":"Snow White and the Seven Dwarfs","number":"1"},{"tmdbId":10895,"mediaType":"movie","flyksId":null,"title":"Pinocchio","number":"2"}]},{"themeId":"th-horror","name":"Classic horror","description":null,"owned":3,"total":null,"complete":false,"ownedTitles":["fp-alien","fp-thing","fp-halloween"],"missing":[]}],"labelLines":[{"themeId":"th-cc","name":"The Criterion Collection","description":null,"owned":3,"total":3,"complete":true,"ownedTitles":["fp-a","fp-b","fp-c"],"missing":[]}],"studios":[{"id":1,"name":"Lucasfilm Ltd.","titles":2},{"id":33,"name":null,"titles":2}],"directors":[{"name":"John Carpenter","titles":2}],"mostValuable":[{"flyksId":"fp-thing","title":"The Thing","posterUrl":"https://cdn.example/posters/thing.jpg","format":"BLURAY","condition":"LIKE_NEW","value":29.99},{"flyksId":"fp-alien","title":"Alien","posterUrl":null,"format":"UNKNOWN","condition":"UNKNOWN","value":11.51}],"pending":{"titles":1,"franchises":1}}"""

private const val EMPTY_INSIGHTS = """{"titles":0,"movies":0,"series":0,"items":0,"value":{"appraisedItems":0,"total":null},"formats":[],"editions":[],"labels":[],"genres":[],"decades":[],"franchises":[],"themes":[],"labelLines":[],"studios":[],"directors":[],"mostValuable":[],"pending":{"titles":0,"franchises":0}}"""

/** Collection Insights against EP-088's shape (CLI-38), and the Seller Dashboard against the backend's. */
@OptIn(ExperimentalCoroutinesApi::class)
class InsightsTest {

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

    private fun viewModel(): CollectionInsightsViewModel {
        val editions = EditionService(net.api())
        return CollectionInsightsViewModel(AccountInsightsService(net.api()), EditionTagStore(editions))
    }

    // MARK: Collection insights (CLI-38): EP-088's shape, from the server

    @Test
    fun theScreen_readsTheServersBody() {
        routes.on(INSIGHTS_PATH, json(FULL_INSIGHTS))
        routes.on(TAGS_PATH, json("""[{"tag":"STEELBOOK","label":"Steelbook","group":"PACKAGING","keywords":["steelbook"]}]"""))

        val vm = viewModel()
        eventually { !vm.isLoading && vm.editionLabels.isNotEmpty() }
        val insights = checkNotNull(vm.insights)

        assertNull(vm.errorMessage)
        assertEquals(listOf(7, 6, 1, 9), listOf(insights.titles, insights.movies, insights.series, insights.items))
        assertEquals(41.5, checkNotNull(insights.value.total), 0.0)
        assertEquals(listOf("BLURAY", "DVD", "UNKNOWN"), insights.formats.map { it.format })
        assertEquals(listOf("lbl-criterion", null), insights.labels.map { it.labelId })
        assertEquals(listOf(1980, 1990, 2010), insights.decades.map { it.decade })
        assertEquals(1, insights.pending.franchises)

        val matrix = insights.franchises[0]
        assertEquals(4, matrix.total)
        assertEquals(listOf("fp-revolutions", null), matrix.missing.map { it.flyksId })
        assertNull(insights.franchises[1].name)
        assertNull(insights.franchises[1].total)

        val disney = insights.themes[0]
        assertEquals(60, disney.total)
        assertEquals(listOf("1", "2"), disney.missing.map { it.number })
        assertNull(insights.themes[1].total)
        assertTrue(insights.labelLines.single().complete)
        assertNull(insights.studios[1].name)
        assertEquals(listOf("LIKE_NEW", "UNKNOWN"), insights.mostValuable.map { it.condition })
        assertEquals("Steelbook", vm.editionLabels["STEELBOOK"])
    }

    @Test
    fun anEmptyLibrary_hasNoValue_andNoThemes() {
        routes.on(INSIGHTS_PATH, json(EMPTY_INSIGHTS))

        val vm = viewModel()
        eventually { !vm.isLoading }
        val insights = checkNotNull(vm.insights)

        assertEquals(0, insights.titles)
        assertNull(insights.value.total)
        assertTrue(insights.themes.isEmpty() && insights.labelLines.isEmpty())
    }

    /** A server without Phase 2 (2026-12-21) sends neither theme list; the rest still shows. */
    @Test
    fun listsLeftOut_readAsEmpty() {
        routes.on(INSIGHTS_PATH, json("""{"titles":1,"movies":1,"series":0,"items":1,"formats":[{"format":"DVD","items":1}]}"""))

        val vm = viewModel()
        eventually { !vm.isLoading }
        val insights = checkNotNull(vm.insights)

        assertEquals(1, insights.formats.size)
        assertTrue(insights.themes.isEmpty() && insights.franchises.isEmpty())
        assertNull(insights.value.total)
    }

    @Test
    fun aFailedLoad_saysWhy_andCanBeTriedAgain() {
        routes.on(INSIGHTS_PATH, status(500))
        val vm = viewModel()
        eventually { !vm.isLoading }
        assertEquals(SERVER_FAILURE, vm.errorMessage)
        assertNull(vm.insights)
        routes.on(INSIGHTS_PATH, json(EMPTY_INSIGHTS))

        runBlocking { vm.load().join() }

        assertNull(vm.errorMessage)
        assertEquals(0, vm.insights?.items)
    }

    @Test
    fun withoutTagLabels_editionsAreNamedFromTheTag() {
        routes.on(INSIGHTS_PATH, json(EMPTY_INSIGHTS))
        routes.on(TAGS_PATH, status(500))

        val vm = viewModel()
        eventually { !vm.isLoading && routes.requestsTo(TAGS_PATH).isNotEmpty() }

        assertTrue(vm.editionLabels.isEmpty())
        assertEquals("Directors cut", InsightsText.edition("DIRECTORS_CUT", vm.editionLabels))
    }

    @Test
    fun tokens_theAppHasNoCaseFor_areStillNamed() {
        assertEquals("Blu-Ray", InsightsText.format("BLURAY"))
        assertEquals("Not sure", InsightsText.format("UNKNOWN"))
        assertEquals("Laserdisc", InsightsText.format("LASERDISC"))
        assertEquals("Like New", InsightsText.condition("LIKE_NEW"))
        assertEquals("shown beside a format, which can be Not sure too", "Condition not sure", InsightsText.condition("UNKNOWN"))
        assertEquals("Director’s cut", InsightsText.edition("DIRECTORS_CUT", mapOf("DIRECTORS_CUT" to "Director’s cut")))
        assertEquals("Box set", InsightsText.edition("BOX_SET", emptyMap()))
        assertEquals("1980s", InsightsText.decade(1980))
    }

    @Test
    fun progress_readsAsAListOrARule() {
        assertEquals("2 of 60", InsightsText.progress(2, 60))
        assertEquals("All 3", InsightsText.progress(3, 3))
        assertEquals("38 titles", InsightsText.progress(38, null))
        assertEquals("1 title", InsightsText.progress(1, null))
        assertEquals("2 of 4", InsightsText.franchiseProgress(FranchiseProgress(1, "M", 2, 4, false)))
        assertEquals("1 owned · counting the rest", InsightsText.franchiseProgress(FranchiseProgress(2, null, 1, null, false)))
    }

    /** The server lists 20 missing titles at most; the rest are counted, not named. */
    @Test
    fun theMissingTitlesNotListed_areCounted() {
        assertEquals(38, InsightsText.unlistedMissing(owned = 2, total = 60, listed = 20))
        assertEquals(0, InsightsText.unlistedMissing(owned = 2, total = 4, listed = 2))
        assertEquals(0, InsightsText.unlistedMissing(owned = 3, total = null, listed = 0))
    }

    @Test
    fun missingTitleLines() {
        assertEquals("#1 · Snow White", InsightsText.themeTitle(ThemeTitle(408, "movie", "f", "Snow White", "1")))
        assertEquals("Heat", InsightsText.themeTitle(ThemeTitle(1, "movie", null, "Heat", null)))
        assertEquals("The Matrix Revolutions (2003)", InsightsText.franchiseTitle(MissingTitle(605, null, "The Matrix Revolutions", "2003-11-05")))
        assertEquals("Untold", InsightsText.franchiseTitle(MissingTitle(2, null, "Untold", "")))
        assertEquals("Untitled", InsightsText.franchiseTitle(MissingTitle(3, null, null, null)))
    }

    @Test
    fun pendingNote() {
        assertNull(InsightsText.pending(InsightsPending(0, 0)))
        assertTrue(checkNotNull(InsightsText.pending(InsightsPending(1, 0))).contains("1 title"))
        assertTrue(checkNotNull(InsightsText.pending(InsightsPending(0, 2))).contains("2 franchises"))
        assertTrue(checkNotNull(InsightsText.pending(InsightsPending(3, 1))).contains("3 titles and 1 franchise"))
    }

    @Test
    fun values_showCentsOnlyWhenThereAreSome() {
        assertEquals("$41.50", insightsUsd(41.5, Locale.US))
        assertEquals("$40", insightsUsd(40.0, Locale.US))
        assertEquals("$24.99", formatUsd(24.99, Locale.US))
    }

    // MARK: Seller dashboard

    @Test
    fun theDashboard_readsTheServersShape() {
        routes.on(
            "v1/users/me/seller/dashboard",
            json(
                """{"totalSales":34,"activeListings":12,"averageRating":4.7,"revenue":847.5,"revenuePeriod":"last_30_days",
                   "recentReviews":[{"id":"r1","buyerName":"FilmFan42","rating":5,"comment":"Fast shipping!","date":"2026-05-19"},
                                    {"id":"r2","buyerName":null,"rating":4,"comment":null,"date":null}]}""",
            ),
        )

        val vm = SellerDashboardViewModel(AccountInsightsService(net.api()))
        eventually { !vm.isLoading }
        val dashboard = checkNotNull(vm.dashboard)

        assertEquals(34, dashboard.totalSales)
        assertEquals("Revenue · 30 days", dashboard.revenueLabel)
        assertTrue(dashboard.hasRating)
        assertEquals(2, dashboard.recentReviews.size)
        assertNull(dashboard.recentReviews[1].date)
    }

    @Test
    fun anUnratedSeller_hasNoRating() {
        routes.on(
            "v1/users/me/seller/dashboard",
            json("""{"totalSales":0,"activeListings":0,"averageRating":0.0,"revenue":0.0,"revenuePeriod":"last_30_days","recentReviews":[]}"""),
        )

        val vm = SellerDashboardViewModel(AccountInsightsService(net.api()))
        eventually { !vm.isLoading }

        assertFalse(checkNotNull(vm.dashboard).hasRating)
    }

    @Test
    fun aFailedDashboard_saysWhy_andCanBeTriedAgain() {
        routes.on("v1/users/me/seller/dashboard", status(500))
        val vm = SellerDashboardViewModel(AccountInsightsService(net.api()))
        eventually { !vm.isLoading }
        assertEquals(SERVER_FAILURE, vm.errorMessage)
        routes.on(
            "v1/users/me/seller/dashboard",
            json("""{"totalSales":1,"activeListings":0,"averageRating":0.0,"revenue":0.0,"revenuePeriod":null}"""),
        )

        runBlocking { vm.load().join() }

        assertNull(vm.errorMessage)
        assertEquals("Revenue", vm.dashboard?.revenueLabel)
        assertTrue(checkNotNull(vm.dashboard).recentReviews.isEmpty())
    }
}
