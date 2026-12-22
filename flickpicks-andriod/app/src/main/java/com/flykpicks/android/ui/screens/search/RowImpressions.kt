package com.flykpicks.android.ui.screens.search

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import com.flykpicks.android.service.RowImpression
import com.flykpicks.android.store.RecommendationSection
import com.flykpicks.android.store.RecommendationsState
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.UUID

/** A Discover row on screen: its titles, and the furthest one shown. */
data class RowSighting(val itemIds: List<String>, val furthestIndex: Int)

/**
 * Turns what the Discover feed shows into row-views (iOS `RecommendationRow`'s impression state,
 * backend `IOS_TELEMETRY_INTEGRATION.md` §5.1). A row's view starts when it comes on screen with
 * its titles and ends when it leaves, when its titles change (a refresh is a new view), or when
 * the feed stops showing: another screen, search results, the app in the background. Each ended
 * view goes to [record] with the furthest title reached and how long it was on screen. "On screen"
 * means at least half shown, for the row and for each title in it (backend DEC-20).
 *
 * iOS used to keep a view open in the background, so a row left on screen overnight reported a
 * night of dwell (ios-gaps.md G50); since DEC-20 it ends the view there too.
 *
 * Main thread only.
 */
class RowImpressionTracker(private val clock: Clock, private val record: (RowImpression) -> Unit) {

    private class View(val eventId: String, val itemIds: List<String>, val startedAt: Instant, var depth: Int)

    private val views = LinkedHashMap<String, View>()

    /** [inView]: each row now on screen, by `X-Flyk-Source`. Empty when the feed isn't showing. */
    fun observe(inView: Map<String, RowSighting>) {
        val now = clock.instant()
        val ended = views.filter { (source, view) -> inView[source]?.itemIds != view.itemIds }
        for ((source, view) in ended) {
            views.remove(source)
            record(
                RowImpression(
                    eventId = view.eventId,
                    source = source,
                    seenAt = view.startedAt,
                    itemIds = view.itemIds,
                    scrollDepth = view.depth,
                    dwellMs = Duration.between(view.startedAt, now).toMillis(),
                ),
            )
        }
        for ((source, sighting) in inView) {
            val view = views[source]
            if (view == null) {
                // Uppercase like iOS's `UUID().uuidString`.
                views[source] = View(UUID.randomUUID().toString().uppercase(Locale.ROOT), sighting.itemIds, now, sighting.furthestIndex)
            } else {
                view.depth = maxOf(view.depth, sighting.furthestIndex)
            }
        }
    }

    /** Ends every open view. */
    fun endAll() = observe(emptyMap())
}

/** How much of an item must be on screen to count as seen: a row, or a poster within it. */
internal const val MIN_SHOWN_FRACTION = 0.5f

/** The share of an item of [size] at [offset] that lies within the viewport. */
internal fun shownFraction(offset: Int, size: Int, viewportStart: Int, viewportEnd: Int): Float {
    if (size <= 0) return 0f
    val shown = minOf(viewportEnd, offset + size) - maxOf(viewportStart, offset)
    return shown.coerceAtLeast(0).toFloat() / size
}

private fun LazyListLayoutInfo.isShown(item: LazyListItemInfo) =
    shownFraction(item.offset, item.size, viewportStartOffset, viewportEndOffset) >= MIN_SHOWN_FRACTION

/** The furthest item at least half on screen, or null when none is. */
internal fun LazyListLayoutInfo.furthestShownIndex(): Int? = visibleItemsInfo.filter(::isShown).maxOfOrNull { it.index }

/**
 * The rows of the Discover feed whose layout is [feed] that are at least half on screen with
 * their titles, and how far into each the user has scrolled. [row] is each row's poster list, if
 * it has one; its items are keyed by [RecommendationSection.name].
 */
internal fun rowsInView(
    feed: LazyListLayoutInfo,
    row: (RecommendationSection) -> LazyListLayoutInfo?,
    recommendations: RecommendationsState,
): Map<String, RowSighting> = buildMap {
    for (item in feed.visibleItemsInfo) {
        if (!feed.isShown(item)) continue
        val section = RecommendationSection.entries.firstOrNull { it.name == item.key } ?: continue
        val titles = recommendations.section(section).items
        if (titles.isEmpty()) continue
        val furthest = row(section)?.furthestShownIndex() ?: continue
        put(section.source, RowSighting(titles.map { it.flyksId }, furthest))
    }
}
