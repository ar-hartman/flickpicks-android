package com.flykpicks.android.ui.screens.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.PushTestResultDTO
import com.flykpicks.android.push.NotificationPermission
import com.flykpicks.android.push.PushRegistrar
import com.flykpicks.android.service.PushDeviceService
import com.flykpicks.android.store.NotificationFlag
import com.flykpicks.android.store.NotificationPreferencesState
import com.flykpicks.android.store.NotificationPreferencesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * Notifications (EP-069, EP-070, EP-087; CLI-50), iOS's `NotificationSettingsModel` (CLI-17): the
 * switches (rules in [NotificationPreferencesStore]), Android's permission, and the test push.
 *
 * The permission is asked for when a push switch is turned on or a test is sent, and only if the
 * system has never asked; never at launch. The screen reads the permission, since that takes the
 * activity, and shows the system prompt when [wantsPermissionPrompt] says so.
 *
 * Loads each time the screen is created, as iOS does on appearing. Actions return their [Job] so
 * tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val store: NotificationPreferencesStore,
    private val push: PushDeviceService,
    private val registrar: PushRegistrar,
    private val clock: Clock,
) : ViewModel() {

    val state: StateFlow<NotificationPreferencesState> = store.state

    /** A refused change, until dismissed. */
    var updateError by mutableStateOf<String?>(null)
        private set

    /** Android's permission for this app; null until the screen has read it. */
    var permission by mutableStateOf<NotificationPermission?>(null)
        private set

    /** True until the screen has shown the system's prompt. */
    var wantsPermissionPrompt by mutableStateOf(false)
        private set

    var isSendingTest by mutableStateOf(false)
        private set

    /** What the last test push came back with. */
    var testMessage by mutableStateOf<String?>(null)
        private set

    /** Completed when the prompt answers, for a test push waiting on it. */
    private var promptAnswer: CompletableDeferred<Unit>? = null

    init {
        load()
    }

    fun load(): Job = viewModelScope.launch { store.load() }

    /**
     * Shows the change at once and sends it. Turning a push switch on asks for the permission
     * first if it was never asked. Null when the switch shows [value] already.
     */
    fun change(flag: NotificationFlag, value: Boolean): Job? {
        val current = state.value.value(flag) ?: return null
        if (current == value) return null
        if (value && flag.isPush && permission == NotificationPermission.NOT_ASKED) askPermission()
        return viewModelScope.launch {
            try {
                store.change(flag, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateError = UPDATE_FAILED
            }
        }
    }

    fun dismissError() {
        updateError = null
    }

    /** The screen read the permission: on opening, and on coming back from Android's settings. */
    fun onPermissionRead(permission: NotificationPermission) {
        this.permission = permission
    }

    /** "Allow Notifications", or a push switch turned on before the system ever asked. */
    fun askPermission() {
        wantsPermissionPrompt = true
    }

    /** The screen has put the prompt up; its answer comes to [onPermissionAnswered]. */
    fun onPermissionPromptShown() {
        wantsPermissionPrompt = false
    }

    fun onPermissionAnswered(permission: NotificationPermission) {
        wantsPermissionPrompt = false
        this.permission = permission
        promptAnswer?.complete(Unit)
        promptAnswer = null
    }

    /** EP-087. Asks for the permission first if it was never asked, so the test can be seen. */
    fun sendTest(): Job? {
        if (isSendingTest) return null
        isSendingTest = true
        testMessage = null
        return viewModelScope.launch {
            try {
                if (permission == NotificationPermission.NOT_ASKED) {
                    val answer = CompletableDeferred<Unit>().also { promptAnswer = it }
                    askPermission()
                    answer.await()
                }
                val result = push.sendTest()
                if (result.sendingEnabled && (result.devices == 0 || (result.removed > 0 && result.delivered == 0))) {
                    registrar.renew()
                }
                testMessage = PushTestText.message(result, alertsAllowed = permission?.allowsAlerts == true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError.RateLimited) {
                testMessage = PushTestText.wait(until = e.nextAllowedAt, now = clock.instant())
            } catch (e: Exception) {
                testMessage = e.userFacingMessage
            } finally {
                isSendingTest = false
            }
        }
    }

    companion object {
        /** iOS's wording, for any failure. */
        const val UPDATE_FAILED = "Couldn't update this preference. Please try again."
    }
}

/** What the test push row says about EP-087's answer: iOS's wording, with Android's settings. */
object PushTestText {
    fun message(result: PushTestResultDTO, alertsAllowed: Boolean): String = when {
        !result.sendingEnabled -> "This server isn't sending notifications yet, so nothing was sent."
        result.devices == 0 -> "This device wasn't registered for notifications yet. It's registering now: try again in 30 seconds."
        result.delivered > 0 ->
            if (alertsAllowed) {
                "Sent. It should arrive in a few seconds."
            } else {
                "Sent, but notifications are turned off for this app in Android Settings, so it won't be shown."
            }
        result.removed > 0 -> "This device's registration had expired. It's registering again: try again in 30 seconds."
        else -> "The notification couldn't be sent. Please try again later."
    }

    fun wait(until: Instant, now: Instant): String {
        val millis = Duration.between(now, until).toMillis()
        val seconds = maxOf(1L, (millis + 999) / 1000)
        return "Wait $seconds ${if (seconds == 1L) "second" else "seconds"} before sending another test notification."
    }
}
