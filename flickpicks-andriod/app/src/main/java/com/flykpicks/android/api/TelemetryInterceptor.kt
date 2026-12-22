package com.flykpicks.android.api

import com.flykpicks.android.BuildConfig
import com.flykpicks.android.store.PerUserState
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The `X-Flyk-Session` id, sent with every content request (blueprint §13.1, iOS `TelemetrySession`).
 * One per visit (backend DEC-20): a new id at launch, when the app comes back after [IDLE_TIMEOUT]
 * or more in the background, and whenever the session changes hands (sign-in, sign-out), so a
 * session never spans two accounts. A shorter trip out of the app, such as fetching an MFA code
 * from email, stays in the same session.
 */
@Singleton
class TelemetrySession @Inject constructor(private val clock: Clock) : PerUserState {
    @Volatile
    var sessionId: String = newId()
        private set

    // Guarded by `this`. Null while in the foreground.
    private var backgroundedAt: Instant? = null

    /** The app left the screen (`ProcessLifecycleOwner` stopped). */
    fun onBackground() {
        synchronized(this) { backgroundedAt = clock.instant() }
    }

    /** The app is back on screen; a new visit if it was away for [IDLE_TIMEOUT] or more. */
    fun onForeground() {
        synchronized(this) {
            val since = backgroundedAt ?: return
            backgroundedAt = null
            if (Duration.between(since, clock.instant()) >= IDLE_TIMEOUT) sessionId = newId()
        }
    }

    override fun reset() {
        sessionId = newId()
    }

    /** `X-Flyk-App-Version`: lets the server split its numbers by release. */
    val appVersion: String get() = BuildConfig.VERSION_NAME

    /** ISO-8601 instant with second precision, e.g. `2026-10-07T21:12:43Z`. */
    fun clientTs(): String = clock.instant().truncatedTo(ChronoUnit.SECONDS).toString()

    companion object {
        /** How long in the background ends a visit; Firebase Analytics' default too. */
        val IDLE_TIMEOUT: Duration = Duration.ofMinutes(30)

        // Uppercase to match the iOS `UUID().uuidString` format.
        private fun newId() = UUID.randomUUID().toString().uppercase(Locale.ROOT)
    }
}

/**
 * Adds `X-Flyk-Session` / `X-Flyk-Client-Ts` to every request (blueprint §7.2), with
 * `X-Flyk-Platform` / `X-Flyk-App-Version`, which iOS doesn't send (ios-gaps.md G51). With
 * [onlyOrigin] set, other origins (the CDN's posters and backdrops) never get them. A request that
 * already names its session keeps it: impressions seen in an earlier session are sent under that one.
 */
class TelemetryInterceptor(
    private val session: TelemetrySession,
    private val onlyOrigin: HttpUrl? = null,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (onlyOrigin != null && !request.url.hasOriginOf(onlyOrigin)) return chain.proceed(request)
        return chain.proceed(
            request.newBuilder()
                .header(SESSION_HEADER, request.header(SESSION_HEADER) ?: session.sessionId)
                .header(CLIENT_TS_HEADER, session.clientTs())
                .header(PLATFORM_HEADER, PLATFORM)
                .header(APP_VERSION_HEADER, session.appVersion)
                .build(),
        )
    }

    companion object {
        const val SESSION_HEADER = "X-Flyk-Session"
        const val CLIENT_TS_HEADER = "X-Flyk-Client-Ts"
        const val PLATFORM_HEADER = "X-Flyk-Platform"
        const val APP_VERSION_HEADER = "X-Flyk-App-Version"

        /** The backend's value for this app (its `RegistrationContext`: "ios" | "web" | "android"). */
        const val PLATFORM = "android"
    }
}
