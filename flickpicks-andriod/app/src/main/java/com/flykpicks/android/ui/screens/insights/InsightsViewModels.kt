package com.flykpicks.android.ui.screens.insights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.service.AccountInsightsService
import com.flykpicks.android.store.LibraryState
import com.flykpicks.android.store.LibraryStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The seller's dashboard (blueprint §10.22, iOS `SellerDashboardView`): sales, listings, rating,
 * the last 30 days' revenue and the latest reviews.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class SellerDashboardViewModel @Inject constructor(private val service: AccountInsightsService) : ViewModel() {

    var dashboard by mutableStateOf<SellerDashboardDTO?>(null)
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Why the dashboard couldn't be shown. */
    var errorMessage by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = true
        errorMessage = null
        try {
            dashboard = service.fetchSellerDashboard()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.userFacingMessage
        }
        isLoading = false
    }
}

/**
 * Collection Insights (blueprint §10.23, iOS `CollectionInsightsView`), worked out from the
 * library rather than fetched: the backend has no insights endpoint, and iOS's fetch always fails
 * (ios-gaps.md G63). It follows the library, so an edit elsewhere shows here at once.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class CollectionInsightsViewModel @Inject constructor(private val library: LibraryStore) : ViewModel() {

    val libraryState: StateFlow<LibraryState> = library.state

    val insights: StateFlow<CollectionInsights> = library.state
        .map { collectionInsights(it.items) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, collectionInsights(library.state.value.items))

    init {
        // The Library tab loads it at sign-in; after process death this screen may come first.
        if (!library.state.value.hasLoaded) load()
    }

    fun load(): Job = viewModelScope.launch { library.load() }
}
