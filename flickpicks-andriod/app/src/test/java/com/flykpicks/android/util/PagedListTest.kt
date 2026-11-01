package com.flykpicks.android.util

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.model.PaginatedResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared paging (blueprint Appendix B), against a fetch the test answers by hand. */
class PagedListTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /** Each request, in order, waiting for the test to answer it. */
    private val requests = mutableListOf<Pair<Int, CompletableDeferred<PaginatedResponse<String>>>>()

    private val list = PagedList(scope, key = { it }) { page ->
        CompletableDeferred<PaginatedResponse<String>>().also { requests += page to it }.await()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun answer(index: Int, vararg items: String, totalPages: Int) {
        val (page, request) = requests[index]
        request.complete(PaginatedResponse(items.toList(), page, totalPages, totalItems = items.size))
    }

    private fun fail(index: Int) {
        requests[index].second.completeExceptionally(ApiError.NetworkUnavailable)
    }

    private val state get() = list.state

    @Test
    fun theFirstPage_showsItsItems_andWhetherMoreRemain() {
        list.reset()
        assertTrue(state.isLoading)
        assertFalse(state.hasLoaded)

        answer(0, "a", "b", totalPages = 2)

        assertEquals(listOf("a", "b"), state.items)
        assertEquals(1, requests[0].first)
        assertFalse(state.isLoading)
        assertTrue(state.hasMore)
    }

    @Test
    fun loadingMore_appendsTheNextPage_untilTheLast() {
        list.reset()
        answer(0, "a", totalPages = 2)

        list.loadMore()
        assertTrue(state.isLoadingMore)
        assertEquals(2, requests[1].first)
        answer(1, "b", totalPages = 2)

        assertEquals(listOf("a", "b"), state.items)
        assertFalse(state.hasMore)
        assertNull(list.loadMore())
        assertEquals(2, requests.size)
    }

    @Test
    fun loadingMore_waitsForTheFirstPage_andRunsOnceAtATime() {
        list.reset()
        assertNull(list.loadMore())
        answer(0, "a", totalPages = 3)

        list.loadMore()
        assertNull(list.loadMore())

        assertEquals(listOf(1, 2), requests.map { it.first })
    }

    @Test
    fun anItemRepeatedOnTheNextPage_showsOnce() {
        list.reset()
        answer(0, "a", "b", totalPages = 2)
        list.loadMore()
        answer(1, "b", "c", totalPages = 2)

        assertEquals(listOf("a", "b", "c"), state.items)
    }

    @Test
    fun anEmptyList_hasLoaded_withNothingMore() {
        list.reset()
        answer(0, totalPages = 0)

        assertTrue(state.hasLoaded)
        assertTrue(state.items.isEmpty())
        assertFalse(state.hasMore)
    }

    @Test
    fun startingOver_dropsAnAnswerStillOnItsWay() {
        list.reset()
        list.reset()

        answer(1, "new", totalPages = 1)
        answer(0, "old", totalPages = 1)

        assertEquals(listOf("new"), state.items)
    }

    @Test
    fun refreshing_dropsAPageThatWasLoading_andReplacesTheList() {
        list.reset()
        answer(0, "a", totalPages = 2)
        list.loadMore()

        list.refresh()
        assertTrue(state.isRefreshing)
        assertFalse(state.isLoadingMore)
        answer(2, "a2", totalPages = 1)
        answer(1, "b", totalPages = 2)

        assertEquals(listOf("a2"), state.items)
        assertEquals(1, state.page)
        assertFalse(state.isRefreshing)
    }

    @Test
    fun aFailedFirstPage_saysWhy_andTryingAgainLoadsIt() {
        list.reset()
        fail(0)

        assertEquals(ApiError.NetworkUnavailable.userMessage, state.error)
        assertFalse(state.isLoading)

        list.refresh()
        assertNull(state.error)
        answer(1, "a", totalPages = 1)
        assertEquals(listOf("a"), state.items)
    }

    @Test
    fun aFailedRefresh_keepsWhatsShowing() {
        list.reset()
        answer(0, "a", totalPages = 1)

        list.refresh()
        fail(1)

        assertEquals(listOf("a"), state.items)
        assertEquals(ApiError.NetworkUnavailable.userMessage, state.error)
        assertTrue(state.hasLoaded)
    }

    @Test
    fun aFailedNextPage_keepsTheList_andCanBeTriedAgain() {
        list.reset()
        answer(0, "a", totalPages = 2)
        list.loadMore()
        fail(1)

        assertEquals(listOf("a"), state.items)
        assertEquals(ApiError.NetworkUnavailable.userMessage, state.loadMoreError)
        assertTrue(state.hasMore)

        list.loadMore()
        assertNull(state.loadMoreError)
        answer(2, "b", totalPages = 2)
        assertEquals(listOf("a", "b"), state.items)
        assertEquals(listOf(1, 2, 2), requests.map { it.first })
    }
}
