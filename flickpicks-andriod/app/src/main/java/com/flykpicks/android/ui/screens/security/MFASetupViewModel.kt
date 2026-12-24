package com.flykpicks.android.ui.screens.security

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flykpicks.android.api.userFacingMessage
import com.flykpicks.android.model.profile.MFAError
import com.flykpicks.android.service.SecurityService
import com.flykpicks.android.ui.components.ToastStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/** The SMS card: a phone number, then the code sent to it. */
data class SmsSetupState(
    val phoneNumber: String = "",
    /** Set once a code has been sent; the card then asks for it. */
    val verificationId: String? = null,
    val code: String = "",
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val isResending: Boolean = false,
    /** No resend before then. */
    val resendAvailableAt: Instant? = null,
    val errorMessage: String? = null,
) {
    val canSend: Boolean get() = phoneNumber.isNotBlank() && !isSending
    val canVerify: Boolean get() = code.length == TOTPVerificationState.CODE_LENGTH && !isVerifying
}

/** The email card (CLI-07): a code to the account's own address, then the code. */
data class EmailSetupState(
    /** Set once a code has been sent; the card then asks for it. */
    val verificationId: String? = null,
    val code: String = "",
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val isResending: Boolean = false,
    /** No resend before then. */
    val resendAvailableAt: Instant? = null,
    val errorMessage: String? = null,
) {
    val canVerify: Boolean get() = code.length == TOTPVerificationState.CODE_LENGTH && !isVerifying
}

/**
 * Blueprint §8.4 / §10.12, iOS `MFASetupView`: enroll email (a code to the account's address),
 * an authenticator app (QR code and secret → code) or SMS (number → code). Each ends by showing a
 * new set of backup codes once; then the screen closes, as iOS's does since 2026-12-22 (CLI-02).
 *
 * Actions return their [Job] so tests can wait for them; the UI ignores it.
 */
@HiltViewModel
class MFASetupViewModel @Inject constructor(
    private val security: SecurityService,
    private val toasts: ToastStore,
    private val clock: Clock,
) : ViewModel() {

    var sms by mutableStateOf(SmsSetupState())
        private set

    var email by mutableStateOf(EmailSetupState())
        private set

    var isGeneratingTOTP by mutableStateOf(false)
        private set

    /** The pending authenticator secret, once generated. */
    var totp by mutableStateOf<TOTPVerificationState?>(null)
        private set
    var totpError by mutableStateOf<String?>(null)
        private set

    /** Shown once after either method is confirmed. */
    var backupCodes by mutableStateOf<List<String>?>(null)
        private set

    /** Set once the backup codes are dismissed; the screen then closes. */
    var isDone by mutableStateOf(false)
        private set

    /** The account held unused backup codes when the screen opened. */
    private var hadSavedCodes by mutableStateOf(false)

    /**
     * Reads whether the account holds unused backup codes (CLI-02): confirming a method here issues
     * a new set and voids them, and [backupCodesWarning] says so. If the read fails, the warning
     * leaves that sentence out.
     */
    val savedCodesCheck: Job = viewModelScope.launch {
        hadSavedCodes = try {
            (security.getMFAStatus().backupCodesRemaining ?: 0) > 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** Shown above [backupCodes]. */
    val backupCodesWarning: String
        get() = if (hadSavedCodes) "$SHOWN_ONCE ${SecurityViewModel.SAVED_CODES_VOIDED}" else SHOWN_ONCE

    // MARK: SMS

    fun onPhoneNumberChange(value: String) {
        if (!sms.isSending) sms = sms.copy(phoneNumber = value, errorMessage = null)
    }

    fun onSmsCodeChange(value: String) {
        if (!sms.isVerifying) sms = sms.copy(code = value.filter(Char::isDigit).take(TOTPVerificationState.CODE_LENGTH), errorMessage = null)
    }

    /**
     * Sends a code. Resend waits a minute from here too: iOS starts that wait only after a resend,
     * and the server allows few resends per quarter hour.
     */
    fun sendSmsCode(): Job = viewModelScope.launch {
        if (!sms.canSend) return@launch
        sms = sms.copy(isSending = true, errorMessage = null)
        sms = try {
            val verificationId = security.enrollSMS(sms.phoneNumber.trim()).verificationId
            sms.copy(isSending = false, verificationId = verificationId, code = "", resendAvailableAt = clock.instant() + RESEND_WAIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sms.copy(isSending = false, errorMessage = e.userFacingMessage)
        }
    }

    fun verifySmsCode(): Job = viewModelScope.launch {
        val verificationId = sms.verificationId ?: return@launch
        if (!sms.canVerify) return@launch
        sms = sms.copy(isVerifying = true, errorMessage = null)
        try {
            backupCodes = security.verifySMS(verificationId, sms.code).backupCodes
            sms = sms.copy(isVerifying = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sms = smsFailed(e).copy(isVerifying = false, code = "")
        }
    }

    fun resendSmsCode(): Job = viewModelScope.launch {
        val verificationId = sms.verificationId ?: return@launch
        if (sms.isResending || sms.resendAvailableAt?.isAfter(clock.instant()) == true) return@launch
        sms = sms.copy(isResending = true, errorMessage = null)
        sms = try {
            security.resendSMS(verificationId)
            sms.copy(isResending = false, code = "", resendAvailableAt = clock.instant() + RESEND_WAIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MFAError.SmsResendRateLimited) {
            sms.copy(isResending = false, resendAvailableAt = e.until, errorMessage = e.userMessage)
        } catch (e: Exception) {
            smsFailed(e).copy(isResending = false)
        }
    }

    /** Back to the number, to fix a typo. iOS has no way back but leaving the screen. */
    fun changePhoneNumber() {
        if (sms.isVerifying || sms.isResending) return
        sms = SmsSetupState(phoneNumber = sms.phoneNumber)
    }

    /** A code that can't be used any more sends the card back to the number, saying why. */
    private fun smsFailed(error: Exception): SmsSetupState =
        if (error is MFAError.SetupExpired || error is MFAError.SetupLocked) {
            SmsSetupState(phoneNumber = sms.phoneNumber, errorMessage = error.userMessage)
        } else {
            sms.copy(errorMessage = error.userFacingMessage)
        }

    // MARK: Email

    fun onEmailCodeChange(value: String) {
        if (!email.isVerifying) email = email.copy(code = value.filter(Char::isDigit).take(TOTPVerificationState.CODE_LENGTH), errorMessage = null)
    }

    /** Sends a code to the account's address. Resend waits a minute from here, as SMS does. */
    fun sendEmailCode(): Job = viewModelScope.launch {
        if (email.isSending || email.verificationId != null) return@launch
        email = email.copy(isSending = true, errorMessage = null)
        email = try {
            val verificationId = security.enrollEmail().verificationId
            EmailSetupState(verificationId = verificationId, resendAvailableAt = clock.instant() + RESEND_WAIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            email.copy(isSending = false, errorMessage = e.userFacingMessage)
        }
    }

    fun verifyEmailCode(): Job = viewModelScope.launch {
        val verificationId = email.verificationId ?: return@launch
        if (!email.canVerify) return@launch
        email = email.copy(isVerifying = true, errorMessage = null)
        try {
            backupCodes = security.verifyEmail(verificationId, email.code).backupCodes
            email = email.copy(isVerifying = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            email = emailFailed(e).copy(isVerifying = false, code = "")
        }
    }

    fun resendEmailCode(): Job = viewModelScope.launch {
        val verificationId = email.verificationId ?: return@launch
        if (email.isResending || email.resendAvailableAt?.isAfter(clock.instant()) == true) return@launch
        email = email.copy(isResending = true, errorMessage = null)
        email = try {
            security.resendEmail(verificationId)
            email.copy(isResending = false, code = "", resendAvailableAt = clock.instant() + RESEND_WAIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MFAError.SmsResendRateLimited) {
            email.copy(isResending = false, resendAvailableAt = e.until, errorMessage = e.userMessage)
        } catch (e: Exception) {
            emailFailed(e).copy(isResending = false)
        }
    }

    /** A code that can't be used any more sends the card back to "Send Code", saying why. */
    private fun emailFailed(error: Exception): EmailSetupState =
        if (error is MFAError.SetupExpired || error is MFAError.SetupLocked) {
            EmailSetupState(errorMessage = error.userMessage)
        } else {
            email.copy(errorMessage = error.userFacingMessage)
        }

    // MARK: Authenticator app

    fun generateTOTP(): Job = viewModelScope.launch {
        if (isGeneratingTOTP) return@launch
        isGeneratingTOTP = true
        totpError = null
        try {
            val enrollment = security.enrollTOTP()
            totp = TOTPVerificationState(enrollment.secret, enrollment.qrCodeUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            totpError = e.userFacingMessage
        } finally {
            isGeneratingTOTP = false
        }
    }

    fun onTOTPCodeChange(value: String) {
        val state = totp ?: return
        if (!state.isVerifying) totp = state.withCode(value)
    }

    fun verifyTOTPCode(): Job = viewModelScope.launch {
        val state = totp ?: return@launch
        if (!state.canVerify) return@launch
        totp = state.copy(isVerifying = true, errorMessage = null)
        try {
            backupCodes = security.verifyTOTP(state.code).backupCodes
            totp = totp?.copy(isVerifying = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = totp?.failed(e)
            // An expired secret can't be confirmed: back to "Generate QR Code", saying why.
            if (failed?.isExpired == true) {
                totp = null
                totpError = failed.errorMessage
            } else {
                totp = failed
            }
        }
    }

    // MARK: Done

    /** Once the user has said they saved the codes. */
    fun finish() {
        if (backupCodes == null) return
        backupCodes = null
        toasts.show("Two-factor authentication enabled")
        isDone = true
    }

    companion object {
        private val RESEND_WAIT: Duration = Duration.ofSeconds(60)
        const val SHOWN_ONCE = "These are shown once and cannot be viewed again. Save them before closing."
    }
}
