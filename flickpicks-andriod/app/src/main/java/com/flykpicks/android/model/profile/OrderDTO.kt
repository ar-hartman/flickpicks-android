package com.flykpicks.android.model.profile

import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.OrderStatus
import com.flykpicks.android.model.enums.OrderType
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * An order in the list (backend `OrderSummaryDTO`), with the server's values: [type] `SALE` /
 * `RENTAL`, [status] an [OrderStatus] name, [mediaFormat] a format name (`BLURAY`), as for every
 * other enum (backend DEC-17). The server records no title or thumbnail when it creates an order
 * (EP-046), and no format when it can't find the copy, so those are optional; iOS requires a title
 * and so can't read a page holding such an order (ios-gaps.md G55).
 */
@JsonClass(generateAdapter = true)
data class OrderDTO(
    val id: String,
    val type: String?,
    val status: String?,
    val itemTitle: String?,
    val itemThumbnailUrl: String?,
    val mediaFormat: String?,
    val price: Double,
    val orderDate: String?,
    val trackingNumber: String?,
) {
    val orderType: OrderType get() = OrderType.fromRaw(type) ?: OrderType.DEFAULT
    val orderStatus: OrderStatus get() = OrderStatus.fromRaw(status) ?: OrderStatus.DEFAULT

    /** Null when the server doesn't know it (iOS shows DVD for any format it can't read). */
    val formatEnum: MediaFormat? get() = MediaFormat.fromRaw(mediaFormat)
    val displayTitle: String get() = orderDisplayTitle(itemTitle)
}

/**
 * One order (backend `OrderDetailDTO`). A rental's dates and late fee are top-level fields; iOS and
 * the blueprint read a nested `rentalInfo` the server doesn't send, so iOS never shows them. The
 * start and due dates stay unset until shipping exists (EP-046).
 */
@JsonClass(generateAdapter = true)
data class OrderDetailDTO(
    val id: String,
    val type: String?,
    val status: String?,
    val itemTitle: String?,
    val itemThumbnailUrl: String?,
    val mediaFormat: String?,
    /** The copy's condition by name (`LIKE_NEW`), when the server found the copy. */
    val condition: String?,
    val price: Double,
    val shippingCost: Double,
    val tax: Double,
    val fees: Double,
    val orderDate: String?,
    val trackingNumber: String?,
    val sellerName: String?,
    val buyerName: String?,
    val timeline: List<OrderTimelineEntry> = emptyList(),
    val rentalStartDate: String?,
    val rentalDueDate: String?,
    val lateFeePerDay: Double?,
) {
    val total: Double get() = price + shippingCost + tax + fees
    val orderType: OrderType get() = OrderType.fromRaw(type) ?: OrderType.DEFAULT
    val orderStatus: OrderStatus get() = OrderStatus.fromRaw(status) ?: OrderStatus.DEFAULT
    val isRental: Boolean get() = orderType == OrderType.RENTAL
    val formatEnum: MediaFormat? get() = MediaFormat.fromRaw(mediaFormat)
    val conditionEnum: ItemCondition? get() = ItemCondition.fromRaw(condition)
    val displayTitle: String get() = orderDisplayTitle(itemTitle)

    /**
     * Whether "File Dispute" is offered: iOS's rule ("Only delivered orders can be disputed",
     * `FileDisputeView`). The server itself takes a dispute on any of the buyer's orders.
     */
    val canDispute: Boolean get() = orderStatus == OrderStatus.DELIVERED
}

internal fun orderDisplayTitle(itemTitle: String?): String = itemTitle?.takeIf { it.isNotBlank() } ?: "Untitled item"

/** A timeline step. The server sends `date` as null for a step with no time yet. */
@JsonClass(generateAdapter = true)
data class OrderTimelineEntry(
    val id: String,
    val label: String,
    val date: String?,
    @Json(name = "completed") val isCompleted: Boolean,
)

/** Not on the backend (it has no rental routes); unused until it is. */
@JsonClass(generateAdapter = true)
data class ExtendRentalRequest(val additionalDays: Int)

/** The order's [OrderType], by its backend name (backend DEC-17, 2026-10-31). */
enum class OrderCreationType(val raw: String) {
    PURCHASE("SALE"),
    RENTAL("RENTAL"),
}

@JsonClass(generateAdapter = true)
data class CreateOrderRequest(val listingId: String, val type: String)

sealed class OrderError(detail: String) : Exception(detail), UserFacingError {
    data object InvalidRequest : OrderError("invalid_request") {
        override val userMessage get() = "Invalid order request."
    }

    data object NotFound : OrderError("not_found") {
        override val userMessage get() = "This listing is no longer available."
    }

    data object ListingUnavailable : OrderError("listing_unavailable") {
        override val userMessage get() = "This listing has been sold or removed."
    }

    data object TypeNotSupported : OrderError("type_not_supported") {
        override val userMessage get() = "This listing doesn't support that order type."
    }

    data object BuyingOwnListing : OrderError("buying_own_listing") {
        override val userMessage get() = "You can't buy or rent your own listing."
    }

    data object PlanDisallowsRentals : OrderError("plan_disallows_rentals") {
        override val userMessage get() = "Your current plan doesn't include rentals."
    }

    data object RentalCapReached : OrderError("rental_cap_reached") {
        override val userMessage get() = "You've reached your plan's active rental limit."
    }

    data object AvailabilityRace : OrderError("availability_race") {
        override val userMessage get() = "Someone else claimed this listing first. Try another."
    }

    /** One of the buyer's own orders that the server doesn't find (404). */
    data object OrderNotFound : OrderError("order_not_found") {
        override val userMessage get() = "This order is no longer available."
    }

    companion object {
        /**
         * The backend has no sub-codes for 409, so this matches message substrings exactly as
         * iOS does (ios-gaps.md G12).
         */
        fun map409(message: String?): OrderError {
            val lower = message?.lowercase().orEmpty()
            return when {
                "own" in lower -> BuyingOwnListing
                "cap" in lower || "limit" in lower -> RentalCapReached
                "plan" in lower -> PlanDisallowsRentals
                "support" in lower || "type" in lower -> TypeNotSupported
                "race" in lower || "concurrent" in lower -> AvailabilityRace
                else -> ListingUnavailable
            }
        }
    }
}
