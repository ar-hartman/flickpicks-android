package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.store.NotificationPreferencesState
import com.flykpicks.android.store.NotificationPreferencesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Notifications (blueprint §10.17, iOS `NotificationsSettingsView`): push on or off, and push and
 * email for each category. Changes show at once and go to the server in order; a refused one is
 * put back with iOS's message. Loads each time the screen is created, as iOS does on appearing.
 *
 * Nothing on the backend sends push or category email yet (ios-gaps.md G66), so these are stored
 * choices only; there's no device registration or push permission to ask for (plan Q11).
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class NotificationsViewModel @Inject constructor(private val store: NotificationPreferencesStore) : ViewModel() {

    val state: StateFlow<NotificationPreferencesState> = store.state

    /** A refused change, until dismissed. */
    var updateError by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch { store.load() }

    fun setPush(category: NotificationCategoryDTO, on: Boolean): Job = change { store.set(category.copy(push = on)) }

    fun setEmail(category: NotificationCategoryDTO, on: Boolean): Job = change { store.set(category.copy(email = on)) }

    /** The master switch: push on or off for every category. */
    fun setPushForAll(on: Boolean): Job = change { store.setPushForAll(on) }

    fun dismissError() {
        updateError = null
    }

    private fun change(block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateError = UPDATE_FAILED
        }
    }

    companion object {
        /** iOS's wording, for any failure. */
        const val UPDATE_FAILED = "Couldn't update this preference. Please try again."
    }
}
