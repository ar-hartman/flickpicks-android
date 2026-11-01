package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.AddressDTO
import com.flykpicks.android.service.AddressError
import com.flykpicks.android.store.AddressStore
import com.flykpicks.android.store.AddressesState
import com.flykpicks.android.ui.navigation.NavRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Saved addresses (blueprint §10.14, iOS `AddressListView`): tap one to edit it; its menu makes it
 * the default or removes it, after a confirmation. Loads each time the screen is created; the
 * form's saves update the shared [AddressStore].
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class AddressListViewModel @Inject constructor(private val store: AddressStore) : ViewModel() {

    val state: StateFlow<AddressesState> = store.state

    /** The address the user asked to remove, awaiting confirmation. */
    var confirmingRemoval by mutableStateOf<AddressDTO?>(null)
        private set

    /** A refused change, until dismissed. */
    var actionError by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch { store.load() }

    fun setDefault(address: AddressDTO): Job? {
        val id = address.id ?: return null
        return act { store.setDefault(id) }
    }

    fun askToRemove(address: AddressDTO) {
        confirmingRemoval = address
    }

    fun cancelRemoval() {
        confirmingRemoval = null
    }

    fun confirmRemoval(): Job? {
        val id = confirmingRemoval?.id ?: return null
        confirmingRemoval = null
        return act { store.delete(id) }
    }

    fun dismissError() {
        actionError = null
    }

    private fun act(change: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            change()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            actionError = e.userFacingMessage
            // Gone already (removed elsewhere): the list is stale.
            if (e is AddressError.NotFound) store.load()
        }
    }
}

/** The countries iOS's form offers, by code. */
internal val AddressCountries: List<Pair<String, String>> = listOf(
    "US" to "United States",
    "CA" to "Canada",
    "GB" to "United Kingdom",
    "AU" to "Australia",
    "DE" to "Germany",
    "FR" to "France",
    "JP" to "Japan",
    "MX" to "Mexico",
    "BR" to "Brazil",
    "IN" to "India",
    "IT" to "Italy",
    "ES" to "Spain",
    "NL" to "Netherlands",
    "SE" to "Sweden",
    "KR" to "South Korea",
)

/**
 * A new address, or one being edited (blueprint §10.15, iOS `AddressFormView`). The route carries
 * the id of the address to edit; it comes from [AddressStore], which is fetched when empty (after
 * process death). Fields are trimmed on save; line 2 is optional. Editing keeps whether the
 * address is the default, as iOS does; the list's menu changes that.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class AddressFormViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val store: AddressStore,
) : ViewModel() {

    private val editingId: String? = savedStateHandle[NavRoutes.ARG_ID]

    val isEditing: Boolean get() = editingId != null

    // Compose state rather than a StateFlow so typing stays synchronous.
    var fullName by mutableStateOf("")
    var line1 by mutableStateOf("")
    var line2 by mutableStateOf("")
    var city by mutableStateOf("")
    var state by mutableStateOf("")
    var postalCode by mutableStateOf("")
    var country by mutableStateOf("US")

    /** The address being edited hasn't been found yet. */
    var isLoading by mutableStateOf(false)
        private set

    /** The address being edited couldn't be shown: gone, or the list couldn't be fetched. */
    var loadError by mutableStateOf<String?>(null)
        private set

    var isSaving by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** The save went through; the screen closes. */
    var isSaved by mutableStateOf(false)
        private set

    private var editing: AddressDTO? = null

    /** iOS's list, plus the address's own country when it's another. */
    val countries: List<Pair<String, String>>
        get() = if (AddressCountries.any { it.first == country }) AddressCountries else AddressCountries + (country to country)

    val canSave: Boolean
        get() = !isSaving && (!isEditing || editing != null) &&
            listOf(fullName, line1, city, state, postalCode).all { it.isNotBlank() }

    init {
        if (editingId != null) viewModelScope.launch { findEditing(editingId) }
    }

    fun retry(): Job? {
        val id = editingId ?: return null
        return viewModelScope.launch { findEditing(id) }
    }

    fun save(): Job? {
        if (!canSave) return null
        val address = AddressDTO(
            id = editingId,
            fullName = fullName.trim(),
            line1 = line1.trim(),
            line2 = line2.trim().ifEmpty { null },
            city = city.trim(),
            state = state.trim(),
            postalCode = postalCode.trim(),
            country = country,
            isDefault = editing?.isDefault ?: false,
        )
        isSaving = true
        errorMessage = null
        return viewModelScope.launch {
            try {
                store.save(address)
                isSaved = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.userFacingMessage
            } finally {
                isSaving = false
            }
        }
    }

    private suspend fun findEditing(id: String) {
        isLoading = true
        loadError = null
        if (store.address(id) == null) store.load()
        val address = store.address(id)
        if (address != null) {
            fill(address)
        } else {
            loadError = store.state.value.errorMessage ?: AddressError.NotFound.userMessage
        }
        isLoading = false
    }

    private fun fill(address: AddressDTO) {
        editing = address
        fullName = address.fullName
        line1 = address.line1
        line2 = address.line2.orEmpty()
        city = address.city
        state = address.state
        postalCode = address.postalCode
        country = address.country
    }
}
