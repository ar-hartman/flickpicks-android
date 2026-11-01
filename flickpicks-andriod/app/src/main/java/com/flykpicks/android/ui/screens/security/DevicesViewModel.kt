package com.flykpicks.android.ui.screens.security

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.SessionDTO
import com.flykpicks.android.model.profile.TrustedDeviceDTO
import com.flykpicks.android.service.AuthService
import com.flykpicks.android.service.SecurityService
import com.flykpicks.android.ui.components.ToastStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A device on the list: its sign-in session, its trust, or both (iOS `DeviceRow`). */
data class DeviceRow(val trusted: TrustedDeviceDTO?, val session: SessionDTO?) {
    val key: String get() = trusted?.deviceId ?: session?.id.orEmpty()
    val isCurrent: Boolean get() = session?.isCurrent == true || trusted?.isCurrent == true
    val name: String get() = trusted?.deviceName ?: session?.deviceName ?: "Unknown Device"

    /** Another device's session can be signed out; this one's can't. */
    val canSignOut: Boolean get() = session != null && !session.isCurrent
    val canStopTrusting: Boolean get() = trusted != null
}

/**
 * One row per device (iOS `ActiveSessionsView.deviceRows`): trusted devices first, newest first as
 * the server sends them, each with the session on that device if there is one; then sessions on
 * untrusted devices; then sessions with no device id (older clients, the admin portal).
 */
fun deviceRows(sessions: List<SessionDTO>, trusted: List<TrustedDeviceDTO>): List<DeviceRow> {
    val rows = trusted.map { device -> DeviceRow(device, sessions.firstOrNull { it.deviceId == device.deviceId }) }
    val shown = rows.mapNotNull { it.session?.id }.toSet()
    return rows +
        sessions.filter { it.id !in shown && it.deviceId != null }.map { DeviceRow(null, it) } +
        sessions.filter { it.deviceId == null }.map { DeviceRow(null, it) }
}

data class DevicesState(
    val sessions: List<SessionDTO> = emptyList(),
    val trusted: List<TrustedDeviceDTO> = emptyList(),
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val isRevokingAll: Boolean = false,
    val isStoppingTrustAll: Boolean = false,
) {
    val rows: List<DeviceRow> get() = deviceRows(sessions, trusted)
    val hasOtherSessions: Boolean get() = sessions.any { !it.isCurrent }
    val hasTrustedDevices: Boolean get() = trusted.isNotEmpty()
}

/**
 * Blueprint §10.10–10.11, iOS `ActiveSessionsView` ("Devices"): sign-in sessions and trusted
 * devices on one list. Signing a device out also ends its trust (the server does both).
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val security: SecurityService,
    private val auth: AuthService,
    private val toasts: ToastStore,
) : ViewModel() {

    var state by mutableStateOf(DevicesState())
        private set

    /** Both lists, in parallel. A failure keeps what was showing. */
    fun load(): Job = viewModelScope.launch { reload() }

    fun signOut(session: SessionDTO): Job = act {
        if (session.isCurrent) return@act
        security.revokeSession(session.id)
        reload()
        toasts.show("Session signed out")
    }

    /**
     * The server keeps this device's session and trust, so its trust token is kept too. iOS
     * forgets it, and the next sign-in here asks for a code it needn't (ios-gaps.md G42).
     */
    fun signOutAllOthers(): Job = act(busy = { copy(isRevokingAll = it) }) {
        security.revokeAllOtherSessions()
        reload()
        toasts.show("All other sessions revoked")
    }

    fun stopTrusting(device: TrustedDeviceDTO): Job = act {
        security.stopTrusting(device.deviceId)
        if (device.isCurrent) auth.clearDeviceTrust()
        reload()
    }

    /** This device included. */
    fun stopTrustingAll(): Job = act(busy = { copy(isStoppingTrustAll = it) }) {
        security.stopTrustingAll()
        auth.clearDeviceTrust()
        reload()
    }

    private suspend fun reload() {
        state = state.copy(isLoading = true, errorMessage = null)
        state = try {
            val (sessions, trusted) = coroutineScope {
                val sessions = async { security.listSessions() }
                val trusted = async { security.trustedDevices() }
                sessions.await() to trusted.await()
            }
            state.copy(sessions = sessions, trusted = trusted, isLoading = false, hasLoaded = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.copy(isLoading = false, errorMessage = e.userFacingMessage)
        }
    }

    private fun act(busy: DevicesState.(Boolean) -> DevicesState = { this }, action: suspend () -> Unit): Job =
        viewModelScope.launch {
            state = state.busy(true).copy(errorMessage = null)
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(errorMessage = e.userFacingMessage)
            } finally {
                state = state.busy(false)
            }
        }
}
