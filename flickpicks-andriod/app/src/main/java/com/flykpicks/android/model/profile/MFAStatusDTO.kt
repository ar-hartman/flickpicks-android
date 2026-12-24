package com.flykpicks.android.model.profile

import com.flykpicks.android.api.UserFacingError
import com.squareup.moshi.JsonClass
import java.time.Instant

/** [raw] is the path segment used by `/v1/users/me/mfa/{method}/disable`. */
enum class MFAMethod(val raw: String, val displayName: String) {
    SMS("sms", "SMS"),
    TOTP("totp", "Authenticator"),
    EMAIL("email", "Email"),
    ;

    companion object {
        fun fromRaw(raw: String?): MFAMethod? = entries.firstOrNull { it.raw == raw?.lowercase() }
    }
}

@JsonClass(generateAdapter = true)
data class MFAStatusDTO(
    val methods: List<MFAMethodDTO>,
    val backupCodesRemaining: Int?,
) {
    val smsEnabled: Boolean get() = isEnabled(MFAMethod.SMS)
    val totpEnabled: Boolean get() = isEnabled(MFAMethod.TOTP)
    val emailEnabled: Boolean get() = isEnabled(MFAMethod.EMAIL)
    val primaryMethod: MFAMethod? get() = methods.firstOrNull { it.primary }?.let { MFAMethod.fromRaw(it.type) }

    /**
     * The factor sign-in asks for (CLI-07): the one the user chose ([primaryMethod]) while it's on,
     * or else the server's own order, authenticator, then SMS, then email (BACKEND_SPEC EP-077).
     * The server ignores a choice that names a method that is off, and so does this.
     */
    val signInMethod: MFAMethod?
        get() = primaryMethod?.takeIf(::isEnabled)
            ?: listOf(MFAMethod.TOTP, MFAMethod.SMS, MFAMethod.EMAIL).firstOrNull(::isEnabled)

    private fun isEnabled(method: MFAMethod) =
        methods.any { it.enabled && MFAMethod.fromRaw(it.type) == method }
}

/** [type] is matched case-insensitively against [MFAMethod.raw]. */
@JsonClass(generateAdapter = true)
data class MFAMethodDTO(
    val type: String,
    val enabled: Boolean,
    val primary: Boolean,
    val enrolledAt: String?,
)

@JsonClass(generateAdapter = true)
data class MFASmsEnrollRequest(val phoneNumber: String)

@JsonClass(generateAdapter = true)
data class MFASmsEnrollResponse(val verificationId: String)

@JsonClass(generateAdapter = true)
data class MFAVerifyRequest(val code: String)

@JsonClass(generateAdapter = true)
data class MFASmsVerifyRequest(val verificationId: String, val code: String)

@JsonClass(generateAdapter = true)
data class MFAVerifyResponse(val backupCodes: List<String>)

@JsonClass(generateAdapter = true)
data class TOTPEnrollResponse(val secret: String, val qrCodeUri: String)

@JsonClass(generateAdapter = true)
data class ChangePasswordRequest(val oldPassword: String, val newPassword: String)

@JsonClass(generateAdapter = true)
data class DeleteAccountRequest(val password: String)

@JsonClass(generateAdapter = true)
data class MFASmsResendRequest(val verificationId: String)

@JsonClass(generateAdapter = true)
data class MFASmsResendResponse(val verificationId: String, val sentAt: String)

@JsonClass(generateAdapter = true)
data class MFADisableRequest(val password: String)

/**
 * Email codes (EP-078 to EP-080) take and answer exactly what the SMS ones do. Enrolling takes no
 * body, since the code always goes to the account's own verified address.
 */
typealias MFAEmailEnrollResponse = MFASmsEnrollResponse
typealias MFAEmailVerifyRequest = MFASmsVerifyRequest
typealias MFAEmailResendRequest = MFASmsResendRequest
typealias MFAEmailResendResponse = MFASmsResendResponse

/** EP-077. [method] is an [MFAMethod.raw] value. */
@JsonClass(generateAdapter = true)
data class MFAPrimaryRequest(val method: String)

@JsonClass(generateAdapter = true)
data class TOTPRegenerateResponse(val secret: String, val qrCodeUri: String)

/** Codes are shown once and cannot be fetched again. */
@JsonClass(generateAdapter = true)
data class BackupCodesRegenerateResponse(val backupCodes: List<String>, val viewOnce: Boolean)

/**
 * Why an MFA request was refused, by the backend's error code (its MFA-10 table). The server's
 * message is the bare code ("invalid_code"), so each code a screen can hit gets wording here.
 * iOS still branches on the statuses the backend used before that table, and shows the raw codes
 * (ios-gaps.md G41).
 */
sealed class MFAError(detail: String) : Exception(detail), UserFacingError {
    /** Enrolling: the code didn't match. The same code can be retyped. */
    data object InvalidCode : MFAError("invalid_code") {
        override val userMessage get() = "That code isn't right. Check it and try again."
    }

    /**
     * Enrolling: the code expired, was never issued, or this setup was already finished or
     * replaced. Only starting over (a new code or QR code) can go on.
     */
    data object SetupExpired : MFAError("setup_expired") {
        override val userMessage get() = "This code has expired. Start over to get a new one."
    }

    /** Enrolling: too many wrong codes. Only starting over can go on. */
    data object SetupLocked : MFAError("verification_locked") {
        override val userMessage get() = "Too many wrong codes. Start over to get a new one."
    }

    data object InvalidPhoneNumber : MFAError("invalid_phone_number") {
        override val userMessage get() = "Check the phone number, including its country code (for example +1)."
    }

    data object UnsupportedPhoneNumber : MFAError("unsupported_phone_number") {
        override val userMessage get() = "That number can't receive text messages. Use a mobile number."
    }

    data object SmsUnavailable : MFAError("sms_unavailable") {
        override val userMessage get() = "Text messages are unavailable right now. Use email or an authenticator app instead."
    }

    /** Email codes: the account's address has never been verified. */
    data object EmailNotVerified : MFAError("email_not_verified") {
        override val userMessage get() = "Verify your email address first, then set up email codes."
    }

    /**
     * Too many codes sent for now (the server's daily caps). Email codes use it too: the wording
     * doesn't name the channel.
     */
    data class SmsSendLimited(val until: Instant) : MFAError("sms_send_rate_limited") {
        override val userMessage get() = "Too many codes have been sent. Try again later."
    }

    /**
     * Resend used up for now; [until] is when the next one may go. Email codes share the limit
     * and this error.
     */
    data class SmsResendRateLimited(val until: Instant) : MFAError("sms_resend_rate_limited") {
        override val userMessage get() = "Resend limit reached. Try again in a few minutes."
    }

    data object TOTPAlreadyEnabled : MFAError("totp_already_enabled") {
        override val userMessage
            get() = "An authenticator app is already set up. To move it to a new app, use Regenerate under Security."
    }

    /** [until] is when the next regeneration may be asked for. */
    data class TOTPRegenerateRateLimited(val until: Instant) : MFAError("totp_regenerate_rate_limited") {
        override val userMessage get() = "Already regenerated recently. Try again in a few minutes."
    }

    data object DisableWrongPassword : MFAError("invalid_password") {
        override val userMessage get() = "Password is incorrect."
    }

    data object DisableLastMethod : MFAError("last_method_cannot_disable") {
        override val userMessage
            get() = "You must keep at least one MFA method enabled. Set up another method before turning this one off."
    }

    data object DisableNotEnrolled : MFAError("method_not_enabled") {
        override val userMessage get() = "This method is not enrolled."
    }

    /** The account holds admin permissions, and email can't be its only factor. */
    data object StrongerFactorRequired : MFAError("stronger_factor_required") {
        override val userMessage
            get() = "Your account needs an authenticator app or SMS alongside email. Set one up first."
    }

    /** A refusal this table doesn't name. */
    data object Unexpected : MFAError("mfa_unexpected") {
        override val userMessage get() = "Something went wrong. Please try again."
    }
}
