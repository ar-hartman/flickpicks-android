package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.unit.IntSize
import com.flykpicks.android.model.MediaItemImpl
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.RowImpression
import com.flykpicks.android.store.RecommendationSection
import com.flykpicks.android.store.RecommendationSectionState
import com.flykpicks.android.store.RecommendationsState
import com.flykpicks.android.testing.FIXED_NOW
import com.flykpicks.android.testing.TestClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Row-views from what the Discover feed shows, and how "shown" is measured. */
class RowImpressionsTest {

    private val clock = TestClock()
    private val recorded = mutableListOf<RowImpression>()
    private val tracker = RowImpressionTracker(clock) { recorded += it }

    private val popular = "recommendation.popularMovies"
    private val topRated = "recommendation.topRatedTV"
    private val titles = listOf("m1", "m2", "m3", "m4")

    private fun advance(ms: Long) = clock.advance(Duration.ofMillis(ms))

    // MARK: Tracker

    @Test
    fun aRowLeavingTheScreen_isOneViewWithItsDwellAndFurthestTitle() {
        tracker.observe(mapOf(popular to RowSighting(titles, 1)))
        advance(1_200)
        tracker.observe(mapOf(popular to RowSighting(titles, 3)))
        advance(800)
        tracker.observe(mapOf(popular to RowSighting(titles, 2)))
        advance(500)

        tracker.observe(emptyMap())

        val view = recorded.single()
        assertEquals(popular, view.source)
        assertEquals("when it came into view", FIXED_NOW, view.seenAt)
        assertEquals(titles, view.itemIds)
        assertEquals("the furthest reached, not the last", 3, view.scrollDepth)
        assertEquals(2_500, view.dwellMs)
    }

    @Test
    fun aRowStillOnScreen_hasNotEnded() {
        tracker.observe(mapOf(popular to RowSighting(titles, 0)))
        advance(10_000)
        tracker.observe(mapOf(popular to RowSighting(titles, 0), topRated to RowSighting(listOf("t1"), 0)))

        assertTrue(recorded.isEmpty())
    }

    @Test
    fun rowsEndOnTheirOwn() {
        tracker.observe(mapOf(popular to RowSighting(titles, 0), topRated to RowSighting(listOf("t1"), 0)))
        advance(1_000)
        tracker.observe(mapOf(topRated to RowSighting(listOf("t1"), 0)))
        advance(1_000)
        tracker.endAll()

        assertEquals(listOf(popular, topRated), recorded.map { it.source })
        assertEquals(listOf(1_000L, 2_000L), recorded.map { it.dwellMs })
    }

    @Test
    fun comingBack_isANewView_withANewEventId() {
        tracker.observe(mapOf(popular to RowSighting(titles, 2)))
        tracker.endAll()
        advance(5_000)
        tracker.observe(mapOf(popular to RowSighting(titles, 0)))
        tracker.endAll()

        assertEquals(2, recorded.size)
        assertNotEquals(recorded[0].eventId, recorded[1].eventId)
        assertEquals(FIXED_NOW.plusSeconds(5), recorded[1].seenAt)
        assertEquals(0, recorded[1].scrollDepth)
    }

    @Test
    fun newTitlesInARow_endItsViewAndStartAnother() {
        tracker.observe(mapOf(popular to RowSighting(titles, 3)))
        advance(1_000)
        tracker.observe(mapOf(popular to RowSighting(listOf("n1", "n2"), 0)))
        advance(1_000)
        tracker.endAll()

        assertEquals(listOf(titles, listOf("n1", "n2")), recorded.map { it.itemIds })
        assertEquals(listOf(3, 0), recorded.map { it.scrollDepth })
    }

    @Test
    fun withNothingOpen_endingRecordsNothing() {
        tracker.endAll()
        assertTrue(recorded.isEmpty())
    }

    // MARK: Measuring

    @Test
    fun theShownFraction_isWhatLiesInTheViewport() {
        assertEquals(1f, shownFraction(offset = 0, size = 100, viewportStart = 0, viewportEnd = 500))
        assertEquals(0.4f, shownFraction(offset = 440, size = 100, viewportStart = 0, viewportEnd = 480))
        assertEquals(0.25f, shownFraction(offset = -75, size = 100, viewportStart = 0, viewportEnd = 500))
        // Content padding puts the viewport's start before the first item.
        assertEquals(1f, shownFraction(offset = -8, size = 100, viewportStart = -8, viewportEnd = 400))
        assertEquals(0f, shownFraction(offset = 600, size = 100, viewportStart = 0, viewportEnd = 500))
        assertEquals(0f, shownFraction(offset = 0, size = 0, viewportStart = 0, viewportEnd = 500))
    }

    private data class Item(override val index: Int, override val key: Any, override val offset: Int, override val size: Int) : LazyListItemInfo

    private class Layout(override val visibleItemsInfo: List<LazyListItemInfo>, override val viewportEndOffset: Int) : LazyListLayoutInfo {
        override val viewportStartOffset = 0
        override val totalItemsCount get() = visibleItemsInfo.size
        override val viewportSize get() = IntSize(viewportEndOffset, viewportEndOffset)
        override val orientation get() = Orientation.Vertical
        override val reverseLayout get() = false
        override val beforeContentPadding get() = 0
        override val afterContentPadding get() = 0
        override val mainAxisItemSpacing get() = 0
    }

    private fun titles(vararg ids: String) = ids.map {
        MediaItemImpl(
            id = it, flyksId = it, title = it, mediaType = MediaType.FILM, originalLanguage = "en", genre = "Drama",
            popularity = 0.0, releaseDate = "", voteAverage = 0.0, voteCount = 0, posterUrl = null, overview = "",
        )
    }

    @Test
    fun theRowsInView_areThoseHalfOnScreenWithTitles_eachWithItsFurthestPosterHalfShown() {
        val feed = Layout(
            listOf(
                Item(0, RecommendationSection.INVENTORY_MOVIES.name, offset = -200, size = 300), // a third shown
                Item(1, RecommendationSection.SEARCH_HISTORY_MOVIES.name, offset = 130, size = 300), // empty row
                Item(2, RecommendationSection.INVENTORY_TV.name, offset = 460, size = 300), // fully shown
                Item(3, RecommendationSection.SEARCH_HISTORY_TV.name, offset = 790, size = 300), // half shown
            ),
            viewportEndOffset = 940,
        )
        val posters = Layout(
            listOf(Item(0, "a", 0, 130), Item(1, "b", 154, 130), Item(2, "c", 308, 130)),
            viewportEndOffset = 360, // c is 52/130 shown
        )
        val state = RecommendationsState(
            mapOf(
                RecommendationSection.INVENTORY_MOVIES to RecommendationSectionState(items = titles("x")),
                RecommendationSection.INVENTORY_TV to RecommendationSectionState(items = titles("a", "b", "c")),
                RecommendationSection.SEARCH_HISTORY_TV to RecommendationSectionState(items = titles("d")),
            ),
        )

        val inView = rowsInView(feed, { posters }, state)

        assertEquals(
            mapOf(
                RecommendationSection.INVENTORY_TV.source to RowSighting(listOf("a", "b", "c"), 1),
                RecommendationSection.SEARCH_HISTORY_TV.source to RowSighting(listOf("d"), 1),
            ),
            inView,
        )
    }

    @Test
    fun aRowWhosePostersAreNotLaidOut_isNotYetInView() {
        val feed = Layout(listOf(Item(0, RecommendationSection.POPULAR_TV.name, 0, 300)), viewportEndOffset = 900)
        val state = RecommendationsState(mapOf(RecommendationSection.POPULAR_TV to RecommendationSectionState(items = titles("p"))))

        assertEquals(emptyMap<String, RowSighting>(), rowsInView(feed, { null }, state))
    }
}
