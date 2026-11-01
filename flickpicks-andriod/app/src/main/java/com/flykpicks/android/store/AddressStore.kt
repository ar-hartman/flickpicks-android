package com.flykpicks.android.store

import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.profile.AddressDTO
import com.flykpicks.android.service.AddressService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class AddressesState(
    val addresses: List<AddressDTO> = emptyList(),
    val isLoading: Boolean = false,
    /** Why the last load failed, set only when there is nothing to show. */
    val errorMessage: String? = null,
    /** False until a load has answered. */
    val hasLoaded: Boolean = false,
)

/**
 * The saved shipping addresses (iOS `AddressListView`'s state), app-wide so the list and the form
 * it pushes share them, and per-user.
 *
 * A removal shows at once (as on iOS) and is laid over the server's last list until it answers,
 * so a load in between can't bring the address back; a refusal puts it back. Saving and changing
 * the default fetch the list again, since the server moves the default between addresses. Requests
 * run in the application scope, so leaving a screen can't cut one short.
 */
@Singleton
class AddressStore @Inject constructor(
    private val service: AddressService,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private val _state = MutableStateFlow(AddressesState())
    val state: StateFlow<AddressesState> = _state.asStateFlow()

    // Guarded by `lock`.
    private val lock = Any()
    private var session = 0
    private var loads = 0
    private var server: List<AddressDTO> = emptyList()
    private val removing = mutableSetOf<String>()

    fun address(id: String): AddressDTO? = _state.value.addresses.firstOrNull { it.id == id }

    /** Fetches the list. A failure keeps what's showing. Only the latest load's answer is shown. */
    suspend fun load() {
        inScope {
            val (session, ticket) = synchronized(lock) {
                _state.update { it.copy(isLoading = true, errorMessage = null) }
                session to ++loads
            }
            val fetched = attempt { service.fetchAddresses() }
            synchronized(lock) {
                if (session != this.session || ticket != loads) return@inScope
                fetched.onSuccess { server = it }
                _state.update {
                    it.copy(
                        addresses = visible(),
                        isLoading = false,
                        hasLoaded = it.hasLoaded || fetched.isSuccess,
                        errorMessage = fetched.exceptionOrNull()?.takeIf { _ -> server.isEmpty() }?.userFacingMessage,
                    )
                }
            }
        }
    }

    /** Creates [address], or updates it when it has an id. Throws what the server refused. */
    suspend fun save(address: AddressDTO) {
        inScope {
            if (address.id == null) service.createAddress(address) else service.updateAddress(address)
        }
        load()
    }

    /** Removes the address at once; puts it back and throws if the server refuses. */
    suspend fun delete(id: String) {
        inScope {
            val session = synchronized(lock) {
                removing += id
                publish()
                session
            }
            try {
                service.deleteAddress(id)
                synchronized(lock) {
                    if (session != this.session) return@inScope
                    server = server.filterNot { it.id == id }
                }
            } finally {
                synchronized(lock) {
                    if (session == this.session) {
                        removing -= id
                        publish()
                    }
                }
            }
        }
    }

    /** Makes [id] the default, then fetches the list. Throws what the server refused. */
    suspend fun setDefault(id: String) {
        inScope { service.setDefault(id) }
        load()
    }

    override fun reset() {
        synchronized(lock) {
            session++
            server = emptyList()
            removing.clear()
            _state.value = AddressesState()
        }
    }

    /** Call with [lock] held. */
    private fun visible() = server.filterNot { it.id in removing }

    /** Call with [lock] held. */
    private fun publish() = _state.update { it.copy(addresses = visible()) }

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
