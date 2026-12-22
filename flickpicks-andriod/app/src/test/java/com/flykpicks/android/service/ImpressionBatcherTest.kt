package com.flykpicks.android.service

import com.flykpicks.android.BuildConfig
import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.TelemetrySession
import com.flykpicks.android.api.endpoints.ImpressionsPayload
import com.flykpicks.android.api.endpoints.ImpressionsRow
import com.flykpicks.android.api.endpoints.TelemetryApi
import com.flykpicks.android.store.TokenStore
import com.flykpicks.android.testing.FIXED_NOW
import com.flykpicks.android.testing.InMemorySecureStore
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestClock
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.status
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

private const val IMPRESSIONS_PATH = "v1/telemetry/impressions"

/** Batching, retries and switching off, over a scripted API on virtual time; then the wire format. */
@OptIn(ExperimentalCoroutinesApi::class)
class ImpressionBatcherTest {

    /** Records each batch and its session; [outcomes] scripts the answers in order (null = 202). */
    private class FakeTelemetryApi : TelemetryApi {
        val batches = mutableListOf<List<ImpressionsRow>>()
        val sessions = mutableListOf<String>()
        val outcomes = ArrayDeque<Throwable?>()

        override suspend fun postImpressions(session: String, body: ImpressionsPayload) {
            batches += body.rows
            sessions += session
            outcomes.removeFirstOrNull()?.let { throw it }
        }
    }

    private val api = FakeTelemetryApi()
    private val scope = TestScope()
    private val tokens = TokenStore(InMemorySecureStore()).apply { save("access", "refresh", "user-1") }
    private val telemetry = TelemetrySession(TestClock())
    private val batcher = ImpressionBatcher(TelemetryService(api), tokens, telemetry, scope)

    private fun row(n: Int) = RowImpression(
        eventId = "E$n",
        source = "recommendation.popularMovies",
        seenAt = Instant.parse("2026-10-16T12:00:00.750Z"),
        itemIds = listOf("m$n"),
        scrollDepth = 2,
        dwellMs = 1500,
    )

    private fun record(range: IntRange) = range.forEach { batcher.record(row(it)) }

    private fun sentIds(batch: Int) = api.batches[batch].map { it.eventId }

    private fun flush() {
        batcher.flush()
        scope.runCurrent()
    }

    private val offline = ApiError.NetworkUnavailable
    private val switchedOff = ApiError.Http(404, "Telemetry impressions endpoint is not enabled", "not_found")

    // MARK: When batches go

    @Test
    fun rowsWait_thenGoTogether_thirtySecondsAfterTheFirst() {
        batcher.record(row(1))
        scope.advanceTimeBy(20.seconds)
        batcher.record(row(2))
        scope.advanceTimeBy(9.seconds)
        scope.runCurrent()
        assertTrue(api.batches.isEmpty())

        scope.advanceTimeBy(1.seconds)
        scope.runCurrent()

        assertEquals(listOf("E1", "E2"), sentIds(0))
    }

    @Test
    fun fiftyRows_goAtOnce_andTheNextWaitsForItsOwnTimer() {
        record(1..50)
        scope.runCurrent()
        assertEquals(50, api.batches.single().size)

        batcher.record(row(51))
        scope.runCurrent()
        assertEquals(1, api.batches.size)
        scope.advanceTimeBy(31.seconds)
        assertEquals(listOf("E51"), sentIds(1))
    }

    @Test
    fun flushing_sendsAtOnce_andStopsTheTimer() {
        batcher.record(row(1))
        flush()
        assertEquals(listOf("E1"), sentIds(0))

        scope.advanceTimeBy(31.seconds)
        assertEquals("nothing left for the timer", 1, api.batches.size)
    }

    @Test
    fun withNothingWaiting_aFlushSendsNothing() {
        flush()
        assertTrue(api.batches.isEmpty())
    }

    @Test
    fun aRow_isSentAsSeen_withEveryTitle() {
        val ids = (1..25).map { "m$it" }
        batcher.record(row(1).copy(itemIds = ids, dwellMs = 3_400))
        flush()

        val sent = api.batches.single().single()
        assertEquals(
            ImpressionsRow("E1", "recommendation.popularMovies", "2026-10-16T12:00:00Z", ids, scrollDepth = 2, dwellMs = 3_400),
            sent,
        )
    }

    // MARK: Failures

    @Test
    fun aFailedBatch_goesOnceMoreWithTheNext_keepingItsEventIds() {
        api.outcomes += offline
        record(1..2)
        flush()

        batcher.record(row(3))
        flush()

        assertEquals(listOf("E1", "E2"), sentIds(0))
        assertEquals(listOf("E1", "E2", "E3"), sentIds(1))
    }

    @Test
    fun aBatchThatFailsTwice_isDropped() {
        api.outcomes += listOf(offline, offline)
        batcher.record(row(1))
        flush()
        batcher.record(row(2))
        flush()

        batcher.record(row(3))
        flush()

        assertEquals(listOf("E1", "E2"), sentIds(1))
        assertEquals("E1 has had its retry; E2 gets its own", listOf("E2", "E3"), sentIds(2))
    }

    @Test
    fun afterAFailure_newRowsWaitForTheTimer_ratherThanSendingOneByOne() {
        api.outcomes += offline
        record(1..50)
        scope.runCurrent()

        record(51..53)
        scope.runCurrent()

        assertEquals("only the first fifty went at once", 1, api.batches.size)
        scope.advanceTimeBy(31.seconds)
        assertEquals(53, api.batches[1].size)
    }

    @Test
    fun atMostTwoHundredWait_theOldestGoFirst() {
        api.outcomes += offline
        record(1..50)
        scope.runCurrent()
        // 50 waiting for their retry, then 160 more: 10 too many, taken from the retry.
        record(51..210)
        flush()

        val sent = sentIds(1)
        assertEquals(200, sent.size)
        assertEquals("E11", sent.first())
        assertEquals("E210", sent.last())
    }

    @Test
    fun aNotFound_switchesImpressionsOffForTheRestOfTheLaunch() {
        api.outcomes += switchedOff
        batcher.record(row(1))
        flush()

        batcher.record(row(2))
        flush()
        scope.advanceTimeBy(31.seconds)

        assertEquals("never retried, and nothing more collected", 1, api.batches.size)
    }

    // MARK: Whose rows

    @Test
    fun whileSignedOut_nothingIsKept() {
        tokens.clear()
        batcher.record(row(1))
        flush()
        assertTrue(api.batches.isEmpty())
    }

    @Test
    fun aChangeOfSession_dropsWhatsWaiting_andTheRetry() {
        api.outcomes += offline
        batcher.record(row(1))
        flush()
        batcher.record(row(2))

        batcher.reset()
        batcher.record(row(3))
        flush()

        assertEquals(listOf("E3"), sentIds(1))
    }

    @Test
    fun aBatchThatFailsAfterTheSessionChanged_isNotRetriedForTheNextAccount() {
        val held = CompletableDeferred<Unit>()
        val slowApi = object : TelemetryApi {
            val batches = mutableListOf<List<String>>()
            override suspend fun postImpressions(session: String, body: ImpressionsPayload) {
                batches += body.rows.map { it.eventId }
                if (batches.size == 1) {
                    held.await()
                    throw offline
                }
            }
        }
        val batcher = ImpressionBatcher(TelemetryService(slowApi), tokens, telemetry, scope)
        batcher.record(row(1))
        batcher.flush()
        scope.runCurrent()

        batcher.reset()
        held.complete(Unit)
        scope.runCurrent()
        batcher.record(row(2))
        batcher.flush()
        scope.runCurrent()

        assertEquals(listOf("E2"), slowApi.batches[1])
    }

    // MARK: Which session

    @Test
    fun rowsSeenBeforeANewVisit_areSentUnderTheirOwnSession_thenTheNewRows() {
        api.outcomes += offline
        batcher.record(row(1))
        flush()
        val firstVisit = telemetry.sessionId

        telemetry.reset()
        batcher.record(row(2))
        flush()

        assertEquals(listOf(firstVisit, firstVisit, telemetry.sessionId), api.sessions)
        assertEquals(listOf("E1"), sentIds(1))
        assertEquals(listOf("E2"), sentIds(2))
    }

    @Test
    fun whenOneSessionsBatchFails_onlyItsRowsAreKept() {
        api.outcomes += listOf(offline, offline, offline)
        batcher.record(row(1))
        flush()
        telemetry.reset()
        batcher.record(row(2))

        // E1's retry fails again and is dropped; E2's first try fails and is kept.
        flush()
        flush()

        assertEquals(listOf(listOf("E1"), listOf("E1"), listOf("E2"), listOf("E2")), api.batches.map { b -> b.map { it.eventId } })
    }

    // MARK: On the wire

    @Test
    fun aBatch_isPostedWithTheSessionHeaders_andA404SwitchesOff() {
        val routes = Routes()
        val server = MockWebServer().apply { dispatcher = routes; start() }
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val net = TestNetwork(server).apply { signIn() }
            val batcher = ImpressionBatcher(TelemetryService(net.api()), net.tokenStore, net.telemetry, appScope)
            routes.on(IMPRESSIONS_PATH, status(202), errorJson(404, "not_found", "Telemetry impressions endpoint is not enabled"))

            batcher.record(row(1).copy(itemIds = listOf("m1", "m2"), scrollDepth = 3))
            runBlocking { batcher.flush().join() }

            val request = routes.requestsTo(IMPRESSIONS_PATH).single()
            assertEquals("POST", request.method)
            assertEquals("Bearer access-1", request.headers["Authorization"])
            assertEquals(net.telemetry.sessionId, request.headers["X-Flyk-Session"])
            assertEquals("the batch's send time, the server's skew reference", FIXED_NOW.toString(), request.headers["X-Flyk-Client-Ts"])
            assertEquals("android", request.headers["X-Flyk-Platform"])
            assertEquals(BuildConfig.VERSION_NAME, request.headers["X-Flyk-App-Version"])
            assertEquals(
                """{"rows":[{"eventId":"E1","source":"recommendation.popularMovies","clientTs":"2026-10-16T12:00:00Z",""" +
                    """"itemIds":["m1","m2"],"scrollDepth":3,"dwellMs":1500}]}""",
                request.body!!.utf8(),
            )

            batcher.record(row(2))
            runBlocking { batcher.flush().join() }
            batcher.record(row(3))
            runBlocking { batcher.flush().join() }
            assertEquals(2, routes.requestsTo(IMPRESSIONS_PATH).size)
        } finally {
            appScope.cancel()
            server.close()
        }
    }

    @Test
    fun aRowFromAnEarlierSession_goesOutWithThatSessionsHeader() {
        val routes = Routes()
        val server = MockWebServer().apply { dispatcher = routes; start() }
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val net = TestNetwork(server).apply { signIn() }
            val batcher = ImpressionBatcher(TelemetryService(net.api()), net.tokenStore, net.telemetry, appScope)
            routes.on(IMPRESSIONS_PATH, status(202))
            val earlier = net.telemetry.sessionId

            batcher.record(row(1))
            net.telemetry.reset()
            runBlocking { batcher.flush().join() }

            assertEquals(earlier, routes.requestsTo(IMPRESSIONS_PATH).single().headers["X-Flyk-Session"])
        } finally {
            appScope.cancel()
            server.close()
        }
    }
}
