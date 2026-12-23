package com.flykpicks.android.api

import com.flykpicks.android.util.DateFormatting
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import java.io.EOFException
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Translates HTTP responses and transport exceptions into [ApiError]s (iOS `APIClient.httpError`). */
class ApiErrorMapper(moshi: Moshi, private val clock: Clock) {

    private val envelopeAdapter = moshi.adapter(ApiErrorEnvelope::class.java)

    /**
     * 429 becomes [ApiError.RateLimited] with a deadline from (in order) the envelope's
     * `nextAllowedAt`, the `Retry-After` header, or a default — clamped to [1s, 24h] because
     * servers can misreport. The ceiling sits above the server's real locks, or the app would say a
     * lock lifts before it does: the reset-code lock (`otp_locked`) and the password re-check lock
     * last an hour, and the SMS caps are daily. It was 15 minutes, so a 1-hour lock read 45 minutes
     * early (found with CLI-01; iOS made the same change).
     * Any other status carries the envelope's `code` and `message`, or neither when the body
     * isn't the envelope. A message that is only the code is dropped ([readableMessage]).
     */
    fun httpError(status: Int, body: String?, retryAfter: String?): ApiError {
        val envelope = body?.takeIf { it.isNotBlank() }?.let(::parseEnvelope)

        if (status == 429) {
            return ApiError.RateLimited(
                code = envelope?.code ?: "rate_limited",
                serverMessage = envelope?.readableMessage,
                nextAllowedAt = rateLimitDeadline(envelope?.nextAllowedAt, retryAfter),
            )
        }
        if (envelope?.code != null) return ApiError.Http(status, envelope.readableMessage, envelope.code)
        // Not the envelope: the load balancer's 403, an HTML page from a proxy, a bare
        // `{"error": …}`. Its text was never written for people, so none of it is shown (CLI-05).
        return ApiError.Http(status, null, null)
    }

    /** Maps a transport/decoding exception. Unknown throwables (incl. cancellation) pass through. */
    fun mapFailure(t: Throwable): Throwable = when (t) {
        is ApiError -> t
        is JsonDataException -> ApiError.Decoding(t.message ?: "Malformed response")
        // Both are IOExceptions, so they must be matched before the generic case below.
        is JsonEncodingException -> ApiError.Decoding(t.message ?: "Malformed response")
        is EOFException -> ApiError.Decoding("Empty or truncated response body")
        is IOException -> ApiError.NetworkUnavailable
        else -> t
    }

    /**
     * The envelope's message when it is written for people: not blank, and not just the code. The
     * server sends some refusals with the bare code as the message: all four of sign-in MFA's
     * (`invalid_mfa_code` and the rest), seen against a live server in CLI-01, so a wrong code read
     * "invalid_mfa_code" (CLI-43). With no message, the caller's own words or the status's show.
     */
    private val ApiErrorEnvelope.readableMessage: String?
        get() = message?.takeIf { it.isNotBlank() && it.trim() != code }

    private fun parseEnvelope(body: String): ApiErrorEnvelope? =
        try {
            envelopeAdapter.fromJson(body)
        } catch (_: IOException) {
            null
        } catch (_: JsonDataException) {
            null
        }

    private fun rateLimitDeadline(nextAllowedAt: String?, retryAfter: String?): Instant {
        val now = clock.instant()
        val candidate = nextAllowedAt?.let(DateFormatting::parseInstant)
            ?: retryAfter?.trim()?.toDoubleOrNull()?.let { now.plusMillis((it * 1000).toLong()) }
        val target = candidate ?: now.plus(RATE_LIMIT_DEFAULT)
        val interval = Duration.between(now, target).coerceIn(RATE_LIMIT_MIN, RATE_LIMIT_MAX)
        return now.plus(interval)
    }

    private companion object {
        val RATE_LIMIT_MIN: Duration = Duration.ofSeconds(1)
        val RATE_LIMIT_MAX: Duration = Duration.ofHours(24)
        val RATE_LIMIT_DEFAULT: Duration = Duration.ofSeconds(30)
    }
}
