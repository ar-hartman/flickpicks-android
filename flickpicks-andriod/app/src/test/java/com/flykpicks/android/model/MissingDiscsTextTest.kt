package com.flykpicks.android.model

import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.ui.components.EditLibraryItemState
import com.flykpicks.android.ui.components.RemoveCopyText
import com.flykpicks.android.ui.components.copyName
import com.flykpicks.android.ui.screens.search.CaseAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CLI-63's words, which iOS CLI-34 shares, and the edit sheet's missing-disc rules. */
class MissingDiscsTextTest {

    private fun copy(
        id: String,
        format: MediaFormat,
        alsoIncludes: List<MediaFormat> = emptyList(),
        missing: List<MediaFormat> = emptyList(),
        condition: ItemCondition = ItemCondition.GOOD,
    ) = LibraryItemImpl(
        id = id, titleId = "heat", title = "Heat", mediaType = MediaType.FILM, year = 1995, genre = "Crime",
        posterUrl = null, season = null, ownedSeasons = null, format = format, condition = condition,
        appraisalValue = 0.0, appraisalSource = "DEFAULT", dateAdded = null, overview = "",
        alsoIncludes = alsoIncludes, missingFormats = missing,
    )

    @Test
    fun theMissingLine_namesEachFormat_withAndBeforeTheLast() {
        assertNull(missingLine(emptyList()))
        assertEquals("DVD missing", missingLine(listOf(MediaFormat.DVD)))
        assertEquals("DVD and Digital missing", missingLine(listOf(MediaFormat.DVD, MediaFormat.DIGITAL)))
        assertEquals("Blu-Ray, DVD and Digital missing", missingLine(listOf(MediaFormat.BLURAY, MediaFormat.DVD, MediaFormat.DIGITAL)))
    }

    @Test
    fun aCopysName_beside_theTitlesOtherCopies_includesWhatIsMissing() {
        val complete = copy("a", MediaFormat.UHD_4K, listOf(MediaFormat.DVD))
        val short = copy("b", MediaFormat.UHD_4K, listOf(MediaFormat.DVD), missing = listOf(MediaFormat.DVD))
        val twin = copy("c", MediaFormat.UHD_4K, listOf(MediaFormat.DVD), missing = listOf(MediaFormat.DVD))
        val unsure = copy("d", MediaFormat.UHD_4K, listOf(MediaFormat.DVD), missing = listOf(MediaFormat.DVD), condition = ItemCondition.UNKNOWN)

        assertEquals("4K UHD + DVD", copyName(complete, listOf(complete, short)))
        assertEquals("4K UHD + DVD, DVD missing", copyName(short, listOf(complete, short)))
        assertEquals("4K UHD + DVD, DVD missing, Good (2)", copyName(twin, listOf(complete, short, twin)))
        assertEquals("4K UHD + DVD, DVD missing, condition not sure", copyName(unsure, listOf(short, unsure)))
    }

    @Test
    fun theRemoveDialogsWords_matchIOS() {
        val why = "Why is it leaving? It moves to Previously Owned, where you can restore it."
        assertEquals("Remove this item from your library?", RemoveCopyText.title(0))
        assertEquals("Remove this copy?", RemoveCopyText.title(2))
        assertEquals(why, RemoveCopyText.sheetMessage(0))
        assertEquals("Your other copy stays in your library. $why", RemoveCopyText.sheetMessage(1))
        assertEquals("Your other 3 copies stay in your library. $why", RemoveCopyText.sheetMessage(3))

        val dvd = copy("a", MediaFormat.DVD)
        val bluray = copy("b", MediaFormat.BLURAY)
        assertEquals("Heat will be removed. $why", RemoveCopyText.rowMessage(dvd, listOf(dvd)))
        assertEquals("The DVD copy of Heat will be removed. Your other copies stay. $why", RemoveCopyText.rowMessage(dvd, listOf(dvd, bluray)))

        assertEquals(
            listOf("Sold", "Traded", "Gave Away", "Lost", "Damaged", "Added by Mistake"),
            NoLongerOwnedReason.entries.map { it.buttonLabel },
        )
        assertEquals("Remove Without a Reason", RemoveCopyText.WITHOUT_REASON)
        assertEquals("Moved to Previously Owned", RemoveCopyText.toast(null))
        assertEquals("Moved to Previously Owned", RemoveCopyText.toast(NoLongerOwnedReason.LOST))
        assertEquals("Removed from library", RemoveCopyText.toast(NoLongerOwnedReason.ADDED_BY_MISTAKE))
    }

    private fun sheet(
        format: MediaFormat,
        alsoIncludes: List<MediaFormat>,
        missing: List<MediaFormat> = emptyList(),
    ) = EditLibraryItemState(
        title = "Heat", posterUrl = null, currentFormat = format, currentCondition = ItemCondition.GOOD,
        currentAlsoIncludes = alsoIncludes, currentMissing = missing,
    )

    @Test
    fun theSwitches_coverTheCaseOnTheSheet_mainDiscFirst() {
        val state = sheet(MediaFormat.DVD, listOf(MediaFormat.UHD_4K))
        assertEquals("tier order", listOf(MediaFormat.UHD_4K, MediaFormat.DVD), state.caseFormats)
        assertTrue(state.showsMissing)

        val oneDisc = sheet(MediaFormat.DVD, emptyList())
        assertFalse(oneDisc.showsMissing)

        val notSure = state.withFormat(MediaFormat.UNKNOWN)
        assertTrue(notSure.caseFormats.isEmpty())
        assertFalse(notSure.showsMissing)
    }

    @Test
    fun theSetSent_isTheSwitchesOnWithinTheCase_andOnlyWhenItChanged() {
        val state = sheet(MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL), missing = listOf(MediaFormat.DIGITAL))
        assertFalse(state.missingChanged)
        assertFalse(state.hasChanges)

        val more = state.togglingMissing(MediaFormat.BLURAY)
        assertEquals("tier order", listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL), more.missingToSend)
        assertTrue(more.missingChanged)
        assertFalse(more.copyChanged)
        assertTrue(more.canSave)

        // "No" leaves a 4K disc alone: no switches, and the saved Digital flag goes with the list.
        val cut = state.copy(case = CaseAnswer())
        assertTrue(cut.missingToSend.isEmpty())
        assertFalse(cut.missingChanged)
        assertTrue(cut.copyChanged)
    }

    @Test
    fun everyFormatFlagged_holdsTheSave() {
        val all = sheet(MediaFormat.BLURAY, listOf(MediaFormat.DVD))
            .togglingMissing(MediaFormat.BLURAY)
            .togglingMissing(MediaFormat.DVD)
        assertTrue(all.allMissing)
        assertTrue(all.hasChanges)
        assertFalse(all.canSave)
    }
}
