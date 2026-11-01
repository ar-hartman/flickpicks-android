package com.flykpicks.android.store

import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.service.NotificationSettingsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class NotificationPreferencesState(
    val categories: List<NotificationCategoryDTO> = emptyList(),
    val isLoading: Boolean = false,
    /** Why the last load failed, set only when there is nothing to show. */
    val errorMessage: String? = null,
    /** False until a load has answered. */
    val hasLoaded: Boolean = false,
) {
    /**
     * The master switch: on while any category sends push. The server's own `pushEnabled` can't
     * be changed by any endpoint, so it can't be what the switch shows (ios-gaps.md G61).
     */
    val pushOn: Boolean get() = categories.any { it.push }
}

/**
 * The account's notification choices (iOS `NotificationsSettingsView`'s state), per-user.
 *
 * A change shows at once and is laid over the server's last answer until the server takes it; a
 * refusal puts the old value back. Changes go to the server one at a time, in order: each PATCH
 * rewrites the whole preferences document from what the server last read, so two at once can
 * undo each other (ios-gaps.md G62). Loads wait their turn too, so one can't answer from before
 * a change. Requests run in the application scope, so leaving the screen can't cut one short.
 */
@Singleton
class NotificationPreferencesStore @Inject constructor(
    private val service: NotificationSettingsService,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private val _state = MutableStateFlow(NotificationPreferencesState())
    val state: StateFlow<NotificationPreferencesState> = _state.asStateFlow()

    private val requests = Mutex()

    // Guarded by `lock`.
    private val lock = Any()
    private var session = 0
    private var server: List<NotificationCategoryDTO> = emptyList()
    private val pending = mutableMapOf<String, NotificationCategoryDTO>()

    /** Fetches the choices. A failure keeps what's showing. */
    suspend fun load() {
        val session = synchronized(lock) {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            session
        }
        inScope {
            val fetched = requests.withLock { attempt { service.fetchPreferences() } }
            synchronized(lock) {
                if (session != this.session) return@inScope
                fetched.onSuccess { server = it.categories }
                _state.update {
                    it.copy(
                        categories = visible(),
                        isLoading = false,
                        hasLoaded = it.hasLoaded || fetched.isSuccess,
                        errorMessage = fetched.exceptionOrNull()?.takeIf { _ -> server.isEmpty() }?.userFacingMessage,
                    )
                }
            }
        }
    }

    /** Shows [wanted] at once and sends it after any change before it. Throws what the server refused, once the old value is back. */
    suspend fun set(wanted: NotificationCategoryDTO) {
        val session = show(listOf(wanted)) ?: return
        inScope { send(wanted, session) }
    }

    /**
     * Push on or off for every category, iOS's master switch: each that differs is changed and
     * sent in turn. Throws the first refusal, once every category has been tried.
     */
    suspend fun setPushForAll(on: Boolean) {
        val changes = _state.value.categories.filter { it.push != on }.map { it.copy(push = on) }
        val session = show(changes) ?: return
        inScope {
            var failure: Exception? = null
            for (change in changes) {
                try {
                    send(change, session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = failure ?: e
                }
            }
            failure?.let { throw it }
        }
    }

    override fun reset() {
        synchronized(lock) {
            session++
            server = emptyList()
            pending.clear()
            _state.value = NotificationPreferencesState()
        }
    }

    /** Lays [changes] over the server's answer; null when there are none. */
    private fun show(changes: List<NotificationCategoryDTO>): Int? {
        if (changes.isEmpty()) return null
        return synchronized(lock) {
            changes.forEach { pending[it.category] = it }
            publish()
            session
        }
    }

    private suspend fun send(sent: NotificationCategoryDTO, session: Int) {
        requests.withLock {
            val answer = attempt { service.updatePreference(sent.category, sent.push, sent.email) }
            synchronized(lock) {
                if (session != this.session) return
                answer.onSuccess { server = it.categories }
                // A later change to the same category is still on its way; leave it showing.
                if (pending[sent.category] == sent) pending -= sent.category
                publish()
            }
            answer.exceptionOrNull()?.let { throw it }
        }
    }

    /** Call with [lock] held. */
    private fun visible(): List<NotificationCategoryDTO> {
        val shown = server.map { pending[it.category] ?: it }
        return shown + pending.values.filter { change -> shown.none { it.category == change.category } }
    }

    /** Call with [lock] held. */
    private fun publish() = _state.update { it.copy(categories = visible()) }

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
