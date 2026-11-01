package com.flykpicks.android.api

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SessionEvent {
    /**
     * The session is over: the network layer cleared it (tokens revoked or refresh rejected), or
     * the account was deleted. The UI should return to Login and show [userMessage].
     */
    data class Ended(val reason: Reason) : SessionEvent {
        val userMessage: String
            get() = when (reason) {
                Reason.ACCOUNT_DELETED -> "Your account has been deleted."
                Reason.TOKEN_REVOKED, Reason.REFRESH_REJECTED -> "Your session expired. Please sign in again."
            }
    }

    enum class Reason { TOKEN_REVOKED, REFRESH_REJECTED, ACCOUNT_DELETED }
}

/** Signals from the network layer (iOS `onAuthFailure`) and account deletion to the app shell. */
@Singleton
class SessionEvents @Inject constructor() {
    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<SessionEvent> = _events.asSharedFlow()

    fun emit(event: SessionEvent) {
        _events.tryEmit(event)
    }
}
