package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.image.AvatarPhotoEncoder
import com.flykpicks.android.model.profile.FeatureFlagKey
import com.flykpicks.android.model.profile.ProfileError
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.model.profile.UserProfileDTO
import com.flykpicks.android.store.FeatureFlagStore
import com.flykpicks.android.store.ProfileState
import com.flykpicks.android.store.ProfileStore
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.util.InputLimits
import com.flykpicks.android.util.limitCodePointsNfc
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A row of the Profile screen. [route] is null for "Appearance", which iOS shows but doesn't open. */
enum class ProfileRow(val title: String, val route: String?) {
    SECURITY("Privacy & Security", NavRoutes.Security.route),
    NOTIFICATIONS("Notifications", NavRoutes.Notifications.route),
    PAYMENT_WALLET("Payment Wallet", NavRoutes.PaymentWallet.route),
    SHIPPING_ADDRESSES("Shipping Addresses", NavRoutes.AddressList.route),
    MEMBERSHIP("Membership", NavRoutes.Membership.route),
    ORDERS("Orders & Rentals", NavRoutes.OrderHistory.route),
    DISPUTES("Disputes", NavRoutes.DisputeList.route),
    SELLER_DASHBOARD("Seller Dashboard", NavRoutes.SellerDashboard.route),
    COLLECTION_INSIGHTS("Collection Insights", NavRoutes.CollectionInsights.route),
    APPEARANCE("Appearance", null),
    HELP_SUPPORT("Help & Support", NavRoutes.HelpSupport.route),
}

data class ProfileSection(val title: String, val rows: List<ProfileRow>)

data class ProfileMenu(val showsHeader: Boolean, val sections: List<ProfileSection>)

/**
 * What the server's flags turn on (blueprint §12, iOS `ProfileView`): the header card, and each
 * row. A section with no rows left is hidden; Account always has Security and Notifications.
 * A flag the server didn't send is off. iOS's Invite Friends isn't offered whatever its flag says:
 * the backend has no referral endpoint, so the screen could only fail (ios-gaps.md G64).
 */
fun profileMenu(flags: Map<String, Boolean>): ProfileMenu {
    fun on(key: String) = flags[key] == true
    fun section(title: String, vararg rows: Pair<ProfileRow, Boolean>): ProfileSection? =
        rows.filter { it.second }.map { it.first }.takeIf { it.isNotEmpty() }?.let { ProfileSection(title, it) }

    return ProfileMenu(
        showsHeader = on(FeatureFlagKey.PROFILE_HEADER_ENABLED),
        sections = listOfNotNull(
            section(
                "Account",
                ProfileRow.SECURITY to true,
                ProfileRow.NOTIFICATIONS to true,
                ProfileRow.PAYMENT_WALLET to on(FeatureFlagKey.PROFILE_PAYMENT_WALLET),
                ProfileRow.SHIPPING_ADDRESSES to on(FeatureFlagKey.PROFILE_SHIPPING_ADDRESS),
                ProfileRow.MEMBERSHIP to on(FeatureFlagKey.PROFILE_MEMBERSHIP),
            ),
            section(
                "Activity",
                ProfileRow.ORDERS to on(FeatureFlagKey.PROFILE_ORDER_HISTORY),
                ProfileRow.DISPUTES to on(FeatureFlagKey.PROFILE_DISPUTES),
                ProfileRow.SELLER_DASHBOARD to on(FeatureFlagKey.PROFILE_SELLER_DASHBOARD),
                ProfileRow.COLLECTION_INSIGHTS to on(FeatureFlagKey.PROFILE_COLLECTION_INSIGHTS),
            ),
            section("Preferences", ProfileRow.APPEARANCE to on(FeatureFlagKey.PROFILE_APPEARANCE_ENABLED)),
            section("Support", ProfileRow.HELP_SUPPORT to on(FeatureFlagKey.PROFILE_HELP_SUPPORT)),
        ),
    )
}

/**
 * The Edit Profile sheet (iOS `EditProfileSheet`). Names are compared and sent trimmed, and only
 * the fields that changed are sent. A field that was changed can't be left blank.
 */
data class EditProfileState(
    val original: UserProfileDTO,
    val firstName: String = original.firstName,
    val lastName: String = original.lastName,
    val displayName: String = original.displayName,
    val publicNameSource: PublicNameSource = original.publicNameSource,
    val isSaving: Boolean = false,
    /** Why the server refused the display name; shown under the field. */
    val displayNameError: String? = null,
    /** Why the server refused the first name (`first_name_invalid`); shown under the names. */
    val firstNameError: String? = null,
    /** Why the server refused the last name (`last_name_invalid`). */
    val lastNameError: String? = null,
    val errorMessage: String? = null,
) {
    val changedFirstName: String? get() = firstName.trim().takeIf { it != original.firstName }
    val changedLastName: String? get() = lastName.trim().takeIf { it != original.lastName }
    val changedDisplayName: String? get() = displayName.trim().takeIf { it != original.displayName }
    val changedPublicNameSource: PublicNameSource? get() = publicNameSource.takeIf { it != original.publicNameSource }

    val hasChanges: Boolean
        get() = listOf(changedFirstName, changedLastName, changedDisplayName, changedPublicNameSource).any { it != null }

    val canSave: Boolean
        get() = hasChanges && !isSaving && listOfNotNull(changedFirstName, changedLastName, changedDisplayName).none { it.isEmpty() }
}

/**
 * The Profile tab's first screen (blueprint §9.5, §10.8). The profile itself lives in
 * [ProfileStore]; this holds the flags-driven menu and what belongs to the screen: the edit
 * sheet and the avatar change in progress.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val store: ProfileStore,
    private val featureFlags: FeatureFlagStore,
    private val photoEncoder: AvatarPhotoEncoder,
) : ViewModel() {

    val profile: StateFlow<ProfileState> = store.state

    val menu: StateFlow<ProfileMenu> = featureFlags.flags
        .map(::profileMenu)
        .stateIn(viewModelScope, SharingStarted.Eagerly, profileMenu(featureFlags.flags.value))

    /** Non-null while the Edit Profile sheet is open. */
    var edit by mutableStateOf<EditProfileState?>(null)
        private set

    var isChangingAvatar by mutableStateOf(false)
        private set

    var avatarError by mutableStateOf<String?>(null)
        private set

    /** Each time Profile comes into view, as iOS's `.task` does. */
    fun refreshFlags(): Job = viewModelScope.launch { featureFlags.load() }

    /** Each time the header comes into view (iOS `ProfileHeaderView.task`): no header, no fetch. */
    fun loadProfile(): Job = viewModelScope.launch { store.load() }

    fun startEditing() {
        val profile = profile.value.profile ?: return
        edit = EditProfileState(profile)
    }

    /** Names stop at [InputLimits.PERSON_NAME] characters, where the server refuses them (CLI-05). */
    fun onFirstNameChange(value: String) =
        updateEdit { it.copy(firstName = value.limitCodePointsNfc(InputLimits.PERSON_NAME), firstNameError = null) }

    fun onLastNameChange(value: String) =
        updateEdit { it.copy(lastName = value.limitCodePointsNfc(InputLimits.PERSON_NAME), lastNameError = null) }
    fun onDisplayNameChange(value: String) = updateEdit { it.copy(displayName = value, displayNameError = null) }
    fun onPublicNameSourceChange(value: PublicNameSource) = updateEdit { it.copy(publicNameSource = value) }

    /** Closes the sheet, unless a save is in flight. */
    fun cancelEditing() {
        if (edit?.isSaving == true) return
        edit = null
    }

    /**
     * Sends the changed fields. The sheet closes once the server accepts them; a refusal keeps it
     * open and says why (iOS closes it either way and shows nothing, ios-gaps.md G38).
     */
    fun saveProfile(): Job = viewModelScope.launch {
        val sheet = edit ?: return@launch
        if (!sheet.canSave) return@launch
        edit = sheet.copy(isSaving = true, displayNameError = null, firstNameError = null, lastNameError = null, errorMessage = null)
        try {
            store.updateProfile(
                firstName = sheet.changedFirstName,
                lastName = sheet.changedLastName,
                displayName = sheet.changedDisplayName,
                publicNameSource = sheet.changedPublicNameSource,
            )
            edit = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProfileError.InvalidFirstName) {
            edit = edit?.copy(isSaving = false, firstNameError = e.userMessage)
        } catch (e: ProfileError.InvalidLastName) {
            edit = edit?.copy(isSaving = false, lastNameError = e.userMessage)
        } catch (e: ProfileError) {
            edit = edit?.copy(isSaving = false, displayNameError = e.userMessage)
        } catch (e: Exception) {
            edit = edit?.copy(isSaving = false, errorMessage = e.userFacingMessage)
        }
    }

    /** [photoUri] is what the photo picker returned. */
    fun uploadAvatar(photoUri: String): Job = changeAvatar {
        val photo = photoEncoder.encode(photoUri)
        store.uploadAvatar(photo.bytes, photo.mimeType)
    }

    fun removeAvatar(): Job = changeAvatar { store.removeAvatar() }

    fun dismissAvatarError() {
        avatarError = null
    }

    private fun changeAvatar(change: suspend () -> Unit): Job = viewModelScope.launch {
        if (isChangingAvatar) return@launch
        isChangingAvatar = true
        try {
            change()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            avatarError = e.userFacingMessage
        } finally {
            isChangingAvatar = false
        }
    }

    private inline fun updateEdit(change: (EditProfileState) -> EditProfileState) {
        val sheet = edit ?: return
        if (!sheet.isSaving) edit = change(sheet)
    }
}
