package com.flykpicks.android.model.enums

/**
 * An order's status: the backend's enum name, sent and received, as for every other enum (backend
 * DEC-17, 2026-10-31). The list filters on any of them.
 */
enum class OrderStatus(val raw: String, val displayName: String) {
    PENDING_PAYMENT("PENDING_PAYMENT", "Pending Payment"),
    PAYMENT_RECEIVED("PAYMENT_RECEIVED", "Payment Received"),
    LABEL_CREATED("LABEL_CREATED", "Label Created"),
    SHIPPED("SHIPPED", "Shipped"),
    DELIVERED("DELIVERED", "Delivered"),
    RETURNED("RETURNED", "Returned"),
    CANCELED("CANCELED", "Canceled"),
    COMPLETED("COMPLETED", "Completed"),
    REFUNDED("REFUNDED", "Refunded"),
    DEFAULT("DEFAULT", "—"),
    ;

    companion object {
        fun fromRaw(raw: String?): OrderStatus? = entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) }
    }
}
