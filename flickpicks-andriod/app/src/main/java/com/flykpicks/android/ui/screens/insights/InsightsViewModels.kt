package com.flykpicks.android.ui.screens.insights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.CollectionInsightsResponse
import com.flykpicks.android.model.profile.SellerDashboardDTO
import com.flykpicks.android.service.AccountInsightsService
import com.flykpicks.android.store.EditionTagStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
 * Collection Insights (blueprint §10.23, iOS `CollectionInsightsView`): EP-088's counts, worked
 * out on the server (DEC-16, CLI-38). Fetched each time the screen opens, and again on a pull.
 * Edition rows are named from EP-093's labels once they're in.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class CollectionInsightsViewModel @Inject constructor(
    private val service: AccountInsightsService,
    private val editionTags: EditionTagStore,
) : ViewModel() {

    var insights by mutableStateOf<CollectionInsightsResponse?>(null)
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Why the insights couldn't be fetched. Shown only while there are none to show. */
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** `EditionTag` name → label; empty until EP-093 has answered, or if it couldn't. */
    var editionLabels by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    init {
        load()
        viewModelScope.launch {
            editionTags.tags()
            editionLabels = editionTags.labels
        }
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = true
        errorMessage = null
        try {
            insights = service.fetchCollectionInsights()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.userFacingMessage
        }
        isLoading = false
    }
}
