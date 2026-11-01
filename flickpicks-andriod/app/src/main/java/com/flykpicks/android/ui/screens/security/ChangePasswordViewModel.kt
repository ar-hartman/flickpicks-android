package com.flykpicks.android.ui.screens.security

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.service.AuthService
import com.flykpicks.android.service.SecurityService
import com.flykpicks.android.ui.components.ToastStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One line of the checklist under the new password. */
data class PasswordRule(val label: String, val state: State) {
    enum class State { PENDING, MET, VIOLATED }
}

/**
 * iOS `ChangePasswordView`'s checklist: a rule shows as broken only once there is something to
 * judge, and "Must differ from current password" appears only when it doesn't.
 */
fun passwordRules(current: String, new: String, confirm: String): List<PasswordRule> {
    fun rule(label: String, met: Boolean, judged: Boolean) =
        PasswordRule(label, if (met) PasswordRule.State.MET else if (judged) PasswordRule.State.VIOLATED else PasswordRule.State.PENDING)

    val typed = new.isNotEmpty()
    return listOfNotNull(
        rule("At least 8 characters", new.length >= MIN_LENGTH, typed),
        rule("Contains uppercase letter", new.any(Char::isUpperCase), typed),
        rule("Contains lowercase letter", new.any(Char::isLowerCase), typed),
        rule("Contains a number", new.any(Char::isDigit), typed),
        rule("Passwords match", confirm.isNotEmpty() && new == confirm, confirm.isNotEmpty()),
        PasswordRule("Must differ from current password", PasswordRule.State.VIOLATED).takeIf { typed && new == current },
    )
}

private const val MIN_LENGTH = 8

/**
 * Blueprint §10.9, iOS `ChangePasswordView`. The server checks the current password and that the
 * new one hasn't appeared in a breach, and says why when it refuses.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class ChangePasswordViewModel @Inject constructor(
    private val security: SecurityService,
    private val auth: AuthService,
    private val toasts: ToastStore,
) : ViewModel() {

    var currentPassword by mutableStateOf("")
    var newPassword by mutableStateOf("")
    var confirmPassword by mutableStateOf("")

    var isSubmitting by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** Set once the server has accepted the change; the screen then closes. */
    var isDone by mutableStateOf(false)
        private set

    val rules: List<PasswordRule> get() = passwordRules(currentPassword, newPassword, confirmPassword)

    val canSubmit: Boolean
        get() = currentPassword.isNotEmpty() && !isSubmitting && rules.all { it.state == PasswordRule.State.MET }

    /**
     * The server signs out every other session and stops trusting every device, so this one
     * forgets its trust too, as on iOS.
     */
    fun submit(): Job = viewModelScope.launch {
        if (!canSubmit) return@launch
        isSubmitting = true
        errorMessage = null
        try {
            security.changePassword(currentPassword, newPassword)
            auth.clearDeviceTrust()
            toasts.show("Password changed successfully")
            isDone = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.userFacingMessage
        } finally {
            isSubmitting = false
        }
    }
}
