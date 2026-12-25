package com.flykpicks.android.model.enums

enum class MediaFormat(val raw: String, val displayName: String) {
    DVD("DVD", "DVD"),
    VHS("VHS", "VHS"),
    BLURAY("BLURAY", "Blu-Ray"),
    UHD_4K("FOUR_K_ULTRA_HD", "4K UHD"),
    DIGITAL("DIGITAL", "Digital"),

    /**
     * "Not sure" (DEC-09, CLI-57): nobody has named the disc's format. A copy may be added as it,
     * but it is never one of a case's other formats, and a dispute never proposes it.
     */
    UNKNOWN("UNKNOWN", "Not sure"),
    ;

    val isKnown: Boolean get() = this != UNKNOWN

    companion object {
        /** Ignores case, as the backend does on the way in. */
        fun fromRaw(raw: String?): MediaFormat? = entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) }

        /** The formats a disc can be, in the menus' order: what the case question and a dispute offer. */
        val known: List<MediaFormat> = entries.filter { it.isKnown }

        /**
         * A format picker's choices (iOS CLI-27): the formats, then "Not sure", set apart by a
         * divider ([UNKNOWN] is the picker's `dividerBefore`).
         */
        val menu: List<MediaFormat> = known + UNKNOWN
    }
}
