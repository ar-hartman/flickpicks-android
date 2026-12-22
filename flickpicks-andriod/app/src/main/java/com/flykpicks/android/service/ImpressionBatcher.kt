package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.TelemetrySession
import com.flykpicks.android.api.endpoints.ImpressionsRow
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.store.PerUserState
import com.flykpicks.android.store.TokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/** One row-view (iOS `RowImpression`): a Discover row was on screen with these titles. */
data class RowImpression(
    /** The server's dedupe key; the same on a retry. */
    val eventId: String,
    /** The row's `X-Flyk-Source`. */
    val source: String,
    /** When the row came into view. */
    val seenAt: Instant,
    /** Every title in the row, in display order. The server keeps 20 and counts them all. */
    val itemIds: List<String>,
    /** 0-based index of the furthest title the user reached. */
    val scrollDepth: Int,
    val dwellMs: Long,
)

/**
 * Collects row-views and posts them to `/v1/telemetry/impressions` in batches (iOS
 * `ImpressionBatcher`, backend `IOS_TELEMETRY_INTEGRATION.md` §5): when 50 are waiting, 30 seconds
 * after the first one waits, and whenever [flush] is called (leaving Discover, the app going to
 * the background).
 *
 * The server answers 202 to anything it gets, so a failure is the network or the server being
 * down: the rows go once more with the next batch, keeping their event ids, and are dropped if
 * that fails too. At most [MAX_PENDING] wait; the oldest go first (iOS re-sends everything,
 * forever: ios-gaps.md G4). A 404 means impressions are switched off: nothing more is collected
 * until the app is next launched.
 *
 * Rows belong to whoever was signed in when they were seen, so nothing is kept while signed out
 * and a change of account drops what's waiting. Each row also keeps the telemetry session it was
 * seen in: one that waits past the start of a new visit (DEC-20) is still sent under its own.
 */
@Singleton
class ImpressionBatcher @Inject constructor(
    private val service: TelemetryService,
    private val tokenStore: TokenStore,
    private val session: TelemetrySession,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    private class Pending(val sessionId: String, val impression: RowImpression)

    // Guarded by `lock`.
    private val lock = Any()
    private var fresh = ArrayList<Pending>()
    private var retrying = emptyList<Pending>()
    private var disabled = false
    private var timer: Job? = null
    private var generation = 0

    // One batch on the wire at a time, so a retry can't overtake the first attempt.
    private val sending = Mutex()

    fun record(impression: RowImpression) {
        val full = synchronized(lock) {
            if (disabled || tokenStore.userId() == null) return
            if (fresh.size + retrying.size >= MAX_PENDING) {
                if (retrying.isNotEmpty()) retrying = retrying.drop(1) else fresh.removeAt(0)
            }
            fresh += Pending(session.sessionId, impression)
            // Exactly at the threshold: the rows after it ride with that flush or the next.
            fresh.size == FLUSH_AT
        }
        if (full) flush() else startTimer()
    }

    /** Sends what's waiting now. Runs in the application scope, so leaving a screen can't cut it short. */
    fun flush(): Job {
        synchronized(lock) {
            timer?.cancel()
            timer = null
        }
        return scope.launch { send() }
    }

    override fun reset() {
        synchronized(lock) {
            generation++
            fresh = ArrayList()
            retrying = emptyList()
            timer?.cancel()
            timer = null
        }
    }

    private fun startTimer() {
        synchronized(lock) {
            if (timer != null) return
            timer = scope.launch {
                delay(FLUSH_AFTER)
                synchronized(lock) { timer = null }
                send()
            }
        }
    }

    private suspend fun send() = sending.withLock {
        val (firstTry, secondTry, ticket) = synchronized(lock) {
            if (disabled) return@withLock
            val batch = Triple(fresh, retrying, generation)
            fresh = ArrayList()
            retrying = emptyList()
            batch
        }
        if (firstTry.isEmpty() && secondTry.isEmpty()) return@withLock
        val onSecondTry = secondTry.toHashSet()
        val failed = ArrayList<Pending>()
        // One post per session the rows were seen in, oldest first. Nearly always just one.
        for ((sessionId, rows) in (secondTry + firstTry).groupBy { it.sessionId }) {
            try {
                service.postImpressions(sessionId, rows.map { it.impression.toRow() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiError.Http && e.status == 404) {
                    switchOff()
                    return@withLock
                }
                failed += rows.filterNot { it in onSecondTry }
            }
        }
        if (failed.isNotEmpty()) keepForRetry(failed, ticket)
    }

    // Rows on their second try are dropped; a newer account's rows aren't mixed with these.
    private fun keepForRetry(rows: List<Pending>, ticket: Int) {
        synchronized(lock) {
            if (ticket != generation) return
            val room = (MAX_PENDING - fresh.size).coerceAtLeast(0)
            retrying = rows.takeLast(room)
        }
    }

    private fun switchOff() {
        synchronized(lock) {
            disabled = true
            fresh = ArrayList()
            retrying = emptyList()
            timer?.cancel()
            timer = null
        }
    }

    private fun RowImpression.toRow() = ImpressionsRow(
        eventId = eventId,
        source = source,
        // Seconds, like the batch's X-Flyk-Client-Ts: the server shifts each row by the batch's
        // clock skew, and a row stamped finer than the batch could land after its arrival.
        clientTs = seenAt.truncatedTo(ChronoUnit.SECONDS).toString(),
        itemIds = itemIds,
        scrollDepth = scrollDepth,
        dwellMs = dwellMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
    )

    companion object {
        const val FLUSH_AT = 50
        val FLUSH_AFTER = 30.seconds

        /** The most rows the server takes in one batch; it truncates the rest. */
        const val MAX_PENDING = 200
    }
}
