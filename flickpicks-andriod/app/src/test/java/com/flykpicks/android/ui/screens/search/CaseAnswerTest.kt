package com.flykpicks.android.ui.screens.search

import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaFormat.BLURAY
import com.flykpicks.android.model.enums.MediaFormat.DIGITAL
import com.flykpicks.android.model.enums.MediaFormat.DVD
import com.flykpicks.android.model.enums.MediaFormat.UHD_4K
import com.flykpicks.android.ui.components.AddToLibraryRequest
import com.flykpicks.android.ui.components.AddToLibraryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Anything else in the case?" (DEC-34, LIB-11, CLI-61), as iOS CLI-32 asks it. */
class CaseAnswerTest {

    // MARK: The answer

    @Test
    fun startsOnNo_andNoSendsAnEmptyList() {
        assertFalse(CaseAnswer().hasMore)
        assertTrue(CaseAnswer().isComplete)
        assertEquals(emptyList<MediaFormat>(), CaseAnswer().alsoIncludes(BLURAY))
    }

    @Test
    fun yesSendsThePicks_inTierOrder() {
        val answer = CaseAnswer().answering(true).toggling(DIGITAL).toggling(BLURAY)
        assertEquals(listOf(BLURAY, DIGITAL), answer.alsoIncludes(UHD_4K))
    }

    @Test
    fun yesWithNothingPicked_holdsSave() {
        val yes = CaseAnswer().answering(true)
        assertFalse(yes.isComplete)
        assertTrue(yes.toggling(DVD).isComplete)
        assertFalse("unpicking the last one holds it again", yes.toggling(DVD).toggling(DVD).isComplete)
    }

    @Test
    fun answeringNo_forgetsThePicks() {
        val picked = CaseAnswer().answering(true).toggling(DVD)
        assertEquals(CaseAnswer(), picked.answering(false))
        assertEquals(emptySet<MediaFormat>(), picked.answering(false).answering(true).picked)
    }

    @Test
    fun aNewMainFormat_isDroppedFromThePicks() {
        val answer = CaseAnswer().answering(true).toggling(DVD).toggling(DIGITAL).withMain(DVD)
        assertEquals(setOf(DIGITAL), answer.picked)
        assertTrue(answer.hasMore)
        assertEquals(listOf(DIGITAL), answer.alsoIncludes(DVD))
    }

    @Test
    fun noRealMainFormat_hidesTheQuestion_andResetsItToNo() {
        val answer = CaseAnswer().answering(true).toggling(DVD)
        assertEquals(CaseAnswer(), answer.withMain(null))
        assertEquals("nothing is sent without a main format", emptyList<MediaFormat>(), answer.alsoIncludes(null))
    }

    @Test
    fun aCopysList_opensAsYesWithItsChips_orNo() {
        assertEquals(CaseAnswer(hasMore = true, picked = setOf(BLURAY, DIGITAL)), CaseAnswer.of(listOf(BLURAY, DIGITAL)))
        assertEquals(CaseAnswer(), CaseAnswer.of(emptyList()))
    }

    // MARK: The label

    @Test
    fun theLabel_sortsTheWholeCaseByTier_highestFirst() {
        assertEquals("4K UHD + Blu-Ray + Digital", caseFormatsText(UHD_4K, listOf(DIGITAL, BLURAY)))
        assertEquals("a DVD picked with 4K reads as the server will store it", "4K UHD + DVD", caseFormatsText(DVD, listOf(UHD_4K)))
        assertEquals("DVD", caseFormatsText(DVD, emptyList()))
        assertEquals("Not sure", caseFormatsText(null, emptyList()))
    }

    // MARK: The add sheet

    @Test
    fun aFilmsAdd_sendsItsAnswer() {
        val sheet = AddToLibraryState(isTV = false).withFormat(UHD_4K)
            .copy(case = CaseAnswer().answering(true).toggling(DIGITAL).toggling(BLURAY))

        assertEquals(
            listOf(AddToLibraryRequest(UHD_4K, ItemCondition.UNKNOWN, seasons = null, alsoIncludes = listOf(BLURAY, DIGITAL))),
            sheet.requests(),
        )
        assertEquals(
            listOf(AddToLibraryRequest(BLURAY, ItemCondition.UNKNOWN, seasons = null, alsoIncludes = emptyList())),
            AddToLibraryState(isTV = false).withFormat(BLURAY).requests(),
        )
    }

    @Test
    fun changingTheFormat_dropsItFromTheAnswer() {
        val sheet = AddToLibraryState(isTV = false).copy(case = CaseAnswer().answering(true).toggling(DVD).toggling(DIGITAL))
            .withFormat(DVD)
        assertEquals(setOf(DIGITAL), sheet.case.picked)
    }

    @Test
    fun yesWithNothingPicked_holdsSave_forAFilm() {
        val sheet = AddToLibraryState(isTV = false).withFormat(BLURAY).copy(case = CaseAnswer().answering(true))
        assertFalse(sheet.canSave)
        assertFalse(sheet.casesAnswered)
        assertTrue(sheet.copy(case = sheet.case.toggling(DVD)).canSave)
    }

    @Test
    fun pickedSeasons_eachAnswerForTheirOwnCase_andMatchingSeasonsAreOneAdd() {
        val picked = AddToLibraryState(isTV = true).withAllSeasons(false).toggling(1).toggling(2).toggling(3)
            .copy(seasonsConfirmed = true)
            .withSeasonFormat(1, UHD_4K).withSeasonCase(1, CaseAnswer().answering(true).toggling(BLURAY))
            .withSeasonFormat(2, UHD_4K)
            .withSeasonFormat(3, UHD_4K).withSeasonCase(3, CaseAnswer().answering(true).toggling(BLURAY))

        assertEquals(
            listOf(
                AddToLibraryRequest(UHD_4K, ItemCondition.UNKNOWN, seasons = listOf(1, 3), alsoIncludes = listOf(BLURAY)),
                AddToLibraryRequest(UHD_4K, ItemCondition.UNKNOWN, seasons = listOf(2), alsoIncludes = emptyList()),
            ),
            picked.requests(),
        )
    }

    @Test
    fun aSeasonsYesWithNothingPicked_holdsSave_onlyOnceTheSeasonsAreConfirmed() {
        val picked = AddToLibraryState(isTV = true).withAllSeasons(false).toggling(1).withSeasonFormat(1, BLURAY)
            .withSeasonCase(1, CaseAnswer().answering(true))
        assertTrue("the season's answer isn't shown yet", picked.casesAnswered)
        assertFalse(picked.copy(seasonsConfirmed = true).canSave)
        assertTrue(picked.copy(seasonsConfirmed = true).withSeasonCase(1, CaseAnswer()).canSave)
    }

    @Test
    fun aSeasonsNewFormat_isDroppedFromItsAnswer() {
        val picked = AddToLibraryState(isTV = true).withAllSeasons(false).toggling(1)
            .withSeasonCase(1, CaseAnswer().answering(true).toggling(DVD)).withSeasonFormat(1, DVD)
        assertEquals(emptySet<MediaFormat>(), picked.caseOf(1).picked)
        assertTrue(picked.caseOf(1).hasMore)
    }
}
