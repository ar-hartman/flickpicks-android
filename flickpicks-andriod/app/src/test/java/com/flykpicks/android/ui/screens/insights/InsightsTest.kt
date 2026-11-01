package com.flykpicks.android.ui.screens.insights

import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.AccountInsightsService
import com.flykpicks.android.service.GenreService
import com.flykpicks.android.service.LibraryService
import com.flykpicks.android.store.GenreStore
import com.flykpicks.android.store.LibraryStore
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.eventually
import com.flykpicks.android.testing.heatJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.libraryPageJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.twinPeaksJson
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

/** Collection Insights worked out from the library, and the Seller Dashboard against the backend's shape. */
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

    private fun item(
        id: String,
        title: String = "Heat",
        titleId: String = title.lowercase(),
        genre: String = "Crime • Drama",
        format: MediaFormat = MediaFormat.BLURAY,
        condition: ItemCondition = ItemCondition.GOOD,
        value: Double = 10.0,
        appraised: Boolean = true,
    ) = LibraryItemImpl(
        id = id, titleId = titleId, title = title, mediaType = MediaType.FILM, year = 1995, genre = genre, posterUrl = null,
        season = null, ownedSeasons = null, format = format, condition = condition, appraisalValue = value,
        appraisalSource = if (appraised) "EBAY" else "DEFAULT", dateAdded = null, overview = "",
    )

    // MARK: Working out the insights

    @Test
    fun theTotal_countsOnlyRealAppraisals() {
        val insights = collectionInsights(listOf(item("a", value = 40.0), item("b", value = 12.5, appraised = false), item("c", value = 2.5)))

        assertEquals(3, insights.totalItems)
        assertEquals(2, insights.appraisedItems)
        assertEquals(42.5, checkNotNull(insights.totalValue), 0.0)
    }

    @Test
    fun withNoAppraisals_thereIsNoTotal_andNothingMostValuable() {
        val insights = collectionInsights(listOf(item("a", appraised = false)))

        assertNull(insights.totalValue)
        assertTrue(insights.mostValuable.isEmpty())
    }

    @Test
    fun formats_areCountedPerItem_mostFirst() {
        val insights = collectionInsights(
            listOf(item("a", format = MediaFormat.DVD), item("b", format = MediaFormat.BLURAY), item("c", format = MediaFormat.BLURAY), item("d", format = MediaFormat.VHS)),
        )

        assertEquals(listOf(MediaFormat.BLURAY to 2, MediaFormat.DVD to 1, MediaFormat.VHS to 1), insights.formats)
    }

    @Test
    fun genres_goByEachTitlesFirstGenre_asTheLibraryRowsDo_atMostEight() {
        val items = listOf(
            item("a", genre = "Crime • Drama"), item("b", genre = "Crime"), item("c", genre = "Drama • Crime"), item("d", genre = "—"),
        ) + (1..9).map { item("g$it", genre = "Genre $it") }

        val genres = collectionInsights(items).genres

        assertEquals("Crime" to 2, genres[0])
        assertEquals("Drama" to 1, genres[1])
        assertEquals(CollectionInsights.GENRE_LIMIT, genres.size)
        assertEquals(
            listOf("Unknown" to 1),
            collectionInsights(listOf(item("d", genre = "—"))).genres,
        )
    }

    @Test
    fun mostValuable_isOneRowPerCopy_highestFirst_atMostFive() {
        val items = listOf(
            item("akira-1", title = "Akira", value = 185.0), item("akira-2", title = "Akira", value = 185.0),
            item("br", title = "Blade Runner", value = 120.0), item("cheap", title = "Cheap", value = 1.0, appraised = false),
        ) + (1..5).map { item("x$it", title = "Title $it", value = it.toDouble()) }

        val valuable = collectionInsights(items).mostValuable

        assertEquals(listOf("Akira", "Blade Runner", "Title 5", "Title 4", "Title 3"), valuable.map { it.title })
    }

    @Test
    fun estimates_showWholeDollars() {
        assertEquals("$2,340", formatUsd(2340.4, Locale.US, wholeDollars = true))
        assertEquals("$24.99", formatUsd(24.99, Locale.US))
    }

    // MARK: The insights screen

    @Test
    fun theScreen_loadsTheLibrary_whenNothingHasYet_andFollowsIt() {
        val library = LibraryStore(LibraryService(net.api(), net.genres), GenreStore(GenreService(net.api(), net.genres)), appScope)
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson(), twinPeaksJson())))

        val vm = CollectionInsightsViewModel(library)
        eventually { vm.libraryState.value.hasLoaded }

        val insights = vm.insights.value
        assertEquals(3, insights.totalItems)
        assertEquals(1, insights.appraisedItems)
        assertEquals(listOf(MediaFormat.BLURAY to 2, MediaFormat.DVD to 1), insights.formats)
        assertEquals("Heat", insights.mostValuable.single().title)
        assertEquals("heat", insights.mostValuable.single().titleId)
    }

    @Test
    fun theScreen_doesntLoadAgain_whenTheLibraryHasLoaded() {
        val library = LibraryStore(LibraryService(net.api(), net.genres), GenreStore(GenreService(net.api(), net.genres)), appScope)
        routes.on(LIBRARY_PATH, json(libraryPageJson(heatJson())))
        runBlocking { library.load() }

        CollectionInsightsViewModel(library)

        assertEquals(1, routes.requestsTo(LIBRARY_PATH).size)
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
        assertEquals("Request failed.", vm.errorMessage)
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
