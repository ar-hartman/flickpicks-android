package com.flykpicks.android.model.auth

import com.flykpicks.android.api.UserFacingError
import java.time.Instant

/** Typed auth failures (iOS `AuthError`). Server messages are shown verbatim when present. */
sealed class AuthError(detail: String?) : Exception(detail), UserFacingError {

    data class InvalidInput(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "Invalid input."
    }

    /** 400 `email_domain_not_found` (AUTH-21): DNS says the address's domain doesn't exist. */
    data class EmailDomainNotFound(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "That email domain doesn't exist. Check the spelling after the @."
    }

    data class InvalidCredentials(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "Invalid email or password."
    }

    /** Terminal: discard the MFA token and return to Login. */
    data class InvalidMFAChallenge(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage
            get() = serverMessage ?: "Your verification session is no longer valid. Please sign in again."
    }

    /** Not terminal: the user can try another code. */
    data class InvalidMFACode(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "Code is incorrect."
    }

    /** Terminal. */
    data class MFAChallengeLocked(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "Too many attempts. Please sign in again."
    }

    /** Terminal. */
    data class MFAChallengeExpired(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage
            get() = serverMessage ?: "Your verification session has expired. Please sign in again."
    }

    data class InvalidVerificationToken(val serverMessage: String?) : AuthError(serverMessage) {
        override val userMessage get() = serverMessage ?: "Verification link is invalid or has expired."
    }

    /** `401 otp_invalid`: one answer for a wrong, expired, spent or unknown code (DEP-03). Offer a new code. */
    data object OTPInvalid : AuthError("otp_invalid") {
        override val userMessage get() = "That code is wrong or has expired. Check it, or request a new one."
    }

    /** `429 otp_locked`: too many wrong codes for this address. [until] is when it lifts. */
    data class OTPLocked(val until: Instant) : AuthError("otp_locked") {
        override val userMessage get() = "Too many attempts. Try again in a few minutes."
    }

    /** `400 recovery_token_required`. Only starting over goes on. */
    data object RecoveryTokenMissing : AuthError("recovery_token_required") {
        override val userMessage get() = "This reset is no longer valid. Start over to get a new code."
    }

    /** `401 invalid_recovery_token` or `recovery_token_consumed`. Only starting over goes on. */
    data object RecoveryTokenInvalid : AuthError("invalid_recovery_token") {
        override val userMessage get() = "This reset is no longer valid. Start over to get a new code."
    }

    /** `401 recovery_token_expired` (MFA-25). Only starting over goes on. */
    data object RecoveryTokenExpired : AuthError("recovery_token_expired") {
        override val userMessage get() = "This reset has expired. Start over to get a new code."
    }
}
