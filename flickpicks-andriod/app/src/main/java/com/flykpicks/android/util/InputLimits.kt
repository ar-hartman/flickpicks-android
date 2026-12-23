package com.flykpicks.android.util

import java.text.Normalizer

/**
 * Field limits the server enforces, so a field stops taking text where the server would refuse
 * it (CLI-05). The same limits as iOS `InputLimits`.
 */
object InputLimits {
    /**
     * `GET /v1/search` refuses a longer query with `400 invalid_request` (backend SEC-04). The
     * server counts Java `String.length()`, which is UTF-16 code units, as Kotlin's `length` is.
     */
    const val SEARCH_QUERY = 256

    /**
     * `PATCH /v1/users/me` refuses a longer first or last name with `400 first_name_invalid` or
     * `last_name_invalid` (backend SEC-06). The server counts code points after NFC.
     */
    const val PERSON_NAME = 50
}

/** At most [max] UTF-16 code units, never ending on half of a surrogate pair. */
fun String.limitUtf16(max: Int): String {
    if (length <= max) return this
    val end = if (this[max - 1].isHighSurrogate()) max - 1 else max
    return substring(0, end)
}

/**
 * At most [max] code points once in NFC, as the server counts a name. Text within the limit comes
 * back as typed; only text over it is put in NFC before it is cut.
 */
fun String.limitCodePointsNfc(max: Int): String {
    val nfc = Normalizer.normalize(this, Normalizer.Form.NFC)
    if (nfc.codePointCount(0, nfc.length) <= max) return this
    return nfc.substring(0, nfc.offsetByCodePoints(0, max))
}
