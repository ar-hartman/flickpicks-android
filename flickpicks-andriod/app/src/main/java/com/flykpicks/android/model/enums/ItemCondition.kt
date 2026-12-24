package com.flykpicks.android.model.enums

/**
 * A copy's condition, as its owner grades it: the backend's `MediaCondition` names.
 *
 * [UNKNOWN] is "Not sure" (DEC-44, CLI-58). The owner can pick it, it is what the add sheet starts
 * on, and it is how a condition the app has no case for reads. The server reads a copy stored with
 * no condition, or with the old `DEFAULT`, as `UNKNOWN`. Never send `DEFAULT`: since LIB-03 the
 * server answers it with `400 invalid_condition`.
 */
enum class ItemCondition(val raw: String, val displayName: String) {
    NEW("NEW", "New"),
    LIKE_NEW("LIKE_NEW", "Like New"),
    VERY_GOOD("VERY_GOOD", "Very Good"),
    GOOD("GOOD", "Good"),
    ACCEPTABLE("ACCEPTABLE", "Acceptable"),
    UNKNOWN("UNKNOWN", "Not sure"),
    ;

    /**
     * The condition where nothing beside it says it's one, as under a copy's format: "Not sure"
     * alone could be about the format. iOS's `shownAlone` (CLI-28).
     */
    val shownAlone: String get() = if (this == UNKNOWN) "Condition not sure" else displayName

    companion object {
        fun fromRaw(raw: String?): ItemCondition? = entries.firstOrNull { it.raw == raw }
    }
}
