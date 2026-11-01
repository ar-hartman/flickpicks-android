package com.flykpicks.android.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.PaginatedResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A paged list as far as it has loaded (blueprint Appendix B). Pages are 1-based, as the server's
 * are, so there are more while [page] < [totalPages] (the blueprint's `totalPages - 1` is for
 * 0-based pages). [page] is 0 until the first page answers.
 */
data class PaginatedListState<T>(
    val items: List<T> = emptyList(),
    val page: Int = 0,
    val totalPages: Int = 0,
    /** The first page is loading: with nothing showing, or over what's showing ([isRefreshing]). */
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** Why the first page failed. With items showing they stay, and this is shown above them. */
    val error: String? = null,
    /** Why the next page failed; the end of the list offers to try again. */
    val loadMoreError: String? = null,
) {
    val hasLoaded: Boolean get() = page > 0
    val hasMore: Boolean get() = hasLoaded && page < totalPages
    val isRefreshing: Boolean get() = isLoading && hasLoaded
}

/**
 * Loads a [PaginatedListState] a page at a time with [fetch], in [scope]. Starting over ([reset],
 * [refresh]) drops whatever is in flight, so a page asked for under an old filter can't land after
 * a new one. Items are kept unique by [key]: a page can repeat an item when the list changes
 * between requests, and a lazy list can't show one key twice.
 *
 * Each call returns its [Job] so tests can wait for it; the UI ignores it.
 */
class PagedList<T>(
    private val scope: CoroutineScope,
    private val key: (T) -> Any,
    private val fetch: suspend (page: Int) -> PaginatedResponse<T>,
) {
    var state by mutableStateOf(PaginatedListState<T>())
        private set

    private var job: Job? = null
    private var generation = 0

    /** Drops what's showing and loads the first page: opening, or a new filter. */
    fun reset(): Job {
        state = PaginatedListState(isLoading = true)
        return loadFirst()
    }

    /** Loads the first page again over what's showing: pull to refresh, Try Again. */
    fun refresh(): Job {
        state = state.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null)
        return loadFirst()
    }

    /** Loads the next page, unless a load is running, the first page hasn't answered, or none is left. */
    fun loadMore(): Job? {
        val current = state
        if (!current.hasMore || current.isLoading || current.isLoadingMore) return null
        val next = current.page + 1
        state = current.copy(isLoadingMore = true, loadMoreError = null)
        return start { generation ->
            val result = attempt { fetch(next) }
            if (generation != this.generation) return@start
            state = result.fold(
                onSuccess = { answer ->
                    state.copy(
                        items = (state.items + answer.items).distinctBy(key),
                        page = next,
                        totalPages = answer.totalPages,
                        isLoadingMore = false,
                    )
                },
                onFailure = { state.copy(isLoadingMore = false, loadMoreError = it.userFacingMessage) },
            )
        }
    }

    private fun loadFirst(): Job = start { generation ->
        val result = attempt { fetch(1) }
        if (generation != this.generation) return@start
        state = result.fold(
            onSuccess = { answer ->
                PaginatedListState(items = answer.items.distinctBy(key), page = 1, totalPages = answer.totalPages)
            },
            onFailure = { state.copy(isLoading = false, error = it.userFacingMessage) },
        )
    }

    private fun start(block: suspend (generation: Int) -> Unit): Job {
        job?.cancel()
        val generation = ++generation
        return scope.launch { block(generation) }.also { job = it }
    }

    private suspend fun <R> attempt(block: suspend () -> R): Result<R> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
}
