package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.PaymentsConfigured
import com.flykpicks.android.model.profile.PaymentMethodDTO
import com.flykpicks.android.service.PaymentError
import com.flykpicks.android.service.PaymentService
import com.flykpicks.android.ui.components.ToastStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/** How Stripe's sheet ended, without its types. */
enum class CardSetupOutcome { SAVED, CANCELED, FAILED }

/** A refused change, with the card to try again for when that may help (iOS's alert with Retry). */
data class WalletFailure(val message: String, val retryRemoving: PaymentMethodDTO? = null)

/**
 * Saved cards (blueprint §10.13, iOS `PaymentWalletView`): list, add through Stripe's sheet in
 * setup mode, make one the default, remove one after a confirmation.
 *
 * Not ported: iOS's Payouts section. The backend has no payout endpoints, so iOS's status call
 * fails and takes the whole wallet down with it (ios-gaps.md G53).
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class PaymentWalletViewModel @Inject constructor(
    private val service: PaymentService,
    private val toasts: ToastStore,
    /** Without a publishable key Stripe's sheet can't open, so "Add Card" explains instead. */
    @param:PaymentsConfigured val canAddCards: Boolean,
) : ViewModel() {

    var methods by mutableStateOf<List<PaymentMethodDTO>>(emptyList())
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Why the cards couldn't be fetched, when there are none to show. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** A setup intent is being created. */
    var isPreparingCard by mutableStateOf(false)
        private set

    var addCardError by mutableStateOf<String?>(null)
        private set

    /** A setup intent's client secret for the screen to open Stripe's sheet with. */
    var pendingSetup by mutableStateOf<String?>(null)
        private set

    /** The card the user asked to remove, awaiting confirmation. */
    var confirmingRemoval by mutableStateOf<PaymentMethodDTO?>(null)
        private set

    var failure by mutableStateOf<WalletFailure?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch {
        isLoading = true
        loadError = null
        try {
            methods = service.fetchPaymentMethods()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (methods.isEmpty()) loadError = e.userFacingMessage
        }
        isLoading = false
    }

    // MARK: Adding a card

    fun addCard(): Job? {
        if (!canAddCards || isPreparingCard) return null
        isPreparingCard = true
        addCardError = null
        return viewModelScope.launch {
            try {
                pendingSetup = service.createSetupIntent().clientSecret
            } catch (e: CancellationException) {
                throw e
            } catch (e: PaymentError.ProcessorUnavailable) {
                addCardError = e.userMessage
            } catch (e: Exception) {
                addCardError = COULD_NOT_SAVE
            } finally {
                isPreparingCard = false
            }
        }
    }

    /** The screen has handed [pendingSetup] to Stripe. */
    fun onSetupPresented() {
        pendingSetup = null
    }

    fun onSetupFinished(outcome: CardSetupOutcome): Job? = when (outcome) {
        CardSetupOutcome.SAVED -> {
            addCardError = null
            toasts.show("Card saved")
            load()
        }
        CardSetupOutcome.CANCELED -> null
        CardSetupOutcome.FAILED -> {
            addCardError = COULD_NOT_SAVE
            null
        }
    }

    // MARK: Changing cards

    fun setDefault(method: PaymentMethodDTO): Job = viewModelScope.launch {
        try {
            service.setDefault(method.id)
            methods = service.fetchPaymentMethods()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e)
        }
    }

    fun askToRemove(method: PaymentMethodDTO) {
        confirmingRemoval = method
    }

    fun cancelRemoval() {
        confirmingRemoval = null
    }

    /** Takes the card off the list at once, as iOS does, and puts it back if the server refuses. */
    fun confirmRemoval(): Job? {
        val method = confirmingRemoval ?: return null
        confirmingRemoval = null
        return remove(method)
    }

    fun dismissFailure() {
        failure = null
    }

    fun retryFailure(): Job? {
        val method = failure?.retryRemoving ?: return null
        failure = null
        return remove(method)
    }

    private fun remove(method: PaymentMethodDTO): Job {
        val index = methods.indexOf(method)
        methods = methods - method
        return viewModelScope.launch {
            try {
                service.removePaymentMethod(method.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (method !in methods) methods = methods.toMutableList().apply { add(index.coerceIn(0, size), method) }
                fail(e, retry = method.takeIf { e is PaymentError.ProcessorUnavailable })
            }
        }
    }

    // A card that's gone (removed elsewhere) means the list is stale.
    private fun fail(e: Exception, retry: PaymentMethodDTO? = null) {
        failure = WalletFailure(e.userFacingMessage, retry)
        if (e is PaymentError.PaymentMethodNotFound) load()
    }

    private companion object {
        const val COULD_NOT_SAVE = "Couldn't save card. Please try again."
    }
}
