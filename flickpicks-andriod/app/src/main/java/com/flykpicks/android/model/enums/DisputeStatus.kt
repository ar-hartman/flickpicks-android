package com.flykpicks.android.model.enums

/** The backend's enum names, in answers and the list's filter (backend DEC-17, 2026-10-31). */
enum class DisputeStatus(val raw: String, val displayName: String) {
    OPEN("OPEN", "Open"),
    UNDER_REVIEW("UNDER_REVIEW", "Under Review"),
    RESOLVED("RESOLVED", "Resolved"),
    DENIED("DENIED", "Denied"),
    ESCALATED("ESCALATED", "Escalated"),
    ;

    companion object {
        fun fromRaw(raw: String?): DisputeStatus? = entries.firstOrNull { it.raw == raw }
    }
}
