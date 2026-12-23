package com.flykpicks.android.api

import com.squareup.moshi.JsonClass
import java.time.Instant

/** Implemented by every error whose message can be shown to the user as-is. */
interface UserFacingError {
    val userMessage: String
}

private const val GENERIC_ERROR_MESSAGE = "Something went wrong. Please try again."

/** The message to show for any failure; non-[UserFacingError]s get a generic message. */
val Throwable.userFacingMessage: String
    get() = (this as? UserFacingError)?.userMessage ?: GENERIC_ERROR_MESSAGE

/**
 * Transport-level failures, mirroring iOS `APIError`. Every Retrofit call made through
 * [ApiErrorCallAdapterFactory] fails with one of these (or a [kotlinx.coroutines.CancellationException]).
 *
 * Switch on [Http.serverCode], never on message text — messages are not stable.
 * Auth-filter codes (all 401): `missing_bearer_token`, `empty_bearer_token`, `token_revoked`,
 * `invalid_token`, `auth_error`.
 */
sealed class ApiError(detail: String? = null) : Exception(detail), UserFacingError {

    /**
     * Non-2xx response (other than 429). [serverCode] and [serverMessage] come from the standard
     * error envelope; a body that isn't one (the load balancer's 403, a proxy's HTML page) leaves
     * both null, and the message is chosen by [status] (CLI-05).
     */
    data class Http(
        val status: Int,
        val serverMessage: String?,
        val serverCode: String?,
    ) : ApiError("HTTP $status${serverCode?.let { " ($it)" }.orEmpty()}") {
        override val userMessage: String get() = serverMessage ?: messageForStatus(status)
    }

    /**
     * 429. [nextAllowedAt] is an absolute deadline, already clamped to a sane range, so
     * callers can drive countdowns from it directly.
     */
    data class RateLimited(
        val code: String,
        val serverMessage: String?,
        val nextAllowedAt: Instant,
    ) : ApiError("Rate limited until $nextAllowedAt") {
        override val userMessage: String
            get() = serverMessage ?: "Too many attempts. Please try again shortly."
    }

    /** The response arrived but could not be decoded (or was unexpectedly empty). */
    data class Decoding(val detail: String) : ApiError(detail) {
        override val userMessage: String
            get() = "Something went wrong. Please update the app if this persists."
    }

    /** Device offline, DNS failure, timeout, connection reset. */
    data object NetworkUnavailable : ApiError("Network unavailable") {
        override val userMessage: String
            get() = "No internet connection. Check your connection and try again."
    }
}

/**
 * Wording for an error response with no envelope message, by status. The same sentences as iOS
 * `APIError.message(forStatus:)`.
 */
internal fun messageForStatus(status: Int): String = when (status) {
    400, 422 -> "That request couldn't be completed. Check what you entered and try again."
    401 -> "Your session has expired. Please sign in again."
    403 -> "That request was blocked. Please try again later."
    404 -> "That couldn't be found. It may have been removed."
    409 -> "That conflicts with a change made elsewhere. Refresh and try again."
    413 -> "That's too large to send."
    UPDATE_REQUIRED_STATUS -> UPDATE_REQUIRED_MESSAGE
    in 500..599 -> "Something went wrong on our side. Please try again shortly."
    else -> GENERIC_ERROR_MESSAGE
}

/** Standard server error envelope (SCHEMAS.md §1.1). */
@JsonClass(generateAdapter = true)
data class ApiErrorEnvelope(
    val code: String?,
    val message: String?,
    val nextAllowedAt: String?,
)
