package com.flykpicks.android.ui.screens.security

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.SessionEvent
import com.flykpicks.android.api.SessionEvents
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.MFAError
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.model.profile.MFAStatusDTO
import com.flykpicks.android.service.AuthService
import com.flykpicks.android.service.SecurityService
import com.flykpicks.android.ui.components.ToastStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** The Security screen's MFA summary (iOS `SecurityView`). */
data class SecurityStatus(
    val mfa: MFAStatusDTO? = null,
    val isLoading: Boolean = false,
    /** The last load failed. */
    val errorMessage: String? = null,
) {
    val isMFAEnabled: Boolean get() = mfa?.let { it.smsEnabled || it.totpEnabled || it.emailEnabled } == true

    /** Enabled methods, in iOS's order. */
    val enabledMethods: List<MFAMethod>
        get() = listOfNotNull(
            MFAMethod.EMAIL.takeIf { mfa?.emailEnabled == true },
            MFAMethod.SMS.takeIf { mfa?.smsEnabled == true },
            MFAMethod.TOTP.takeIf { mfa?.totpEnabled == true },
        )

    /** "Code at Sign-In" is offered once there is more than one method to pick from (CLI-07). */
    val showsSignInChoice: Boolean get() = enabledMethods.size > 1

    /**
     * Offer to set up two-factor when nothing is on. iOS asks for an empty method list, which
     * misses an account whose methods were all switched off (operator reset), since the server
     * still lists them.
     */
    val showsSetupPrompt: Boolean get() = mfa != null && !isMFAEnabled
}

/** What sign-in asks for, by method, for "Sign-in will ask for …". */
internal val MFAMethod.signInCode: String
    get() = when (this) {
        MFAMethod.TOTP -> "a code from your authenticator app"
        MFAMethod.EMAIL -> "a code sent to your email"
        MFAMethod.SMS -> "a code sent by text message"
    }

/** The password sheet that turns a method off (iOS `DisableMethodSheet`). */
data class DisableMethodState(
    val method: MFAMethod,
    val password: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

/** Codes on screen, once. [warning] says they won't be shown again. */
data class BackupCodesDisplay(val codes: List<String>, val warning: String, val confirmationToast: String? = null)

/** "Delete Account": the password prompt, while it's open. */
data class DeleteAccountState(
    val password: String = "",
    val isDeleting: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Blueprint §10.9, iOS `SecurityView`: MFA status and methods, backup codes, the authenticator
 * secret, account deletion. Changing the password, setting up MFA and the devices list are their
 * own screens.
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class SecurityViewModel @Inject constructor(
    private val security: SecurityService,
    private val auth: AuthService,
    private val sessionEvents: SessionEvents,
    private val toasts: ToastStore,
    private val clock: Clock,
) : ViewModel() {

    var status by mutableStateOf(SecurityStatus())
        private set

    var disabling by mutableStateOf<DisableMethodState?>(null)
        private set

    // Authenticator regeneration.
    var isRegeneratingTOTP by mutableStateOf(false)
        private set
    var totpRegenerationBlockedUntil by mutableStateOf<Instant?>(null)
        private set
    var totpError by mutableStateOf<String?>(null)
        private set

    /** The new secret, until a code from it confirms it or the user gives up. */
    var regeneratedTOTP by mutableStateOf<TOTPVerificationState?>(null)
        private set

    // Backup codes.
    var isRegeneratingBackupCodes by mutableStateOf(false)
        private set
    var backupCodesError by mutableStateOf<String?>(null)
        private set
    var confirmingBackupCodeRegeneration by mutableStateOf(false)
        private set
    var backupCodes by mutableStateOf<BackupCodesDisplay?>(null)
        private set

    var deleting by mutableStateOf<DeleteAccountState?>(null)
        private set

    // Which method sign-in asks for (CLI-07).
    /** The method being made the sign-in one, while the request runs. */
    var choosingSignInMethod by mutableStateOf<MFAMethod?>(null)
        private set
    var signInMethodError by mutableStateOf<String?>(null)
        private set

    /** Each time the screen comes into view, as iOS's `.task` does. */
    fun load(): Job = viewModelScope.launch { reloadStatus() }

    private suspend fun reloadStatus() {
        status = status.copy(isLoading = true, errorMessage = null)
        status = try {
            status.copy(mfa = security.getMFAStatus(), isLoading = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status.copy(isLoading = false, errorMessage = e.userFacingMessage)
        }
    }

    // MARK: Turning a method off

    fun startDisabling(method: MFAMethod) {
        disabling = DisableMethodState(method)
    }

    fun onDisablePasswordChange(password: String) {
        val sheet = disabling ?: return
        if (!sheet.isSubmitting) disabling = sheet.copy(password = password, errorMessage = null)
    }

    fun cancelDisabling() {
        if (disabling?.isSubmitting != true) disabling = null
    }

    /** The server then stops trusting every device, so this one forgets its trust too, as on iOS. */
    fun submitDisable(): Job = viewModelScope.launch {
        val sheet = disabling ?: return@launch
        if (sheet.password.isEmpty() || sheet.isSubmitting) return@launch
        disabling = sheet.copy(isSubmitting = true, errorMessage = null)
        try {
            security.disable(sheet.method, sheet.password)
            auth.clearDeviceTrust()
            disabling = null
            toasts.show("${sheet.method.displayName} disabled")
            reloadStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            disabling = disabling?.copy(isSubmitting = false, errorMessage = e.userFacingMessage)
        }
    }

    // MARK: Code at sign-in

    /**
     * Makes [method] the one sign-in asks for (EP-077). Every method stays on, so no password.
     * The list is read again either way: a method turned off elsewhere meanwhile is refused and
     * drops out of it.
     */
    fun chooseSignInMethod(method: MFAMethod): Job = viewModelScope.launch {
        val mfa = status.mfa ?: return@launch
        if (choosingSignInMethod != null || mfa.signInMethod == method) return@launch
        choosingSignInMethod = method
        signInMethodError = null
        try {
            security.setPrimary(method)
            toasts.show("Sign-in will ask for ${method.signInCode}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            signInMethodError = e.userFacingMessage
        }
        reloadStatus()
        choosingSignInMethod = null
    }

    // MARK: Authenticator

    val isTOTPRegenerationBlocked: Boolean
        get() = isRegeneratingTOTP || totpRegenerationBlockedUntil?.isAfter(clock.instant()) == true

    /**
     * Asks for a new secret. The current one keeps working until a code from the new one confirms
     * it ([verifyRegeneratedTOTP]); iOS never confirms it (ios-gaps.md G44).
     */
    fun regenerateTOTP(): Job = viewModelScope.launch {
        if (isTOTPRegenerationBlocked) return@launch
        isRegeneratingTOTP = true
        totpError = null
        try {
            val secret = security.regenerateTOTP()
            regeneratedTOTP = TOTPVerificationState(secret.secret, secret.qrCodeUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MFAError.TOTPRegenerateRateLimited) {
            totpRegenerationBlockedUntil = e.until
            totpError = e.userMessage
        } catch (e: Exception) {
            totpError = e.userFacingMessage
        } finally {
            isRegeneratingTOTP = false
        }
    }

    fun onRegeneratedCodeChange(code: String) {
        val sheet = regeneratedTOTP ?: return
        if (!sheet.isVerifying) regeneratedTOTP = sheet.withCode(code)
    }

    /** The new secret replaces the old one, and the server issues a new set of backup codes. */
    fun verifyRegeneratedTOTP(): Job = viewModelScope.launch {
        val sheet = regeneratedTOTP ?: return@launch
        if (!sheet.canVerify) return@launch
        regeneratedTOTP = sheet.copy(isVerifying = true, errorMessage = null)
        try {
            val codes = security.verifyTOTP(sheet.code).backupCodes
            val hadSavedCodes = (status.mfa?.backupCodesRemaining ?: 0) > 0
            regeneratedTOTP = null
            backupCodes = BackupCodesDisplay(
                codes,
                if (hadSavedCodes) "$SHOWN_ONCE $SAVED_CODES_VOIDED" else SHOWN_ONCE,
                confirmationToast = "Authenticator app updated",
            )
            reloadStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            regeneratedTOTP = regeneratedTOTP?.failed(e)
        }
    }

    /** Leaves the current secret in place; the new one lapses on the server after 10 minutes. */
    fun cancelRegeneratedTOTP() {
        if (regeneratedTOTP?.isVerifying != true) regeneratedTOTP = null
    }

    // MARK: Backup codes

    /** Replacing codes that still work asks first, as on iOS. */
    fun requestBackupCodes(): Job? {
        val remaining = status.mfa?.backupCodesRemaining ?: 0
        if (remaining > 0) {
            confirmingBackupCodeRegeneration = true
            return null
        }
        return regenerateBackupCodes()
    }

    fun cancelBackupCodeRegeneration() {
        confirmingBackupCodeRegeneration = false
    }

    fun regenerateBackupCodes(): Job = viewModelScope.launch {
        confirmingBackupCodeRegeneration = false
        if (isRegeneratingBackupCodes) return@launch
        isRegeneratingBackupCodes = true
        backupCodesError = null
        try {
            val response = security.regenerateBackupCodes()
            backupCodes = BackupCodesDisplay(response.backupCodes, if (response.viewOnce) SHOWN_ONCE else "Save these somewhere safe.")
            reloadStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            backupCodesError = e.userFacingMessage
        } finally {
            isRegeneratingBackupCodes = false
        }
    }

    /** Once the user has said they saved them. */
    fun dismissBackupCodes() {
        backupCodes?.confirmationToast?.let(toasts::show)
        backupCodes = null
    }

    // MARK: Delete account

    fun startDeletingAccount() {
        deleting = DeleteAccountState()
    }

    fun onDeletePasswordChange(password: String) {
        val dialog = deleting ?: return
        if (!dialog.isDeleting) deleting = dialog.copy(password = password, errorMessage = null)
    }

    fun cancelDeletingAccount() {
        if (deleting?.isDeleting != true) deleting = null
    }

    /**
     * The server deactivates the account and revokes every session, this one included, so the
     * app forgets the session locally and returns to Login saying so. iOS then calls logout with
     * the revoked token (ios-gaps.md G43).
     */
    fun deleteAccount(): Job = viewModelScope.launch {
        val dialog = deleting ?: return@launch
        if (dialog.password.isEmpty() || dialog.isDeleting) return@launch
        deleting = dialog.copy(isDeleting = true, errorMessage = null)
        try {
            security.deleteAccount(dialog.password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            deleting = deleting?.copy(isDeleting = false, errorMessage = e.userFacingMessage)
            return@launch
        }
        auth.forgetDeletedAccount()
        sessionEvents.emit(SessionEvent.Ended(SessionEvent.Reason.ACCOUNT_DELETED))
    }

    companion object {
        const val SHOWN_ONCE = "These will only be shown once. Save them somewhere safe."

        /**
         * Added when a new set replaced unused codes as a side effect (CLI-02). Confirming any
         * method, a replaced authenticator included, issues a new set and voids the old one
         * (checked on a local server 2026-12-22). "Regenerate" says so before it runs.
         */
        const val SAVED_CODES_VOIDED = "The backup codes you saved before no longer work."
    }
}

/**
 * Confirming an authenticator secret with a code from it: at enrollment (Two-Factor setup) or
 * after regenerating it (Security).
 */
data class TOTPVerificationState(
    val secret: String,
    val qrCodeUri: String,
    val code: String = "",
    val isVerifying: Boolean = false,
    val errorMessage: String? = null,
    /** The pending secret is gone (expired, or too many wrong codes): only a new one can go on. */
    val isExpired: Boolean = false,
) {
    val canVerify: Boolean get() = code.length == CODE_LENGTH && !isVerifying && !isExpired

    /** Digits only, at most six. */
    fun withCode(code: String) = copy(code = code.filter(Char::isDigit).take(CODE_LENGTH), errorMessage = null)

    fun failed(error: Exception) = copy(
        isVerifying = false,
        code = if (error is MFAError.InvalidCode) "" else code,
        errorMessage = error.userFacingMessage,
        isExpired = error is MFAError.SetupExpired || error is MFAError.SetupLocked,
    )

    companion object {
        const val CODE_LENGTH = 6
    }
}
