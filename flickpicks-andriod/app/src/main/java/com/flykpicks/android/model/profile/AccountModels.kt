package com.flykpicks.android.model.profile

import com.squareup.moshi.JsonClass

// MARK: Notification preferences

/**
 * Backend EP-069/070. The server lists only the categories it serves, in its own order: while
 * the marketplace is off that's LIBRARY_REMINDERS and PROMOTIONS (DEC-11). Show the list as it
 * comes; don't add categories it leaves out.
 */
@JsonClass(generateAdapter = true)
data class NotificationPreferencesDTO(
    /**
     * The master switch (CLI-50, as iOS CLI-17). Off, no push of any category is sent, and each
     * category keeps its own flags for when it comes back on.
     */
    val pushEnabled: Boolean,
    val categories: List<NotificationCategoryDTO>,
)

@JsonClass(generateAdapter = true)
data class NotificationCategoryDTO(
    val category: String,
    val push: Boolean,
    val email: Boolean,
) {
    val displayName: String get() = NotificationCategory.displayName(category)

    /**
     * The line under the category's name, iOS's wording. Promotions says what it sends and that
     * it's opt-in: promotional pushes go only to users who turned them on, and this switch is
     * where they turn them off (App Review 4.5.4 on iOS; the same promise here).
     */
    val explanation: String?
        get() = when (category) {
            NotificationCategory.PROMOTIONS -> "News and offers from us. Off unless you turn it on, and you can turn it off here at any time."
            else -> null
        }
}

/**
 * EP-070's body. A field left out is left as it is (Moshi omits nulls), so each change sends only
 * the switch that moved: the master switch alone, or one category's `push` or `email` alone.
 */
@JsonClass(generateAdapter = true)
data class UpdateNotificationPreferenceRequest(
    val pushEnabled: Boolean? = null,
    val category: String? = null,
    val push: Boolean? = null,
    val email: Boolean? = null,
)

// MARK: Push devices

/**
 * EP-084's body. [token] is the FCM registration token. Android sends no `apnsEnvironment`: the
 * server refuses one on ANDROID.
 */
@JsonClass(generateAdapter = true)
data class RegisterPushDeviceRequest(
    val platform: String,
    val token: String,
    val appVersion: String?,
)

/** EP-084's answer. The token itself is never sent back. */
@JsonClass(generateAdapter = true)
data class PushDeviceDTO(
    val id: String,
    val platform: String? = null,
    val appVersion: String? = null,
    val registeredAt: String? = null,
    val lastSeenAt: String? = null,
    val current: Boolean = false,
)

/**
 * EP-087's answer. [sendingEnabled] false: this server sends no pushes at all, so nothing was
 * tried. [delivered] counts installs FCM accepted the push for, which isn't proof it was shown.
 * [removed] counts installs whose token FCM refused as dead; the server deleted them.
 */
@JsonClass(generateAdapter = true)
data class PushTestResultDTO(
    val sendingEnabled: Boolean,
    val devices: Int,
    val delivered: Int,
    val removed: Int,
    val failed: Int,
)

/**
 * Categories iOS recognizes, the backend's `NotificationCategory` enum exactly (iOS's open
 * question DC-016); it refuses any other with 400.
 */
object NotificationCategory {
    const val ORDER_UPDATES = "ORDER_UPDATES"
    const val PRICE_DROPS = "PRICE_DROPS"
    const val NEW_LISTINGS = "NEW_LISTINGS"
    const val LIBRARY_REMINDERS = "LIBRARY_REMINDERS"
    const val PROMOTIONS = "PROMOTIONS"

    /** A category's name as the settings screen and its notification channel show it. */
    fun displayName(category: String): String = when (category) {
        ORDER_UPDATES -> "Order Updates"
        PRICE_DROPS -> "Price Drops"
        NEW_LISTINGS -> "New Listings"
        LIBRARY_REMINDERS -> "Library Reminders"
        PROMOTIONS -> "Promotions"
        else -> category.split('_').joinToString(" ") { word ->
            word.lowercase().replaceFirstChar(Char::uppercaseChar)
        }
    }
}

// MARK: Seller

/**
 * Backend EP-075 (`SellerDashboardService`). [totalSales] is the seller's completed orders,
 * [averageRating] 0 until rated, [revenue] the delivered and completed orders of
 * [revenuePeriod] (`last_30_days`, the only period), [recentReviews] the latest five.
 */
@JsonClass(generateAdapter = true)
data class SellerDashboardDTO(
    val totalSales: Int,
    val activeListings: Int,
    val averageRating: Double,
    val revenue: Double,
    val revenuePeriod: String?,
    val recentReviews: List<SellerReviewDTO> = emptyList(),
) {
    val revenueLabel: String get() = if (revenuePeriod == REVENUE_LAST_30_DAYS) "Revenue · 30 days" else "Revenue"

    /** Ratings run 1–5, so 0 means none yet. */
    val hasRating: Boolean get() = averageRating > 0

    companion object {
        const val REVENUE_LAST_30_DAYS = "last_30_days"
    }
}

/** A review's [date] is a bare day (`2026-05-19`); a review may lack a name, comment or date. */
@JsonClass(generateAdapter = true)
data class SellerReviewDTO(
    val id: String,
    val buyerName: String?,
    val rating: Int,
    val comment: String?,
    val date: String?,
)

/** Declared on iOS but no endpoint returns it yet. */
@JsonClass(generateAdapter = true)
data class ListingDTO(
    val id: String,
    val itemTitle: String,
    val itemThumbnailUrl: String?,
    val mediaFormat: String,
    val condition: String,
    val price: Double,
    val status: String,
    val listedDate: String,
)

// MARK: Collection insights

/**
 * EP-088 `GET /v1/users/me/collection/insights` (PROD-02, SCHEMAS §7 `CollectionInsightsResponse`):
 * what the caller's library says about it, worked out on the server (DEC-16), so the app computes
 * nothing. An item is one physical copy; a title is one movie or series. Lists come sorted, most
 * first, except [decades], oldest first.
 *
 * CLI-38. Tokens ([FormatCount.format], [EditionCount.edition], [ValuableCopy.condition]) stay
 * strings, so a value the app has no case for (`UNKNOWN` today) shows as a row rather than failing
 * the screen. A list the server leaves out reads as empty: [themes] and [labelLines] came with
 * Phase 2, after the rest.
 */
@JsonClass(generateAdapter = true)
data class CollectionInsightsResponse(
    val titles: Int,
    val movies: Int,
    val series: Int,
    val items: Int,
    val value: InsightsValue = InsightsValue(0, null),
    val formats: List<FormatCount> = emptyList(),
    val editions: List<EditionCount> = emptyList(),
    val labels: List<LabelCount> = emptyList(),
    val genres: List<GenreCount> = emptyList(),
    val decades: List<DecadeCount> = emptyList(),
    val franchises: List<FranchiseProgress> = emptyList(),
    /** Published themes admins wrote that the caller owns enough of. Empty until admins publish one. */
    val themes: List<ThemeProgress> = emptyList(),
    /** The same for label lines, which count only copies from given labels. */
    val labelLines: List<ThemeProgress> = emptyList(),
    val studios: List<StudioCount> = emptyList(),
    val directors: List<DirectorCount> = emptyList(),
    val mostValuable: List<ValuableCopy> = emptyList(),
    val pending: InsightsPending = InsightsPending(0, 0),
)

/** Real appraisals only; [total] is null, not 0, when no item has one (today, every account). */
@JsonClass(generateAdapter = true)
data class InsightsValue(val appraisedItems: Int, val total: Double?)

/** [format] is a `MediaFormat` token, `UNKNOWN` included. */
@JsonClass(generateAdapter = true)
data class FormatCount(val format: String, val items: Int)

/** [edition] is an `EditionTag` name (EP-093). A copy counts under each of its tags. */
@JsonClass(generateAdapter = true)
data class EditionCount(val edition: String, val items: Int)

/** [labelId] is the label-list entry (LIB-07); null for a label the list doesn't know. */
@JsonClass(generateAdapter = true)
data class LabelCount(val labelId: String?, val label: String, val items: Int)

/** A title counts under each of its genres. */
@JsonClass(generateAdapter = true)
data class GenreCount(val genre: String, val titles: Int)

/** [decade] is its first year, e.g. 1980. */
@JsonClass(generateAdapter = true)
data class DecadeCount(val decade: Int, val titles: Int)

/**
 * One franchise's progress. [id] is TMDB's collection id. [total] is null while the member list is
 * being fetched, and [missing] (released, not owned, oldest first) is empty until it's in.
 */
@JsonClass(generateAdapter = true)
data class FranchiseProgress(
    val id: Int,
    val name: String?,
    val owned: Int,
    val total: Int?,
    val complete: Boolean,
    val ownedTitles: List<String> = emptyList(),
    val missing: List<MissingTitle> = emptyList(),
)

/** [flyksId] opens the title; null when the catalog hasn't the title yet. */
@JsonClass(generateAdapter = true)
data class MissingTitle(val tmdbId: Int, val flyksId: String?, val title: String?, val releaseDate: String?)

/**
 * A theme's or label line's progress. A curated list has a [total]; a rule has none. [missing] is
 * the list's first 20 unowned titles, in its order; `total - owned` is how many there are.
 */
@JsonClass(generateAdapter = true)
data class ThemeProgress(
    val themeId: String,
    val name: String,
    val description: String?,
    val owned: Int,
    val total: Int?,
    val complete: Boolean,
    val ownedTitles: List<String> = emptyList(),
    val missing: List<ThemeTitle> = emptyList(),
)

/** [mediaType] is `movie` or `tv`; [number] its place in the line, such as a spine number. */
@JsonClass(generateAdapter = true)
data class ThemeTitle(val tmdbId: Int, val mediaType: String, val flyksId: String?, val title: String?, val number: String?)

/** [id] is TMDB's company id. */
@JsonClass(generateAdapter = true)
data class StudioCount(val id: Int, val name: String?, val titles: Int)

@JsonClass(generateAdapter = true)
data class DirectorCount(val name: String, val titles: Int)

/** One of the five most valuable copies by real appraisal, one per title, format and condition. */
@JsonClass(generateAdapter = true)
data class ValuableCopy(
    val flyksId: String,
    val title: String?,
    val posterUrl: String?,
    val format: String,
    val condition: String,
    val value: Double,
)

/**
 * What the server couldn't count yet; a later call counts more. [titles] are counted, but toward
 * no franchise, studio or director; [franchises] have no total yet.
 */
@JsonClass(generateAdapter = true)
data class InsightsPending(val titles: Int, val franchises: Int)

// MARK: Referral

/** iOS's endpoint, which the backend doesn't have; unused. */
@JsonClass(generateAdapter = true)
data class ReferralDTO(
    val referralCode: String,
    val referralLink: String,
    val invitesSent: Int,
    val friendsJoined: Int,
    val creditsEarned: Double,
)

// MARK: Feature flags

@JsonClass(generateAdapter = true)
data class FeatureFlagsDTO(val flags: Map<String, Boolean>)

/** A key missing from the server map is treated as disabled. */
object FeatureFlagKey {
    const val PROFILE_HEADER_ENABLED = "profile_header_enabled"
    const val PROFILE_APPEARANCE_ENABLED = "profile_appearance_enabled"
    const val PROFILE_PAYMENT_WALLET = "profile_payment_wallet_enabled"
    const val PROFILE_SHIPPING_ADDRESS = "profile_shipping_address_enabled"
    const val PROFILE_MEMBERSHIP = "profile_membership_enabled"
    const val PROFILE_ORDER_HISTORY = "profile_order_history_enabled"
    const val PROFILE_DISPUTES = "profile_disputes_enabled"
    const val PROFILE_SELLER_DASHBOARD = "profile_seller_dashboard_enabled"
    const val PROFILE_COLLECTION_INSIGHTS = "profile_collection_insights_enabled"
    const val PROFILE_HELP_SUPPORT = "profile_help_support_enabled"
    const val PROFILE_REFERRAL = "profile_referral_enabled"
}
