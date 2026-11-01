package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.store.ProfileState
import com.flykpicks.android.store.ProfileStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The plan (blueprint §10.16, iOS `MembershipView`): the current one, the four tiers to switch
 * to, and cancelling a paid plan after a confirmation. The membership lives in [ProfileStore],
 * so a change shows in the Profile header too; it's fetched again each time this screen opens,
 * as iOS's is.
 *
 * Not shown: billing history. The backend has no such endpoint (iOS asks anyway and shows "No
 * billing history yet.", which is also what its 404 looks like), and no payment is taken for a
 * plan.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class MembershipViewModel @Inject constructor(private val profileStore: ProfileStore) : ViewModel() {

    /** Its [ProfileState.membership] is what this screen shows. */
    val profile: StateFlow<ProfileState> = profileStore.state

    /** Fetching, with no membership to show yet. */
    var isLoading by mutableStateOf(false)
        private set

    /** Why the membership couldn't be fetched, when there's none to show. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** The tier being switched to. Only one change at a time. */
    var changingTo by mutableStateOf<MembershipTier?>(null)
        private set

    var isConfirmingCancel by mutableStateOf(false)
        private set

    var isCanceling by mutableStateOf(false)
        private set

    /** A refused change, shown until dismissed or the next change (iOS's inline banner). */
    var actionError by mutableStateOf<String?>(null)
        private set

    private val isBusy get() = changingTo != null || isCanceling

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = membership() == null
        loadError = null
        try {
            profileStore.refreshMembership()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (membership() == null) loadError = e.userFacingMessage
        }
        isLoading = false
    }

    /**
     * Switches to [tier]. Choosing the current tier is how a cancelled plan resumes (the server
     * renews it); iOS offers no way to (ios-gaps.md G54).
     */
    fun changePlan(tier: MembershipTier): Job? {
        val current = membership()
        if (isBusy || (tier == current?.membershipTier && !current.isCanceled)) return null
        changingTo = tier
        actionError = null
        return viewModelScope.launch {
            try {
                profileStore.changePlan(tier)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refuse(e)
            } finally {
                changingTo = null
            }
        }
    }

    fun askToCancel() {
        if (!isBusy) isConfirmingCancel = true
    }

    fun keepMembership() {
        isConfirmingCancel = false
    }

    fun confirmCancel(): Job? {
        if (!isConfirmingCancel || isBusy) return null
        isConfirmingCancel = false
        isCanceling = true
        actionError = null
        return viewModelScope.launch {
            try {
                profileStore.cancelMembership()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                refuse(e)
            } finally {
                isCanceling = false
            }
        }
    }

    fun dismissError() {
        actionError = null
    }

    // As iOS: say why, and show the plan as the server has it now.
    private suspend fun refuse(e: Exception) {
        actionError = e.userFacingMessage
        try {
            profileStore.refreshMembership()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun membership(): MembershipDTO? = profileStore.state.value.membership
}

/** iOS's wording: "Upgrade" to a tier above the current one, otherwise "Change Plan". */
internal fun changePlanLabel(current: MembershipTier?, target: MembershipTier): String = when {
    current == null -> "Select"
    target.ordinal > current.ordinal -> "Upgrade"
    else -> "Change Plan"
}
