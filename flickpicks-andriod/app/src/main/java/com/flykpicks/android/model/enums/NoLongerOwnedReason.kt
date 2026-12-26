package com.flykpicks.android.model.enums

/**
 * Why a copy left the library (LIB-14, DEC-39): EP-040's optional `reason`, and EP-040b's
 * `noLongerOwnedReason`. The remove dialog lists them in this order (agreed with iOS CLI-34).
 *
 * [buttonLabel] is the remove dialog's button; [listLabel] starts a copy's line on the
 * Previously Owned screen ("Sold Dec 3, 2026"). [ADDED_BY_MISTAKE] has none: EP-040b never lists
 * those copies.
 */
enum class NoLongerOwnedReason(val raw: String, val buttonLabel: String, val listLabel: String?) {
    SOLD("SOLD", "Sold", "Sold"),
    TRADED("TRADED", "Traded", "Traded"),
    GAVE_AWAY("GAVE_AWAY", "Gave Away", "Gave away"),
    LOST("LOST", "Lost", "Lost"),
    DAMAGED("DAMAGED", "Damaged", "Damaged"),
    ADDED_BY_MISTAKE("ADDED_BY_MISTAKE", "Added by Mistake", null),
    ;

    companion object {
        /** Ignores case, as the server does; an unknown or missing value is no reason. */
        fun fromRaw(raw: String?): NoLongerOwnedReason? = entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) }

        /** A copy's Previously Owned line when it has no reason (or one this build doesn't know). */
        const val NO_REASON_LABEL = "Removed"
    }
}
