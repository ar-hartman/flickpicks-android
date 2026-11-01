package com.flykpicks.android.model.enums

/**
 * An order's kind: the backend's listing-type name, sent, filtered on and created with (backend
 * DEC-17, 2026-10-31). Only [SALE] and [RENTAL] are kinds of order; the list refuses the others.
 */
enum class OrderType(val raw: String, val displayName: String) {
    RENTAL("RENTAL", "Rental"),
    SALE("SALE", "Purchase"),
    BOTH("BOTH", "Rental & Purchase"),
    NONE("NONE", "None"),
    DEFAULT("DEFAULT", "—"),
    ;

    companion object {
        fun fromRaw(raw: String?): OrderType? = entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) }
    }
}
