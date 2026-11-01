package com.flykpicks.android.model.profile

import com.flykpicks.android.model.enums.DisputeReason
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.enums.ResolutionType
import com.squareup.moshi.JsonClass

/**
 * A dispute in the list (backend `DisputeSummaryDTO`). [reason], [status] and [desiredResolution]
 * are the server's enum names (backend DEC-17). The description is optional when filing, so may be missing.
 */
@JsonClass(generateAdapter = true)
data class DisputeDTO(
    val id: String,
    val orderId: String,
    val reason: String,
    val description: String?,
    val status: String,
    val desiredResolution: String,
    val createdAt: String?,
    val resolvedAt: String?,
) {
    val disputeStatus: DisputeStatus get() = DisputeStatus.fromRaw(status) ?: DisputeStatus.OPEN
    val disputeReason: DisputeReason get() = DisputeReason.fromRaw(reason) ?: DisputeReason.OTHER
    val resolutionType: ResolutionType
        get() = ResolutionType.fromRaw(desiredResolution) ?: ResolutionType.FULL_REFUND
}

/**
 * One dispute (backend `DisputeDetailDTO`), also the answer to filing one. Nothing on the backend
 * adds photos or messages yet, so both are empty in practice; [orderSummary] is the order as it
 * was when the dispute was filed.
 */
@JsonClass(generateAdapter = true)
data class DisputeDetailDTO(
    val id: String,
    val orderId: String,
    val reason: String,
    val description: String?,
    val status: String,
    val desiredResolution: String,
    val createdAt: String?,
    val resolvedAt: String?,
    val photoUrls: List<String> = emptyList(),
    val messages: List<DisputeMessageDTO> = emptyList(),
    val orderSummary: DisputeOrderSummary?,
) {
    val disputeStatus: DisputeStatus get() = DisputeStatus.fromRaw(status) ?: DisputeStatus.OPEN
    val disputeReason: DisputeReason get() = DisputeReason.fromRaw(reason) ?: DisputeReason.OTHER
    val resolutionType: ResolutionType
        get() = ResolutionType.fromRaw(desiredResolution) ?: ResolutionType.FULL_REFUND
}

@JsonClass(generateAdapter = true)
data class DisputeMessageDTO(
    val id: String,
    val senderName: String,
    val senderRole: String,
    val content: String,
    val sentAt: String?,
)

/** The order as it was when the dispute was filed. Orders have no title yet (EP-046). */
@JsonClass(generateAdapter = true)
data class DisputeOrderSummary(
    val orderId: String,
    val itemTitle: String?,
    val itemThumbnailUrl: String?,
    val price: Double,
    val orderDate: String?,
) {
    val displayTitle: String get() = orderDisplayTitle(itemTitle)
}

@JsonClass(generateAdapter = true)
data class FileDisputeRequest(
    val orderId: String,
    val reason: String,
    val description: String,
    val desiredResolution: String,
)

/** Not on the backend (it has no message route); unused until it is. */
@JsonClass(generateAdapter = true)
data class SendDisputeMessageRequest(val content: String)
