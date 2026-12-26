package com.flykpicks.android.store

import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.model.profile.NotificationPreferencesDTO
import com.flykpicks.android.model.profile.UpdateNotificationPreferenceRequest
import com.flykpicks.android.service.NotificationSettingsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** One switch on the notification settings screen. */
sealed interface NotificationFlag {
    /** The master switch, the server's `pushEnabled`. */
    data object Master : NotificationFlag
    data class Push(val category: String) : NotificationFlag
    data class Email(val category: String) : NotificationFlag

    val isPush: Boolean get() = this !is Email

    /** EP-070's body for this switch alone. */
    fun request(value: Boolean): UpdateNotificationPreferenceRequest = when (this) {
        Master -> UpdateNotificationPreferenceRequest(pushEnabled = value)
        is Push -> UpdateNotificationPreferenceRequest(category = category, push = value)
        is Email -> UpdateNotificationPreferenceRequest(category = category, email = value)
    }
}

data class NotificationPreferencesState(
    val pushEnabled: Boolean = false,
    /** The server's list, in its order. */
    val categories: List<NotificationCategoryDTO> = emptyList(),
    val isLoading: Boolean = false,
    /** Why the last load failed, set only when there is nothing to show. */
    val errorMessage: String? = null,
    /** False until a load has answered. */
    val hasLoaded: Boolean = false,
) {
    /** What [flag] shows; null for a switch there isn't one of. */
    fun value(flag: NotificationFlag): Boolean? = when (flag) {
        NotificationFlag.Master -> pushEnabled.takeIf { hasLoaded }
        is NotificationFlag.Push -> categories.firstOrNull { it.category == flag.category }?.push
        is NotificationFlag.Email -> categories.firstOrNull { it.category == flag.category }?.email
    }

    internal fun with(flag: NotificationFlag, value: Boolean): NotificationPreferencesState = when (flag) {
        NotificationFlag.Master -> copy(pushEnabled = value)
        is NotificationFlag.Push -> copy(categories = categories.map { if (it.category == flag.category) it.copy(push = value) else it })
        is NotificationFlag.Email -> copy(categories = categories.map { if (it.category == flag.category) it.copy(email = value) else it })
    }
}

/**
 * The account's notification switches (EP-069, EP-070), per-user. The rules are iOS's
 * `NotificationSettingsModel` (CLI-17), here for CLI-50:
 *
 * - The master switch is the server's `pushEnabled`, and turning it sends `{pushEnabled}` alone.
 *   It used to rewrite every category's `push` to match, losing the user's choices (IGP G61).
 * - A category switch sends only its own flag. Changes sent together all land on the server, so
 *   nothing is queued (IGP G62, AGD B24). A failed change puts back only its own switch, to the
 *   value the server last answered, and only if no later change to that switch is in flight.
 * - The categories are the server's list, in its order.
 * - Every answer is the whole document, but answers can come back in any order. One is shown in
 *   full only if nothing sent after it has been answered yet; an older one confirms only its own
 *   switch, so it can't undo a newer change (a load's, nothing).
 *
 * Requests run in the application scope, so leaving the screen can't cut one short.
 */
@Singleton
class NotificationPreferencesStore @Inject constructor(
    private val service: NotificationSettingsService,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private val _state = MutableStateFlow(NotificationPreferencesState())
    val state: StateFlow<NotificationPreferencesState> = _state.asStateFlow()

    // Guarded by `lock`.
    private val lock = Any()
    private var session = 0
    /** The server's switches as last answered: what a failed change goes back to. */
    private var confirmed: NotificationPreferencesState? = null
    /** The newest change in flight for each switch, by its request's number. */
    private val inFlight = mutableMapOf<NotificationFlag, Int>()
    /** Every request is numbered in the order sent. */
    private var sent = 0
    /** The latest-sent request whose whole answer has been taken. */
    private var newestTaken = 0

    /** Fetches the switches. A failure keeps what's showing. */
    suspend fun load() {
        val (session, number) = synchronized(lock) {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            session to ++sent
        }
        inScope {
            val fetched = attempt { service.fetchPreferences() }
            synchronized(lock) {
                if (session != this.session) return@inScope
                fetched.onSuccess { if (number > newestTaken) take(it, number) }
                _state.update {
                    it.copy(
                        isLoading = false,
                        hasLoaded = it.hasLoaded || fetched.isSuccess,
                        errorMessage = fetched.exceptionOrNull()?.takeIf { confirmed == null }?.userFacingMessage,
                    )
                }
            }
        }
    }

    /**
     * Shows [value] on [flag] at once and sends it. Nothing happens if it shows that already.
     * Throws the server's refusal once the switch is back, unless a later change to it is in
     * flight, which then decides what it shows.
     */
    suspend fun change(flag: NotificationFlag, value: Boolean) {
        val (session, number) = synchronized(lock) {
            val current = _state.value.value(flag) ?: return
            if (current == value) return
            val number = ++sent
            inFlight[flag] = number
            _state.update { it.with(flag, value) }
            session to number
        }
        inScope {
            val answer = attempt { service.update(flag.request(value)) }
            val refusal = synchronized(lock) {
                if (session != this.session) return@inScope
                val newest = inFlight[flag] == number
                if (newest) inFlight -= flag
                answer.fold(
                    onSuccess = {
                        if (number > newestTaken) take(it, number) else confirmed = confirmed?.with(flag, value)
                        null
                    },
                    onFailure = { error ->
                        if (newest) {
                            confirmed?.value(flag)?.let { server -> _state.update { it.with(flag, server) } }
                            error
                        } else {
                            null
                        }
                    },
                )
            }
            refusal?.let { throw it }
        }
    }

    override fun reset() {
        synchronized(lock) {
            session++
            confirmed = null
            inFlight.clear()
            _state.value = NotificationPreferencesState()
        }
    }

    /** The whole answer to request [number]. Call with [lock] held. */
    private fun take(answer: NotificationPreferencesDTO, number: Int) {
        newestTaken = number
        confirmed = NotificationPreferencesState(answer.pushEnabled, answer.categories, hasLoaded = true)
        merge(answer)
    }

    /** Shows the server's answer, except for switches with a change still in flight. Call with [lock] held. */
    private fun merge(answer: NotificationPreferencesDTO) = _state.update { shown ->
        shown.copy(
            pushEnabled = if (NotificationFlag.Master in inFlight) shown.pushEnabled else answer.pushEnabled,
            categories = answer.categories.map { server ->
                val local = shown.categories.firstOrNull { it.category == server.category } ?: return@map server
                server.copy(
                    push = if (NotificationFlag.Push(server.category) in inFlight) local.push else server.push,
                    email = if (NotificationFlag.Email(server.category) in inFlight) local.email else server.email,
                )
            },
        )
    }

    private suspend fun <T> inScope(block: suspend () -> T): T = scope.async { block() }.await()

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
}
