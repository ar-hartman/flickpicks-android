package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.SecurityApi
import com.flykpicks.android.model.profile.BackupCodesRegenerateResponse
import com.flykpicks.android.model.profile.ChangePasswordRequest
import com.flykpicks.android.model.profile.DeleteAccountRequest
import com.flykpicks.android.model.profile.MFADisableRequest
import com.flykpicks.android.model.profile.MFAEmailEnrollResponse
import com.flykpicks.android.model.profile.MFAEmailResendRequest
import com.flykpicks.android.model.profile.MFAEmailResendResponse
import com.flykpicks.android.model.profile.MFAEmailVerifyRequest
import com.flykpicks.android.model.profile.MFAError
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.model.profile.MFAPrimaryRequest
import com.flykpicks.android.model.profile.MFASmsEnrollRequest
import com.flykpicks.android.model.profile.MFASmsEnrollResponse
import com.flykpicks.android.model.profile.MFASmsResendRequest
import com.flykpicks.android.model.profile.MFASmsResendResponse
import com.flykpicks.android.model.profile.MFASmsVerifyRequest
import com.flykpicks.android.model.profile.MFAStatusDTO
import com.flykpicks.android.model.profile.MFAVerifyRequest
import com.flykpicks.android.model.profile.MFAVerifyResponse
import com.flykpicks.android.model.profile.SessionDTO
import com.flykpicks.android.model.profile.TOTPEnrollResponse
import com.flykpicks.android.model.profile.TOTPRegenerateResponse
import com.flykpicks.android.model.profile.TrustedDeviceDTO
import javax.inject.Inject
import javax.inject.Singleton

/** Password, MFA enrollment, sessions, trusted devices, account deletion (blueprint §8.4). */
@Singleton
class SecurityService @Inject constructor(private val api: SecurityApi) {

    /**
     * The server checks the current password and its own rules (8–128 characters, not in a known
     * breach) and says why in its message. It signs out every other session and stops trusting
     * every device, this one included.
     */
    suspend fun changePassword(currentPassword: String, newPassword: String) =
        api.changePassword(ChangePasswordRequest(currentPassword, newPassword))

    /** Revokes every session, this one included. A wrong password fails with the server's message. */
    suspend fun deleteAccount(password: String) = api.deleteAccount(DeleteAccountRequest(password))

    // MARK: MFA

    suspend fun getMFAStatus(): MFAStatusDTO = api.getMFAStatus()

    suspend fun enrollSMS(phoneNumber: String): MFASmsEnrollResponse =
        mapMfaErrors(rateLimited = { MFAError.SmsSendLimited(it.nextAllowedAt) }) {
            api.enrollSMS(MFASmsEnrollRequest(phoneNumber))
        }

    /** Returns backup codes; show them once. */
    suspend fun verifySMS(verificationId: String, code: String): MFAVerifyResponse =
        mapMfaErrors { api.verifySMS(MFASmsVerifyRequest(verificationId, code)) }

    suspend fun resendSMS(verificationId: String): MFASmsResendResponse =
        mapMfaErrors(rateLimited = { MFAError.SmsResendRateLimited(it.nextAllowedAt) }) {
            api.resendSMS(MFASmsResendRequest(verificationId))
        }

    suspend fun enrollTOTP(): TOTPEnrollResponse = mapMfaErrors { api.enrollTOTP() }

    /**
     * Confirms the pending secret, from [enrollTOTP] or [regenerateTOTP], and returns a new set of
     * backup codes; show them once.
     */
    suspend fun verifyTOTP(code: String): MFAVerifyResponse = mapMfaErrors { api.verifyTOTP(MFAVerifyRequest(code)) }

    /**
     * A new secret for the authenticator app. It stays pending, and the current one keeps working,
     * until [verifyTOTP] confirms it with a code from the new one (within 10 minutes).
     */
    suspend fun regenerateTOTP(): TOTPRegenerateResponse =
        mapMfaErrors(rateLimited = { MFAError.TOTPRegenerateRateLimited(it.nextAllowedAt) }) { api.regenerateTOTP() }

    /**
     * Emails a code to the account's own verified address (EP-078). Admin accounts are refused
     * while email would be their only method ([MFAError.StrongerFactorRequired]).
     */
    suspend fun enrollEmail(): MFAEmailEnrollResponse =
        mapMfaErrors(rateLimited = { MFAError.SmsSendLimited(it.nextAllowedAt) }) { api.enrollEmail() }

    /** Returns backup codes; show them once. */
    suspend fun verifyEmail(verificationId: String, code: String): MFAVerifyResponse =
        mapMfaErrors { api.verifyEmail(MFAEmailVerifyRequest(verificationId, code)) }

    /** Shares SMS's resend limit (BACKEND_SPEC EP-052–062). */
    suspend fun resendEmail(verificationId: String): MFAEmailResendResponse =
        mapMfaErrors(rateLimited = { MFAError.SmsResendRateLimited(it.nextAllowedAt) }) {
            api.resendEmail(MFAEmailResendRequest(verificationId))
        }

    /**
     * Makes [method] the one sign-in asks for (EP-077). It must be on; no password, since every
     * method stays on. A method turned off meanwhile fails as [MFAError.DisableNotEnrolled].
     */
    suspend fun setPrimary(method: MFAMethod) = mapMfaErrors { api.setPrimaryMFA(MFAPrimaryRequest(method.raw)) }

    /** The server stops trusting every device when a method is turned off. */
    suspend fun disable(method: MFAMethod, password: String) =
        mapMfaErrors { api.disableMFA(method.raw, MFADisableRequest(password)) }

    /** View-once: the codes can't be fetched again. Replaces the previous set. */
    suspend fun regenerateBackupCodes(): BackupCodesRegenerateResponse = mapMfaErrors { api.regenerateBackupCodes() }

    // MARK: Sessions

    suspend fun listSessions(): List<SessionDTO> = api.listSessions()

    /** The server also stops trusting that session's device. */
    suspend fun revokeSession(id: String) = api.revokeSession(id)

    /** The server also stops trusting their devices; this one's session and trust are kept. */
    suspend fun revokeAllOtherSessions() = api.revokeAllOtherSessions(exceptCurrent = true)

    // MARK: Trusted devices

    suspend fun trustedDevices(): List<TrustedDeviceDTO> = api.trustedDevices()

    /** Already-removed devices (404) count as success. */
    suspend fun stopTrusting(deviceId: String) {
        try {
            api.stopTrusting(deviceId)
        } catch (e: ApiError.Http) {
            if (e.status != 404) throw e
        }
    }

    /** This device included. */
    suspend fun stopTrustingAll() = api.stopTrustingAll()
}

/**
 * Runs [block], turning the backend's MFA rejections into [MFAError]s; [rateLimited] decides what
 * a 429 becomes. Other errors pass through.
 */
private inline fun <T> mapMfaErrors(
    rateLimited: (ApiError.RateLimited) -> Throwable = { MFAError.Unexpected },
    block: () -> T,
): T =
    try {
        block()
    } catch (e: ApiError.Http) {
        throw mfaError(e)
    } catch (e: ApiError.RateLimited) {
        throw rateLimited(e)
    }

internal fun mfaError(e: ApiError.Http): Throwable = when (e.serverCode) {
    "invalid_code" -> MFAError.InvalidCode
    "invalid_verification", "verification_expired", "no_pending_enrollment", "enrollment_expired" -> MFAError.SetupExpired
    "verification_locked" -> MFAError.SetupLocked
    "invalid_phone_number" -> MFAError.InvalidPhoneNumber
    "unsupported_phone_number" -> MFAError.UnsupportedPhoneNumber
    "sms_unavailable" -> MFAError.SmsUnavailable
    "totp_already_enabled" -> MFAError.TOTPAlreadyEnabled
    "invalid_password" -> MFAError.DisableWrongPassword
    "last_method_cannot_disable" -> MFAError.DisableLastMethod
    "method_not_enabled" -> MFAError.DisableNotEnrolled
    "stronger_factor_required" -> MFAError.StrongerFactorRequired
    "email_not_verified" -> MFAError.EmailNotVerified
    // The rest of the MFA table (`invalid_request`, `unknown_method`, `user_not_found`) carries a
    // code or a developer's note as its message, not something to show.
    "invalid_request", "unknown_method", "user_not_found" -> MFAError.Unexpected
    else -> e
}
