package com.flykpicks.android.model

import com.flykpicks.android.api.endpoints.EditionTagDTO
import com.flykpicks.android.image.barcodesMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The edition helpers match the server's `EditionTag.fold` and `suggest`. */
class EditionTagsTest {

    private val tags = listOf(
        EditionTagDTO("STEELBOOK", "Steelbook", "PACKAGING", listOf("steelbook", "steel book")),
        EditionTagDTO("COLLECTORS_EDITION", "Collector's edition", "RELEASE", listOf("collectors", "collector")),
        EditionTagDTO("RETAILER_EXCLUSIVE", "Retailer exclusive", "RELEASE", listOf("exclusive", "zavvi")),
    )

    @Test
    fun folding_dropsAccentsApostrophesAndPunctuation() {
        assertEquals("collectors edition", foldEditionText("  Collector’s  Édition! "))
        assertEquals("zavvi exclusive 4k steel book", foldEditionText("Zavvi-Exclusive 4K Steel/Book"))
    }

    @Test
    fun aName_suggestsEveryTagWithAKeywordInIt_inTheListsOrder() {
        assertEquals(
            listOf("STEELBOOK", "COLLECTORS_EDITION", "RETAILER_EXCLUSIVE"),
            suggestedEditionTags("Zavvi Exclusive Collector's Steelbook", tags).toList(),
        )
        assertTrue(suggestedEditionTags("   ", tags).isEmpty())
        assertTrue("whole words only", suggestedEditionTags("Steelbooks", tags).isEmpty())
    }

    @Test
    fun anEdition_readsAsOneLine_withTagLabelsWhereKnown() {
        val edition = EditionDTO(
            editionName = "25th Anniversary Edition",
            editionTags = listOf("STEELBOOK", "ANNIVERSARY_EDITION"),
            studioLabel = "Arrow Video",
            regionCode = null,
            discCount = 2,
            outOfPrint = null,
        )
        assertEquals(
            "25th Anniversary Edition · Steelbook · Anniversary edition · Arrow Video",
            edition.summary(mapOf("STEELBOOK" to "Steelbook")),
        )
        assertNull(EditionDTO(studioLabel = " ", regionCode = "A", discCount = 1, outOfPrint = false).summary())
    }

    @Test
    fun theBackPhotosBarcode_matchesAcrossWidths() {
        assertTrue(barcodesMatch("012569593466", setOf("0012569593466")))
        assertTrue(barcodesMatch("0 12569 59346 6", setOf("012569593466")))
        assertFalse(barcodesMatch("012569593466", setOf("5051892000000")))
        assertFalse(barcodesMatch("", setOf("")))
    }
}
