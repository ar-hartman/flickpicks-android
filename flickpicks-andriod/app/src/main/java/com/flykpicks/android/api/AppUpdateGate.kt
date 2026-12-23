package com.flykpicks.android.api

import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The server refused this build as too old (DEC-36, CLI-49). [serverMessage] is the envelope's
 * message, which names the minimum version; [message] falls back to the app's own sentence.
 */
data class UpdateRequired(val serverMessage: String?) {
    val message: String get() = serverMessage ?: UPDATE_REQUIRED_MESSAGE
}

/**
 * Whether the server has told this build to update (DEC-36). The backend answers a build below its
 * platform's minimum with `426 app_update_required` on every route, sign-in and refresh included,
 * so one answer means every later call would get the same. Once tripped, the app shows only the
 * "update required" screen and [AppUpdateInterceptor] refuses API calls on the device.
 *
 * It lasts for the life of the process: a fresh launch asks the server again, so lowering a minimum
 * frees builds the next time they start. The session is kept, so the user is still signed in after
 * updating. Same behavior as iOS (CLI-11).
 */
@Singleton
class AppUpdateGate @Inject constructor() {
    private val _required = MutableStateFlow<UpdateRequired?>(null)
    val required: StateFlow<UpdateRequired?> = _required.asStateFlow()

    /** The first refusal's message wins; later ones carry the same minimum. */
    fun trip(update: UpdateRequired) {
        _required.compareAndSet(null, update)
    }
}

/**
 * Trips [gate] on `426 app_update_required` from the API, and after that answers every API call
 * with the same 426 without sending it, so nothing is retried against a server that has already
 * refused this build. A 426 without that code doesn't trip it. With [onlyOrigin] set, other origins
 * (the CDN's posters and backdrops) pass untouched.
 *
 * Added before the token and telemetry interceptors, so a refused call never reaches them; a
 * locally refused call still maps to an [ApiError.Http] (426, `app_update_required`) like the
 * server's own answer.
 */
class AppUpdateInterceptor(
    private val gate: AppUpdateGate,
    private val onlyOrigin: HttpUrl? = null,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (onlyOrigin != null && !request.url.hasOriginOf(onlyOrigin)) return chain.proceed(request)
        gate.required.value?.let { return refusedLocally(request, it) }

        val response = chain.proceed(request)
        if (response.code == UPDATE_REQUIRED_STATUS) {
            val envelope = parseEnvelope(response)
            if (envelope?.code == UPDATE_REQUIRED_CODE) gate.trip(UpdateRequired(envelope.readableMessage))
        }
        return response
    }

    private fun refusedLocally(request: Request, update: UpdateRequired): Response {
        val body = envelopeAdapter.toJson(ApiErrorEnvelope(UPDATE_REQUIRED_CODE, update.message, null))
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(UPDATE_REQUIRED_STATUS)
            .message("Upgrade Required")
            .body(body.toResponseBody(JSON))
            .build()
    }

    private fun parseEnvelope(response: Response): ApiErrorEnvelope? =
        try {
            envelopeAdapter.fromJson(response.peekBody(ENVELOPE_PEEK_BYTES).string())
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // JsonDataException: a 426 whose body isn't the envelope.
            null
        }

    private companion object {
        // The envelope is a codegen class, so a plain Moshi reads it.
        val envelopeAdapter = Moshi.Builder().build().adapter(ApiErrorEnvelope::class.java)
        val JSON = "application/json".toMediaType()
        const val ENVELOPE_PEEK_BYTES = 4096L
    }
}

const val UPDATE_REQUIRED_STATUS = 426

/** The backend's `MinimumAppVersionFilter.CODE`. */
const val UPDATE_REQUIRED_CODE = "app_update_required"

/**
 * Shown when a refusal carries no message; iOS uses the same sentence (CLI-11). It opens as the
 * server's own message does, and doesn't name the product, whose name is spelled two ways.
 */
const val UPDATE_REQUIRED_MESSAGE =
    "This version of the app is no longer supported. Update to the latest version to keep using it."
