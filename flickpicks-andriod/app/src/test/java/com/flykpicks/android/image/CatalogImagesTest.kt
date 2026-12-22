package com.flykpicks.android.image

import coil3.Extras
import coil3.network.NetworkClient
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** CAT-10: a catalog image not on the CDN yet answers 403, and is asked for again. */
class CatalogImagesTest {

    private val backdrop = NetworkRequest(
        url = "https://cdn.flick-picks.com/backdrops/w1280/def.jpg",
        extras = Extras.Builder().set(catalogImageKey, true).build(),
    )

    @Test
    fun aForbiddenImage_isAskedAgainAfter1And2Seconds_untilItArrives() = runTest {
        val cdn = FakeNetworkClient(403, 403, 200)

        val result = CatalogImageNetworkClient(cdn).executeRequest(backdrop) { it.code }

        assertEquals(200, result)
        assertEquals(3, cdn.calls)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun stillForbidden_afterRetriesAt1_2And4Seconds_failsAsNotReady_withoutReachingTheFetcher() = runTest {
        val cdn = FakeNetworkClient(403, 403, 403, 403)
        var fetcherSawResponse = false

        val error = runCatching {
            CatalogImageNetworkClient(cdn).executeRequest(backdrop) { fetcherSawResponse = true }
        }.exceptionOrNull()

        assertEquals(CatalogImageNotReadyException::class.java, error?.javaClass)
        assertEquals(4, cdn.calls)
        assertEquals(7_000L, currentTime)
        assertFalse("a 403 must never be cached", fetcherSawResponse)
    }

    @Test
    fun theNextLoad_asksTheCdnAgain() = runTest {
        val cdn = FakeNetworkClient(403, 403, 403, 403, 200)
        val client = CatalogImageNetworkClient(cdn)

        runCatching { client.executeRequest(backdrop) { it.code } }
        val result = client.executeRequest(backdrop) { it.code }

        assertEquals(200, result)
        assertEquals(5, cdn.calls)
    }

    @Test
    fun otherStatuses_goStraightToTheFetcher() = runTest {
        // The old backfill protocol's 202 and 204, and the old poster route's 404, are retried no more.
        for (code in listOf(202, 204, 404, 500)) {
            val cdn = FakeNetworkClient(code)

            val result = CatalogImageNetworkClient(cdn).executeRequest(backdrop) { it.code }

            assertEquals(code, result)
            assertEquals(1, cdn.calls)
        }
        assertEquals(0L, currentTime)
    }

    @Test
    fun requestsNotMarkedAsCatalogImages_areNeverRetried() = runTest {
        val server = FakeNetworkClient(403)

        val result = CatalogImageNetworkClient(server).executeRequest(NetworkRequest("https://cdn/avatar.jpg")) { it.code }

        assertEquals(403, result)
        assertEquals(1, server.calls)
        assertEquals(0L, currentTime)
    }

    /** Answers each call with the next status code. */
    private class FakeNetworkClient(private vararg val codes: Int) : NetworkClient {
        var calls = 0
            private set

        override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (NetworkResponse) -> T): T =
            block(NetworkResponse(code = codes[calls++]))
    }
}
