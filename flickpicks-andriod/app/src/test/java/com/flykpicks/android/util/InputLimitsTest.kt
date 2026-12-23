package com.flykpicks.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class InputLimitsTest {

    @Test
    fun limitUtf16_keepsTextWithinTheLimit() {
        val text = "Night of the Day of the Dawn"
        assertSame(text, text.limitUtf16(256))
    }

    @Test
    fun limitUtf16_cutsAtTheLimit() {
        assertEquals("x".repeat(256), "x".repeat(300).limitUtf16(InputLimits.SEARCH_QUERY))
    }

    /** An emoji is two UTF-16 units; cutting between them would leave half a character. */
    @Test
    fun limitUtf16_neverSplitsASurrogatePair() {
        val text = "x".repeat(255) + "\uD83C\uDFAC" // 🎬 straddles the limit
        assertEquals("x".repeat(255), text.limitUtf16(256))
    }

    @Test
    fun limitCodePointsNfc_countsCodePoints_notUtf16Units() {
        val name = "\uD840\uDC0B".repeat(50) // 50 code points, 100 UTF-16 units
        assertSame(name, name.limitCodePointsNfc(InputLimits.PERSON_NAME))
    }

    /** The server counts after NFC, so a decomposed é is one character, as it would be typed. */
    @Test
    fun limitCodePointsNfc_countsAsTheServerDoes_afterNfc() {
        val decomposed = "e\u0301".repeat(50) // 100 code points as typed, 50 in NFC
        assertSame(decomposed, decomposed.limitCodePointsNfc(50))
        assertEquals("\u00E9".repeat(50), "e\u0301".repeat(51).limitCodePointsNfc(50))
    }
}
