package com.flykpicks.android.image

import coil3.Extras
import coil3.getOrDefault
import coil3.network.NetworkClient
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// Catalog images (a title's poster and its backdrop) load from the CDN, at the absolute
// `posterUrl` and `backdropUrl` every catalog item and library title carries, with no token. The
// API has no image route: the poster route went with DEP-24, the detail image with CAT-04
// (2026-12-13). A null URL means the provider has no image, and the view shows its placeholder.

/** Marks an image request as a catalog image, so [CatalogImageNetworkClient] retries a 403. */
fun ImageRequest.Builder.catalogImageRetries(): ImageRequest.Builder = apply {
    extras[catalogImageKey] = true
}

internal val catalogImageKey = Extras.Key(default = false)

/** Every retry answered 403: the image isn't on the CDN yet. The view loads it again when it next appears. */
class CatalogImageNotReadyException(url: String) : IOException("Catalog image not copied yet: $url")

/**
 * The server hands out an image's URL before the image is copied to the CDN, so a new title's
 * first viewer can get a 403 (DEC-13, CAT-10). For requests marked with [catalogImageRetries],
 * a 403 is asked again after 1 s, 2 s and 4 s; when the last one is a 403 too, the load fails
 * with [CatalogImageNotReadyException].
 *
 * A 403 never reaches Coil's fetcher, so it is never cached, and the next request asks the CDN
 * again (which caches no 403 either). Other statuses go to the fetcher as they are: an error
 * fails the load at once, uncached. Waits are coroutine delays, so an image that leaves the
 * screen cancels cleanly.
 */
class CatalogImageNetworkClient(
    private val delegate: NetworkClient,
    private val retryDelays: List<Duration> = DEFAULT_RETRY_DELAYS,
) : NetworkClient {

    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (response: NetworkResponse) -> T,
    ): T {
        if (!request.extras.getOrDefault(catalogImageKey)) return delegate.executeRequest(request, block)

        var retries = 0
        while (true) {
            val attempt = delegate.executeRequest(request) { response ->
                if (response.code == NOT_YET_COPIED) Attempt.NotReady else Attempt.Done(block(response))
            }
            when (attempt) {
                is Attempt.Done -> return attempt.value
                Attempt.NotReady -> {
                    if (retries == retryDelays.size) throw CatalogImageNotReadyException(request.url)
                    delay(retryDelays[retries++])
                }
            }
        }
    }

    private sealed interface Attempt<out T> {
        data class Done<T>(val value: T) : Attempt<T>
        data object NotReady : Attempt<Nothing>
    }

    companion object {
        /** The DEC-13 default; the timings aren't part of the decision. */
        val DEFAULT_RETRY_DELAYS = listOf(1.seconds, 2.seconds, 4.seconds)

        /** What the CDN answers for an object its storage doesn't have yet. */
        private const val NOT_YET_COPIED = 403
    }
}
