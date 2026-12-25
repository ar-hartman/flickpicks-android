package com.flykpicks.android.ui.screens.search

import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.model.EditionDTO
import com.flykpicks.android.model.ReleaseValuesDTO
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.ui.components.disputedFieldsLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dispute form's rules, as agreed with iOS (CLI-31) for CLI-60. */
class BarcodeDisputeFormTest {

    private val edition = EditionDTO(
        editionName = "The Entire Mystery", editionTags = listOf("BOX_SET"), studioLabel = "Paramount",
        regionCode = "A", discCount = 10, outOfPrint = null,
    )

    private val peaks = DisputedRelease(
        upc = "012569593466", title = "Twin Peaks", mediaType = SubmissionMediaType.TV, year = "1990",
        format = MediaFormat.BLURAY, alsoIncludes = setOf(MediaFormat.DIGITAL), edition = edition, seasons = listOf(2, 1),
    )

    private val heat = DisputedRelease(
        upc = "012569593466", title = "Heat", mediaType = SubmissionMediaType.MOVIE, year = "1995",
        format = MediaFormat.DVD, edition = null,
    )

    private fun report(fields: List<String>, proposed: ReleaseValuesDTO) =
        BarcodeDisputeDTO(reviewId = "r1", upc = "00012569593466", status = "OPEN", fields = fields, proposed = proposed)

    // MARK: Opening

    @Test
    fun theFormOpensOnTheRelease_withTheYearBlank() {
        val form = BarcodeDisputeForm.open(peaks)
        val f = form.fields
        assertEquals("Twin Peaks", f.title)
        assertEquals(SubmissionMediaType.TV, f.mediaType)
        assertEquals("the year is a hint for a changed title, so it starts blank", "", f.year)
        assertEquals(MediaFormat.BLURAY, f.format)
        assertEquals(setOf(MediaFormat.DIGITAL), f.alsoIncludes)
        assertEquals("The Entire Mystery", f.editionName)
        assertEquals(setOf("BOX_SET"), f.editionTags)
        assertEquals("Paramount", f.studioLabel)
        assertEquals("A", f.regionCode)
        assertEquals("10", f.discCount)
        assertFalse("null shows as off", f.outOfPrint)
        assertEquals("1, 2", f.seasons)
        assertFalse(form.hasChanges)
        assertFalse(form.canSend)
        assertNull("nothing differs, so nothing is sent", form.request())
    }

    @Test
    fun aReleaseWithNoFormat_hasNoneChosen_andTheCaseListWaitsForOne() {
        val form = BarcodeDisputeForm.open(heat.copy(format = null))
        assertNull(form.fields.format)
        assertFalse(form.canPickAlsoIncludes)
        assertTrue(form.edit { it.copy(format = MediaFormat.DVD) }.canPickAlsoIncludes)
    }

    @Test
    fun changingTheReport_startsFromWhatItProposed() {
        val open = report(
            listOf("TITLE", "FORMAT", "DISC_COUNT", "SEASONS"),
            ReleaseValuesDTO(
                mediaItemFlyksID = "flyks-1923", title = "Twin Peaks: The Return", mediaType = "tv",
                format = "FOUR_K_ULTRA_HD", alsoIncludes = listOf("BLURAY"), discCount = 12, seasons = listOf(3),
            ),
        )
        val form = BarcodeDisputeForm.open(peaks, open)
        val f = form.fields
        assertEquals("Twin Peaks: The Return", f.title)
        assertEquals(MediaFormat.UHD_4K, f.format)
        assertEquals(setOf(MediaFormat.BLURAY), f.alsoIncludes)
        assertEquals("12", f.discCount)
        assertEquals("3", f.seasons)
        assertEquals("fields the report didn't change are the release's", "Paramount", f.studioLabel)
        assertFalse("Send waits for a change to the report", form.canSend)

        // Filing again replaces the whole report, so a refile sends the report's changes again.
        val request = form.edit { it.copy(studioLabel = "Criterion") }.request()!!
        assertEquals("the report's own title goes by id, at no search", "flyks-1923", request.mediaItemFlyksID)
        assertNull(request.title)
        assertNull(request.mediaType)
        assertEquals("FOUR_K_ULTRA_HD", request.format)
        assertEquals(listOf("BLURAY"), request.alsoIncludes)
        assertEquals(12, request.discCount)
        assertEquals(listOf(3), request.seasons)
        assertEquals("Criterion", request.studioLabel)
        assertNull(request.editionName)
    }

    // MARK: The title

    @Test
    fun theReleasesOwnTitle_isntAChange_whateverItsCaseOrSpacing() {
        val form = BarcodeDisputeForm.open(heat).edit { it.copy(title = "  heat ", year = "1995", discCount = "2") }
        val request = form.request()!!
        assertNull(request.title)
        assertNull(request.mediaItemFlyksID)
        assertNull("the type and year go only with a changed title", request.mediaType)
        assertNull(request.year)
    }

    @Test
    fun anotherTitle_isSentInWords_withItsTypeAndYear() {
        val request = BarcodeDisputeForm.open(heat)
            .edit { it.copy(title = "  Heat   2 ", mediaType = SubmissionMediaType.MOVIE, year = "2026") }
            .request()!!
        assertEquals("Heat 2", request.title)
        assertEquals("movie", request.mediaType)
        assertEquals(2026, request.year)
        assertNull(request.mediaItemFlyksID)
    }

    @Test
    fun aCopyMovedUnderItsReportedTitle_keepsItById_andNamesAnotherInWords() {
        // The release's title isn't known: the user's report moved the copy under another.
        val moved = heat.copy(title = null)
        val open = report(listOf("TITLE"), ReleaseValuesDTO(mediaItemFlyksID = "flyks-2", title = "Heat 2", mediaType = "movie"))
        val form = BarcodeDisputeForm.open(moved, open)
        assertEquals("Heat 2", form.fields.title)
        assertEquals("flyks-2", form.edit { it.copy(discCount = "2") }.request()!!.mediaItemFlyksID)
        assertEquals("Ronin", form.edit { it.copy(title = "Ronin") }.request()!!.title)
    }

    // MARK: Formats

    @Test
    fun aChangeToTheCase_sendsTheMainFormatAndTheList() {
        val onlyList = BarcodeDisputeForm.open(peaks).edit { it.copy(alsoIncludes = setOf(MediaFormat.DIGITAL, MediaFormat.DVD)) }.request()!!
        assertEquals("BLURAY", onlyList.format)
        assertEquals("in tier order", listOf("DVD", "DIGITAL"), onlyList.alsoIncludes)

        val emptied = BarcodeDisputeForm.open(peaks).edit { it.copy(alsoIncludes = emptySet()) }.request()!!
        assertEquals(emptyList<String>(), emptied.alsoIncludes)

        val sameSet = BarcodeDisputeForm.open(peaks).edit { it.copy(alsoIncludes = linkedSetOf(MediaFormat.DIGITAL)) }
        assertNull("the same formats aren't a change", sameSet.request())
    }

    @Test
    fun choosingTheMainFormat_takesItOutOfTheList() {
        val form = BarcodeDisputeForm.open(peaks).edit { it.copy(format = MediaFormat.DIGITAL) }
        assertEquals(emptySet<MediaFormat>(), form.fields.alsoIncludes)
        assertEquals("DIGITAL", form.request()!!.format)
    }

    // MARK: Edition

    @Test
    fun clearedText_isSentEmpty_andClearedTagsAnEmptyList() {
        val request = BarcodeDisputeForm.open(peaks)
            .edit { it.copy(editionName = " ", studioLabel = "", regionCode = "", editionTags = emptySet()) }
            .request()!!
        assertEquals("", request.editionName)
        assertEquals("", request.studioLabel)
        assertEquals("", request.regionCode)
        assertEquals(emptyList<String>(), request.editionTags)
        assertNull(request.format)
        assertNull(request.discCount)
    }

    @Test
    fun editionText_isComparedTrimmed_withSpacesCollapsed() {
        val respaced = BarcodeDisputeForm.open(peaks).edit { it.copy(editionName = " The  Entire Mystery ") }
        assertNull(respaced.request())
        assertFalse(respaced.canSend)
        val relabelled = BarcodeDisputeForm.open(peaks).edit { it.copy(studioLabel = " Criterion ") }
        assertTrue(relabelled.canSend)
        assertEquals("Criterion", relabelled.request()!!.studioLabel)
    }

    @Test
    fun discs_blankIsntSent_andOutOfRangeBlocksSending() {
        val cleared = BarcodeDisputeForm.open(peaks).edit { it.copy(discCount = "") }
        assertTrue(cleared.hasChanges)
        assertNull("the server takes only 1 to 999", cleared.request())
        assertFalse("an edit that sends nothing leaves Send off, as on iOS", cleared.canSend)

        val zero = BarcodeDisputeForm.open(peaks).edit { it.copy(discCount = "0") }
        assertFalse(zero.isDiscCountValid)
        assertFalse(zero.canSend)
        assertEquals(9, BarcodeDisputeForm.open(peaks).edit { it.copy(discCount = "9") }.request()!!.discCount)
    }

    @Test
    fun outOfPrint_isSentWhenItDiffersFromTheRelease() {
        assertEquals(true, BarcodeDisputeForm.open(peaks).edit { it.copy(outOfPrint = true) }.request()!!.outOfPrint)
        val inPrint = peaks.copy(edition = edition.copy(outOfPrint = true))
        assertEquals(false, BarcodeDisputeForm.open(inPrint).edit { it.copy(outOfPrint = false) }.request()!!.outOfPrint)
    }

    // MARK: Seasons

    @Test
    fun seasons_areSentWhenTheyDiffer_andClearedFromAPrefillAsEmpty() {
        assertNull(BarcodeDisputeForm.open(peaks).edit { it.copy(seasons = "2 1") }.request())
        assertEquals(listOf(1, 2, 3), BarcodeDisputeForm.open(peaks).edit { it.copy(seasons = "1-3") }.request()!!.seasons)
        assertEquals(emptyList<Int>(), BarcodeDisputeForm.open(peaks).edit { it.copy(seasons = "") }.request()!!.seasons)
    }

    @Test
    fun unknownSeasons_startBlank_andAreSentOnlyOnceTyped() {
        val unknown = BarcodeDisputeForm.open(peaks.copy(seasons = null))
        assertEquals("", unknown.fields.seasons)
        assertNull(unknown.edit { it.copy(discCount = "10") }.request())
        assertEquals(listOf(4), unknown.edit { it.copy(seasons = "4") }.request()!!.seasons)
    }

    @Test
    fun seasons_areAskedOnlyForASeries() {
        val movie = BarcodeDisputeForm.open(peaks).edit { it.copy(mediaType = SubmissionMediaType.MOVIE, seasons = "x") }
        assertFalse(movie.showsSeasons)
        assertTrue("a hidden field can't block sending", movie.isSeasonsValid)
        assertNull(movie.edit { it.copy(discCount = "3") }.request()!!.seasons)
    }

    @Test
    fun unreadableSeasons_blockSending() {
        val form = BarcodeDisputeForm.open(peaks).edit { it.copy(seasons = "1, two") }
        assertFalse(form.isSeasonsValid)
        assertFalse(form.canSend)
    }

    @Test
    fun parseSeasons_takesCommasSpacesAndRanges() {
        assertEquals(listOf(1, 2, 3, 5), parseSeasons("1-3, 5"))
        assertEquals(listOf(1, 2, 3), parseSeasons("3 1 2 2"))
        assertEquals(listOf(1, 2, 3, 4), parseSeasons("1 – 4"))
        assertEquals(listOf(0, 200), parseSeasons("0,200"))
        assertEquals(emptyList<Int>(), parseSeasons("  "))
        assertNull(parseSeasons("3-1"))
        assertNull(parseSeasons("201"))
        assertNull(parseSeasons("1-"))
        assertNull(parseSeasons("a"))
        assertEquals("1, 2, 3", seasonsText(listOf(3, 1, 2)))
    }

    // MARK: Showing a report

    @Test
    fun theReportsFields_areNamedInTheServersOrder_skippingUnknownOnes() {
        assertEquals(
            "You changed: Title, Format, Seasons, Out of print.",
            disputedFieldsLine(listOf("OUT_OF_PRINT", "SEASONS", "SOMETHING_NEW", "FORMAT", "TITLE")),
        )
        assertNull(disputedFieldsLine(listOf("SOMETHING_NEW")))
    }

    @Test
    fun theCaseFormats_readMainFirst_thenInTierOrder() {
        assertEquals("4K UHD + Blu-Ray + Digital", caseFormatsText("4K UHD", listOf(MediaFormat.DIGITAL, MediaFormat.BLURAY)))
        assertEquals("Not sure", caseFormatsText("Not sure", emptyList()))
    }

    @Test
    fun barcodes_matchAcrossWidths() {
        assertTrue(sameBarcode("012569593466", "00012569593466"))
        assertTrue(sameBarcode("0-12569-59346-6", "12569593466"))
        assertFalse(sameBarcode("012569593466", "012569593467"))
        assertFalse(sameBarcode("", ""))
    }
}
