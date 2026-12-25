package com.flykpicks.android.ui.screens.search

import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.model.BarcodeScan
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.service.EditionService
import com.flykpicks.android.store.EditionTagStore
import com.flykpicks.android.testing.FakeBackPhotoReader
import com.flykpicks.android.testing.FakePhotoEncoder
import com.flykpicks.android.testing.LIBRARY_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.TestStores
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.movieItemJson
import com.flykpicks.android.testing.partsOf
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.tvItemJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val LOOKUP_PATH = "v1/search/barcode"
private const val SUBMIT_PATH = "v1/media/submissions"
private const val TAGS_PATH = "v1/editions/tags"
private const val LABELS_PATH = "v1/labels"
private const val DISPUTES_PATH = "v1/search/barcode/disputes"
private const val UPC = "012569593466"

/** EP-093's answer, cut down: two packaging tags, a cut, and a release tag. */
private const val TAGS_JSON = """[
  {"tag":"STEELBOOK","label":"Steelbook","group":"PACKAGING","keywords":["steelbook","steel book"]},
  {"tag":"BOX_SET","label":"Box set","group":"PACKAGING","keywords":["box set","boxset","complete series"]},
  {"tag":"DIRECTORS_CUT","label":"Director's cut","group":"CUT","keywords":["directors cut","director cut"]},
  {"tag":"LIMITED_EDITION","label":"Limited edition","group":"RELEASE","keywords":["limited"]}
]"""

/** The barcode sheet's steps, against the production networking stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class BarcodeScanViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var stores: TestStores
    private lateinit var vm: BarcodeScanViewModel
    private val main = UnconfinedTestDispatcher()
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val encoder = FakePhotoEncoder()
    private val backReader = FakeBackPhotoReader(setOf(UPC))

    private val heat = movieItemJson("heat", "Heat", "[80, 18]")
    private val peaks = tvItemJson("peaks", "Twin Peaks")

    /** A scan result since LIB-09: the title, the release's format and edition, and the caller's dispute. */
    private fun lookupJson(item: String, status: String = "PROVISIONAL", edition: String = "null") =
        """{"item":$item,"format":"BLURAY","alsoIncludes":[],"status":"$status","edition":$edition,"yourDispute":null}"""

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        stores = TestStores(net, appScope)
        val editions = EditionService(net.api())
        vm = BarcodeScanViewModel(
            BarcodeService(net.api(), net.genres),
            editions,
            EditionTagStore(editions),
            encoder,
            backReader,
            stores.genres,
            stores.search,
            stores.library,
        )
        routes.on(TAGS_PATH, json(TAGS_JSON))
        vm.open().await()
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = this?.let { runBlocking { it.join() } }

    /** Scans [UPC] into the form, the way a barcode nobody has mapped arrives there. */
    private fun scanUnknown() {
        routes.on(LOOKUP_PATH, errorJson(404, "not_found", "No catalog title is mapped to that barcode"))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
    }

    /** The case's front and back, as a 404's form needs. */
    private fun attachCasePhotos() {
        vm.attachPhoto(DiscPhotoKind.FRONT, "content://front").await()
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back").await()
    }

    // MARK: Lookup

    @Test
    fun aMappedBarcode_showsItsTitle_withGenreNames() {
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))

        val job = vm.onBarcodeScanned(UPC)
        job.await()

        val found = vm.phase as BarcodeScanPhase.Found
        assertEquals("Heat", found.item.title)
        assertEquals("Crime • Drama", found.item.genre)
        val request = routes.requestsTo(LOOKUP_PATH).single()
        assertEquals("the raw scanner string; the server normalizes it", UPC, request.url.queryParameter("upc"))
        assertEquals(FlykSource.SEARCH_BARCODE, request.headers[FlykSource.HEADER])
    }

    @Test
    fun aMappedBarcode_carriesItsReleasesEdition() {
        routes.on(
            LOOKUP_PATH,
            json(
                lookupJson(
                    heat,
                    edition = """{"editionName":"25th Anniversary Edition","editionTags":["STEELBOOK","LIMITED_EDITION"],"studioLabel":"Arrow Video","regionCode":null,"discCount":2,"outOfPrint":null}""",
                ),
            ),
        )
        vm.onBarcodeScanned(UPC).await()

        val edition = checkNotNull((vm.phase as BarcodeScanPhase.Found).edition)
        assertEquals("25th Anniversary Edition", edition.editionName)
        assertEquals(listOf("STEELBOOK", "LIMITED_EDITION"), edition.editionTags)
        assertEquals("Arrow Video", edition.studioLabel)
        assertEquals("Steelbook", vm.tagLabels["STEELBOOK"])
    }

    @Test
    fun aReviewedBarcode_showsItsTitle() {
        routes.on(LOOKUP_PATH, json(lookupJson(peaks, status = "VERIFIED")))
        vm.onBarcodeScanned(UPC).await()

        val found = vm.phase as BarcodeScanPhase.Found
        assertEquals(MediaType.TV, found.item.mediaType)
        assertEquals("Twin Peaks", found.item.title)
        assertNull(found.edition)
    }

    @Test
    fun anUnmappedBarcode_goesToAnEmptyForm_thatAsksForPhotos() {
        scanUnknown()
        assertEquals(UnknownTitleForm(), vm.form)
        assertNull(vm.submissionError)
        assertTrue(vm.photosRequired)
        assertEquals(listOf(DiscPhotoKind.FRONT, DiscPhotoKind.BACK), vm.form.requiredPhotos)
    }

    @Test
    fun aServerAnsweringTheBareTitle_asBeforeDep16_readsAsUnknown() {
        routes.on(LOOKUP_PATH, json(heat))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
    }

    @Test
    fun aFailedLookup_goesToTheFormToo_withoutAskingForPhotosYet() {
        routes.on(LOOKUP_PATH, status(500))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertFalse("the barcode may be on file; the server says if photos are needed", vm.photosRequired)
    }

    @Test
    fun whileALookupIsInFlight_furtherReadsAreIgnored() {
        val held = routes.hold(LOOKUP_PATH)
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))

        val job = vm.onBarcodeScanned(UPC)
        assertEquals(BarcodeScanPhase.Resolving(UPC), vm.phase)
        assertNull(vm.onBarcodeScanned("5051892000000"))

        held.countDown()
        job.await()
        assertTrue(vm.phase is BarcodeScanPhase.Found)
        assertEquals(1, routes.requestsTo(LOOKUP_PATH).size)
    }

    @Test
    fun scanningAgain_dropsTheLookupInFlight() {
        val held = routes.hold(LOOKUP_PATH)
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))
        val job = vm.onBarcodeScanned(UPC)
        routes.awaitRequests(LOOKUP_PATH, 1)

        vm.scanAgain()
        held.countDown()
        job.await()

        assertTrue(checkNotNull(job).isCancelled)
        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
    }

    @Test
    fun aClosedSheet_ignoresReads_andReopensOnTheCamera() {
        scanUnknown()
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()

        vm.close()
        assertFalse(vm.isOpen)
        assertNull(vm.onBarcodeScanned(UPC))

        vm.open()
        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
        assertEquals(UnknownTitleForm(), vm.form)
        assertTrue(vm.photos.isEmpty())
        assertFalse(vm.photosRequired)
        assertEquals("the tags are loaded once", 1, routes.requestsTo(TAGS_PATH).size)
    }

    // MARK: Submission

    @Test
    fun aFilm_isSubmittedAsMultipart_withItsHintsAndPhotos_andItsMatchIsShownToConfirm() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm {
            it.copy(
                title = "  Heat ",
                year = "1995",
                // Typed while "TV Show" was picked, then switched back: a film has no season.
                season = "2",
                format = MediaFormat.DVD,
                studioLabel = "   ",
            )
        }
        vm.setEditionName(" Director’s  Cut ")
        attachCasePhotos()

        vm.submit().await()

        val confirming = vm.phase as BarcodeScanPhase.Confirming
        assertEquals("Heat", confirming.item.title)
        val parts = partsOf(routes.requestsTo(SUBMIT_PATH).single())
        assertEquals(listOf("submission", "front", "back"), parts.keys.toList())
        val submission = parts.getValue("submission")
        assertTrue(submission.contentType.orEmpty(), submission.contentType.orEmpty().startsWith("application/json"))
        assertNull("the JSON part is a field, not a file", submission.fileName)
        assertEquals(
            """{"upc":"$UPC","title":"Heat","mediaType":"movie","year":1995,"format":"DVD","alsoIncludes":[],"editionName":"Director’s Cut","editionTags":["DIRECTORS_CUT"]}""",
            submission.text,
        )
        assertEquals("image/jpeg", parts.getValue("front").contentType)
        assertEquals("front.jpg", parts.getValue("front").fileName)
        assertEquals("jpeg:content://front", parts.getValue("front").text)
        assertEquals("jpeg:content://back", parts.getValue("back").text)
    }

    @Test
    fun aSeries_sendsItsSeason() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$peaks}"""))
        vm.editForm { it.copy(title = "Twin Peaks", mediaType = SubmissionMediaType.TV, season = "2") }
        attachCasePhotos()

        vm.submit().await()

        assertEquals(
            """{"upc":"$UPC","title":"Twin Peaks","mediaType":"tv","season":2}""",
            partsOf(routes.requestsTo(SUBMIT_PATH).single()).getValue("submission").text,
        )
    }

    /** CLI-61: the first submitter's answer to "Anything else in the case?" goes with the format. */
    @Test
    fun theCasesOtherFormats_areSent_andAYesWithNonePickedHoldsTheForm() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat").withFormat(MediaFormat.UHD_4K).copy(case = CaseAnswer().answering(true)) }
        attachCasePhotos()
        assertFalse(vm.canSubmit)

        vm.editForm { it.copy(case = it.case.toggling(MediaFormat.BLURAY)) }
        assertTrue(vm.canSubmit)
        vm.submit().await()

        assertEquals(
            """{"upc":"$UPC","title":"Heat","mediaType":"movie","format":"FOUR_K_ULTRA_HD","alsoIncludes":["BLURAY"]}""",
            partsOf(routes.requestsTo(SUBMIT_PATH).single()).getValue("submission").text,
        )
    }

    @Test
    fun theEditionsLabelAndDiscCount_areSent() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat", discCount = "1") }
        vm.setStudioLabel(" Arrow  Video ")
        attachCasePhotos()

        vm.submit().await()

        assertEquals(
            """{"upc":"$UPC","title":"Heat","mediaType":"movie","studioLabel":"Arrow Video","discCount":1}""",
            partsOf(routes.requestsTo(SUBMIT_PATH).single()).getValue("submission").text,
        )
    }

    @Test
    fun withoutTheFrontAndBack_aNewDiscCantBeSubmitted() {
        scanUnknown()
        vm.editForm { it.copy(title = "Heat") }
        assertFalse(vm.canSubmit)
        assertNull(vm.submit())

        vm.attachPhoto(DiscPhotoKind.FRONT, "content://front").await()
        assertFalse(vm.canSubmit)

        vm.attachPhoto(DiscPhotoKind.BACK, "content://back").await()
        assertTrue(vm.canSubmit)

        vm.removePhoto(DiscPhotoKind.FRONT)
        assertFalse(vm.canSubmit)
        assertTrue(routes.requestsTo(SUBMIT_PATH).isEmpty())
    }

    @Test
    fun moreThanOneDisc_needsThePhotoOfThemAll_andSendsIt() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat", discCount = "3") }
        attachCasePhotos()
        assertEquals(DiscPhotoKind.entries, vm.form.requiredPhotos)
        assertFalse(vm.canSubmit)

        vm.attachPhoto(DiscPhotoKind.DISCS, "content://discs").await()
        vm.submit().await()

        val parts = partsOf(routes.requestsTo(SUBMIT_PATH).single())
        assertEquals(listOf("submission", "front", "back", "discs"), parts.keys.toList())
        assertEquals("jpeg:content://discs", parts.getValue("discs").text)
        assertTrue(parts.getValue("submission").text.contains(""""discCount":3"""))
    }

    @Test
    fun theDiscsPhoto_isLeftOut_onceTheCountIsBackToOne() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat", discCount = "2") }
        attachCasePhotos()
        vm.attachPhoto(DiscPhotoKind.DISCS, "content://discs").await()
        vm.editForm { it.copy(discCount = "") }

        vm.submit().await()

        assertEquals(listOf("submission", "front", "back"), partsOf(routes.requestsTo(SUBMIT_PATH).single()).keys.toList())
    }

    @Test
    fun zeroDiscs_isRefusedOnTheForm() {
        scanUnknown()
        vm.editForm { it.copy(title = "Heat", discCount = "0") }
        attachCasePhotos()

        assertFalse(vm.form.isDiscCountValid)
        assertFalse(vm.canSubmit)
    }

    @Test
    fun withoutATitle_nothingIsSubmitted() {
        scanUnknown()
        vm.editForm { it.copy(title = "   ", year = "1995") }
        attachCasePhotos()

        assertNull(vm.submit())
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertTrue(routes.requestsTo(SUBMIT_PATH).isEmpty())
    }

    @Test
    fun afterAFailedLookup_theFormIsSentWithoutPhotos_andAsksForThemIfTheServerDoes() {
        routes.on(LOOKUP_PATH, status(500))
        vm.onBarcodeScanned(UPC).await()
        routes.on(
            SUBMIT_PATH,
            errorJson(400, "photo_required", "A photo of the front of the case is required (part 'front')"),
            json("""{"item":$heat}"""),
        )
        vm.editForm { it.copy(title = "Heat") }
        assertTrue(vm.canSubmit)

        vm.submit().await()

        assertEquals(listOf("submission"), partsOf(routes.requestsTo(SUBMIT_PATH).single()).keys.toList())
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertTrue(vm.photosRequired)
        assertFalse(vm.canSubmit)
        assertEquals(
            "This disc isn’t in our catalog yet. Add photos of the case’s front and back (and of the discs, if there’s more than one) to submit it.",
            vm.submissionError,
        )

        attachCasePhotos()
        vm.submit().await()

        assertTrue(vm.phase is BarcodeScanPhase.Confirming)
        assertEquals(listOf("submission", "front", "back"), partsOf(routes.requestsTo(SUBMIT_PATH).last()).keys.toList())
    }

    @Test
    fun noMatch_returnsToTheFilledForm_sayingWhy_withThePhotosKept() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(422, "no_match", "No catalog title could be matched from those details."))
        vm.editForm { it.copy(title = "Hezt", year = "1995") }
        attachCasePhotos()

        vm.submit().await()

        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertEquals("No TMDB match found. Try adjusting the title or year and searching again.", vm.submissionError)
        assertEquals("Hezt", vm.form.title)
        assertEquals("1995", vm.form.year)
        assertEquals(setOf(DiscPhotoKind.FRONT, DiscPhotoKind.BACK), vm.photos.keys)
    }

    @Test
    fun anUnavailableProvider_saysSo() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(502, "upstream_error", "Provider down"))
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()

        vm.submit().await()

        assertEquals("TMDB is temporarily unavailable. Please try again in a moment.", vm.submissionError)
    }

    @Test
    fun theServersPhotoAndEditionRefusals_readAsTheAppsOwnWords() {
        scanUnknown()
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        val answers = listOf(
            errorJson(400, "photo_unreadable", "The 'back' photo can't be read") to
                "One of the photos couldn’t be read. Retake it and try again.",
            errorJson(400, "photo_unsupported_type", "The 'front' photo must be a JPEG or PNG") to
                "One of the photos isn’t a JPEG or PNG. Retake it and try again.",
            errorJson(400, "photo_dimensions_invalid", "The 'front' photo is over 40 megapixels") to
                "One of the photos is too large or too small. Retake it and try again.",
            errorJson(413, "upload_too_large", "Too large") to
                "The photos are too large to send. Retake them and try again.",
            errorJson(400, "invalid_edition_name", "editionName can't contain a link") to
                "The edition name can’t hold a link or unusual characters, and can be up to 120 characters.",
            errorJson(400, "invalid_studio_label", "studioLabel is longer than 100 characters") to
                "The label can’t hold a link or unusual characters, and can be up to 100 characters.",
            errorJson(400, "invalid_disc_count", "discCount must be from 1 to 999") to
                "The number of discs has to be from 1 to 999.",
            errorJson(503, "server_busy", "Busy") to
                "We’re busy processing photos right now. Try again in a few seconds.",
            rateLimitedJson("Too many photo uploads. Try again in a minute.") to
                "Too many photo uploads. Try again in a minute.",
        )
        for ((answer, message) in answers) {
            routes.on(SUBMIT_PATH, answer)
            vm.submit().await()
            assertEquals(message, vm.submissionError)
            assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        }
    }

    @Test
    fun aRefusedTag_reloadsTheTags_andDropsTheOnesTheServerNoLongerHas() {
        scanUnknown()
        vm.editForm { it.copy(title = "Heat") }
        vm.toggleTag("STEELBOOK")
        vm.toggleTag("BOX_SET")
        attachCasePhotos()
        routes.on(SUBMIT_PATH, errorJson(400, "invalid_edition_tag", "Unknown edition tag: BOX_SET"))
        routes.on(TAGS_PATH, json("""[{"tag":"STEELBOOK","label":"Steelbook","group":"PACKAGING","keywords":["steelbook"]}]"""))

        vm.submit().await()
        routes.awaitRequests(TAGS_PATH, 2)
        // The form is trimmed after the fresh list lands.
        waitUntil { vm.tags.size == 1 && vm.form.editionTags == setOf("STEELBOOK") }

        assertEquals("One of the edition tags isn’t one we know. Pick the tags again and resubmit.", vm.submissionError)
        assertEquals(setOf("STEELBOOK"), vm.form.editionTags)
    }

    @Test
    fun aNewSubmission_clearsTheLastError() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(502, "upstream_error", "Provider down"), json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        vm.submit().await()

        val held = routes.hold(SUBMIT_PATH)
        val job = vm.submit()
        assertEquals(BarcodeScanPhase.Submitting, vm.phase)
        assertNull(vm.submissionError)
        held.countDown()
        job.await()
        assertTrue(vm.phase is BarcodeScanPhase.Confirming)
    }

    @Test
    fun rejectingTheMatch_goesBackToTheFormAsSubmitted() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat", year = "1996") }
        attachCasePhotos()
        vm.submit().await()

        vm.backToForm()

        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertEquals("1996", vm.form.year)
        assertEquals(setOf(DiscPhotoKind.FRONT, DiscPhotoKind.BACK), vm.photos.keys)
    }

    @Test
    fun theFormCanOnlyBeEditedWhileShowing() {
        vm.editForm { it.copy(title = "Heat") }
        vm.setEditionName("Steelbook")
        assertNull(vm.attachPhoto(DiscPhotoKind.FRONT, "content://front"))
        assertEquals(UnknownTitleForm(), vm.form)
        assertTrue(vm.photos.isEmpty())
    }

    @Test
    fun scanningAgain_clearsTheFormAndPhotos() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(422, "no_match", "No match"))
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        vm.submit().await()

        vm.scanAgain()

        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
        assertEquals(UnknownTitleForm(), vm.form)
        assertNull(vm.submissionError)
        assertTrue(vm.photos.isEmpty())
        assertNull(vm.backPhotoCheck)
    }

    @Test
    fun closingWhileSubmitting_dropsTheAnswer() {
        scanUnknown()
        val held = routes.hold(SUBMIT_PATH)
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        val job = vm.submit()
        routes.awaitRequests(SUBMIT_PATH, 1)

        vm.close()
        held.countDown()
        job.await()

        assertFalse(vm.isOpen)
        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
    }

    // MARK: Edition tags and labels

    @Test
    fun theEditionName_picksTheTagsItSuggests() {
        scanUnknown()
        assertEquals(listOf("STEELBOOK", "BOX_SET", "DIRECTORS_CUT", "LIMITED_EDITION"), vm.tags.map { it.tag })

        vm.setEditionName("Limited Director’s Cut Steel-Book")

        assertEquals(setOf("DIRECTORS_CUT", "LIMITED_EDITION", "STEELBOOK"), vm.form.editionTags)
    }

    @Test
    fun aSuggestedTag_goesAgainWhenItsWordIsDeleted() {
        scanUnknown()
        vm.setEditionName("Limited Steelbook")
        vm.setEditionName("Steelbook")
        assertEquals(setOf("STEELBOOK"), vm.form.editionTags)
    }

    @Test
    fun onlyWholeWords_suggestATag() {
        scanUnknown()
        vm.setEditionName("Unlimited")
        assertTrue(vm.form.editionTags.isEmpty())
    }

    @Test
    fun aTagTheUserCleared_staysCleared_asTheyKeepTyping() {
        scanUnknown()
        vm.setEditionName("Limited")
        vm.toggleTag("LIMITED_EDITION")
        vm.setEditionName("Limited Edition")
        assertTrue(vm.form.editionTags.isEmpty())
    }

    @Test
    fun aTagTheUserPicked_staysPicked_whateverTheName() {
        scanUnknown()
        vm.toggleTag("BOX_SET")
        vm.setEditionName("Limited")
        vm.setEditionName("")
        assertEquals(setOf("BOX_SET"), vm.form.editionTags)
    }

    @Test
    fun withoutTheTagList_theFormStillWorks_andTheNextScanTriesAgain() {
        vm.close()
        val fresh = EditionService(net.api())
        vm = BarcodeScanViewModel(
            BarcodeService(net.api(), net.genres), fresh, EditionTagStore(fresh), encoder, backReader, stores.genres, stores.search,
            stores.library,
        )
        routes.on(TAGS_PATH, status(500))
        vm.open().await()
        scanUnknown()
        vm.setEditionName("Steelbook")
        assertTrue(vm.tags.isEmpty())
        assertTrue(vm.form.editionTags.isEmpty())

        routes.on(TAGS_PATH, json(TAGS_JSON))
        vm.open().await()
        assertEquals(4, vm.tags.size)
    }

    @Test
    fun theLabelField_suggestsApprovedLabels_afterAPause() {
        scanUnknown()
        routes.on(LABELS_PATH, json("""{"items":[{"labelId":"l1","name":"Arrow Video"},{"labelId":"l2","name":"Arrow Academy"},{"labelId":"l3","name":"arr"}]}"""))

        val job = vm.setStudioLabel("arr")
        assertTrue("nothing is asked for while typing", routes.requestsTo(LABELS_PATH).isEmpty())
        main.scheduler.advanceTimeBy(BarcodeScanViewModel.LABEL_DEBOUNCE_MILLIS + 1)
        job.await()

        assertEquals("arr", routes.requestsTo(LABELS_PATH).single().url.queryParameter("q"))
        assertEquals("what's typed isn't suggested back", listOf("Arrow Video", "Arrow Academy"), vm.labelSuggestions)

        vm.pickLabel("Arrow Video")
        assertEquals("Arrow Video", vm.form.studioLabel)
        assertTrue(vm.labelSuggestions.isEmpty())
    }

    @Test
    fun typingOnBeforeThePause_asksOnlyForTheLatestText() {
        scanUnknown()
        routes.on(LABELS_PATH, json("""{"items":[{"labelId":"l1","name":"Criterion Collection"}]}"""))

        val first = vm.setStudioLabel("Cr")
        val second = vm.setStudioLabel("Crit")
        main.scheduler.advanceTimeBy(BarcodeScanViewModel.LABEL_DEBOUNCE_MILLIS + 1)
        second.await()

        assertTrue(checkNotNull(first).isCancelled)
        assertEquals("Crit", routes.requestsTo(LABELS_PATH).single().url.queryParameter("q"))
        assertEquals(listOf("Criterion Collection"), vm.labelSuggestions)
    }

    @Test
    fun aShortOrFailedLabelSearch_suggestsNothing_andTheTextStillGoes() {
        scanUnknown()
        assertNull(vm.setStudioLabel("A"))

        routes.on(LABELS_PATH, status(500))
        val job = vm.setStudioLabel("Some Label Nobody Has")
        main.scheduler.advanceTimeBy(BarcodeScanViewModel.LABEL_DEBOUNCE_MILLIS + 1)
        job.await()

        assertTrue(vm.labelSuggestions.isEmpty())
        assertEquals("Some Label Nobody Has", vm.form.studioLabel)
    }

    // MARK: Photos

    @Test
    fun aPhotoThatCantBeRead_saysSo_andIsntKept() {
        scanUnknown()
        encoder.unreadable += "content://broken"

        vm.attachPhoto(DiscPhotoKind.FRONT, "content://broken").await()

        assertEquals("Couldn't read that photo. Try another one.", vm.photoError)
        assertTrue(vm.photos.isEmpty())
        assertNull(vm.preparingPhoto)
    }

    @Test
    fun theBackPhoto_isReadForTheScannedBarcode() {
        scanUnknown()

        // An EAN-13 read of the scanned UPC-A is the same barcode.
        backReader.found = setOf("0$UPC")
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back").await()
        assertEquals(BackPhotoCheck.MATCH, vm.backPhotoCheck)

        backReader.found = setOf("5051892000000")
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back-2").await()
        assertEquals(BackPhotoCheck.MISMATCH, vm.backPhotoCheck)

        backReader.found = emptySet()
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back-3").await()
        assertEquals(BackPhotoCheck.NOT_FOUND, vm.backPhotoCheck)

        // The reader couldn't run: no warning either way.
        backReader.found = null
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back-4").await()
        assertNull(vm.backPhotoCheck)
    }

    @Test
    fun theBackPhotosCheck_neverStopsTheSubmission() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        backReader.found = emptySet()
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        assertEquals(BackPhotoCheck.NOT_FOUND, vm.backPhotoCheck)

        vm.submit().await()

        assertTrue(vm.phase is BarcodeScanPhase.Confirming)
    }

    @Test
    fun removingTheBackPhoto_clearsItsCheck() {
        scanUnknown()
        backReader.found = emptySet()
        vm.attachPhoto(DiscPhotoKind.BACK, "content://back").await()

        vm.removePhoto(DiscPhotoKind.BACK)

        assertNull(vm.backPhotoCheck)
        assertTrue(vm.photos.isEmpty())
    }

    @Test
    fun aRetake_replacesThePhoto() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat") }
        attachCasePhotos()
        vm.attachPhoto(DiscPhotoKind.FRONT, "content://front-again").await()

        vm.submit().await()

        assertEquals("jpeg:content://front-again", partsOf(routes.requestsTo(SUBMIT_PATH).single()).getValue("front").text)
    }

    @Test
    fun aCameraThatCantOpen_saysWhy() {
        scanUnknown()
        vm.photoUnavailable("Allow camera access in Settings to take the photo, or choose one from your photos.")
        assertEquals("Allow camera access in Settings to take the photo, or choose one from your photos.", vm.photoError)
    }

    // MARK: Opening the title

    @Test
    fun viewingAFoundTitle_closesTheSheet_andTheDetailScreenHasItAtOnce() {
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))
        routes.on("v1/media/heat", json(heat))
        vm.onBarcodeScanned(UPC).await()

        val accepted = vm.accept()

        assertEquals("heat", accepted?.item?.flyksId)
        assertFalse(vm.isOpen)
        val detail = stores.searchDetail("heat", FlykSource.SEARCH_BARCODE)
        assertEquals("Heat", detail.item?.title)
        assertEquals("the add sends the barcode, as the release's", BarcodeScan(UPC, MediaFormat.BLURAY), detail.scan)
        routes.awaitRequests("v1/media/heat", 1)
        assertEquals(FlykSource.SEARCH_BARCODE, routes.requestsTo("v1/media/heat").single().headers[FlykSource.HEADER])
    }

    @Test
    fun acceptingAConfirmedMatch_opensIt() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$peaks}"""))
        vm.editForm { it.copy(title = "Twin Peaks", mediaType = SubmissionMediaType.TV) }
        attachCasePhotos()
        vm.submit().await()

        assertEquals("peaks", vm.accept()?.item?.flyksId)
        assertEquals("Twin Peaks", stores.search.item("peaks")?.title)
    }

    /** CLI-62: the add after the disc form takes the case as submitted, its highest tier the copy's format. */
    @Test
    fun aConfirmedMatch_carriesTheSubmittedCase_highestTierFirst() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm {
            it.copy(title = "Heat").withFormat(MediaFormat.BLURAY)
                .copy(case = CaseAnswer().answering(true).toggling(MediaFormat.DIGITAL).toggling(MediaFormat.UHD_4K))
        }
        attachCasePhotos()
        vm.submit().await()
        vm.editForm { it.copy(title = "Edited after sending") }

        val accepted = vm.accept()

        assertEquals(BarcodeScan(UPC, MediaFormat.UHD_4K, listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL)), accepted?.scan)
        assertEquals(accepted?.scan, stores.search.scan("heat"))
    }

    /** DEC-09 on the disc form: "Not sure" goes as UNKNOWN, with nothing else in the case. */
    @Test
    fun notSure_isSentAsUnknown_andTheAddAsksAgain() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat").withFormat(MediaFormat.UNKNOWN) }
        attachCasePhotos()

        vm.submit().await()

        assertEquals(
            """{"upc":"$UPC","title":"Heat","mediaType":"movie","format":"UNKNOWN","alsoIncludes":[]}""",
            partsOf(routes.requestsTo(SUBMIT_PATH).single()).getValue("submission").text,
        )
        assertEquals(BarcodeScan(UPC, MediaFormat.UNKNOWN), vm.accept()?.scan)
    }

    @Test
    fun aFoundReleaseWithNoFormat_isAddedAsUnknown() {
        routes.on(LOOKUP_PATH, json("""{"item":$heat,"format":"UNKNOWN","alsoIncludes":[],"status":"PROVISIONAL","edition":null,"yourDispute":null}"""))
        vm.onBarcodeScanned(UPC).await()

        assertEquals(BarcodeScan(UPC, MediaFormat.UNKNOWN), vm.accept()?.scan)
    }

    /** CLI-62 (as iOS CLI-33 (g)): an add whose barcode left the catalog opens the form for it, photos and all. */
    @Test
    fun aBarcodeGoneFromTheCatalog_opensTheFormForIt_askingForPhotos() {
        vm.close()

        vm.openForm(UPC, "heat").await()

        assertTrue(vm.isOpen)
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertTrue(vm.photosRequired)
        assertEquals("heat", vm.addingTo)
        assertEquals("This barcode isn’t in our catalog any more. Tell us about the disc to add it.", vm.submissionError)
        assertEquals("the form starts empty", UnknownTitleForm(), vm.form)
    }

    @Test
    fun withNoTitleShowing_thereIsNothingToOpen() {
        scanUnknown()
        assertNull(vm.accept())
        assertTrue(vm.isOpen)
    }

    @Test
    fun theScannedTitle_isForgottenWithTheSearch() {
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))
        vm.onBarcodeScanned(UPC).await()
        vm.accept()

        stores.search.reset()

        assertNull(stores.search.item("heat"))
    }

    // MARK: Disputes (CLI-60)

    /** The user's open report, as the scan's `yourDispute` and EP-029d's answer carry it. */
    private fun disputeJson(fields: String = "[\"FORMAT\"]", proposed: String = """{"format":"DVD","alsoIncludes":[]}""") =
        """{"reviewId":"r1","upc":"00012569593466","status":"OPEN","fields":$fields,"proposed":$proposed,"createdAt":"2026-12-24T10:00:00Z","updatedAt":"2026-12-24T10:00:00Z"}"""

    /** One release of a title, as EP-030b lists it. */
    private fun releaseJson(upc: String, seasons: String) =
        """{"mediaReleaseId":"rel-$upc","upc":"$upc","format":"BLURAY","alsoIncludes":[],"status":"PROVISIONAL","edition":{"editionName":null,"editionTags":[],"studioLabel":null,"regionCode":null,"discCount":null,"outOfPrint":null},"seasons":$seasons}"""

    /** Scans [UPC] to [item]'s title, with the release's [edition] and the user's [yourDispute]. */
    private fun scanFound(item: String = heat, edition: String = "null", yourDispute: String = "null") {
        routes.on(
            LOOKUP_PATH,
            json("""{"item":$item,"format":"BLURAY","alsoIncludes":["DIGITAL"],"status":"PROVISIONAL","edition":$edition,"yourDispute":$yourDispute}"""),
        )
        vm.onBarcodeScanned(UPC).await()
        assertTrue(vm.phase is BarcodeScanPhase.Found)
    }

    private val form get() = checkNotNull(vm.dispute.form)

    @Test
    fun aScan_carriesTheReleasesFormats_andTheUsersOwnReport() {
        routes.on(
            LOOKUP_PATH,
            json("""{"item":$heat,"format":"FOUR_K_ULTRA_HD","alsoIncludes":["BLURAY","DIGITAL"],"status":"VERIFIED","edition":null,"yourDispute":${disputeJson()}}"""),
        )
        vm.onBarcodeScanned(UPC).await()

        val found = vm.phase as BarcodeScanPhase.Found
        assertEquals(MediaFormat.UHD_4K, found.format)
        assertEquals(listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL), found.alsoIncludes)
        assertEquals(listOf("FORMAT"), found.yourDispute?.fields)
    }

    @Test
    fun aReleaseWithNoFormatNamed_hasNone() {
        routes.on(LOOKUP_PATH, json("""{"item":$heat,"format":"UNKNOWN","alsoIncludes":[],"status":"PROVISIONAL","edition":null,"yourDispute":null}"""))
        vm.onBarcodeScanned(UPC).await()

        assertNull((vm.phase as BarcodeScanPhase.Found).format)
    }

    @Test
    fun aMovieDispute_opensOnTheRelease_withoutReadingItsReleases() {
        scanFound(edition = """{"editionName":"Director's Definitive Edition","editionTags":["DIRECTORS_CUT"],"studioLabel":"Fox","regionCode":"A","discCount":2,"outOfPrint":true}""")

        vm.startDispute().await()

        assertTrue(vm.phase is BarcodeScanPhase.Disputing)
        val f = form.fields
        assertEquals("Heat", f.title)
        assertEquals(SubmissionMediaType.MOVIE, f.mediaType)
        assertEquals("", f.year)
        assertEquals("1995", form.release.year)
        assertEquals(MediaFormat.BLURAY, f.format)
        assertEquals(setOf(MediaFormat.DIGITAL), f.alsoIncludes)
        assertEquals("Director's Definitive Edition", f.editionName)
        assertEquals(setOf("DIRECTORS_CUT"), f.editionTags)
        assertEquals("2", f.discCount)
        assertTrue(f.outOfPrint)
        assertEquals("the scan's raw string is what the dispute sends", UPC, form.release.upc)
        assertTrue("a movie has no seasons to read", routes.requestsTo("v1/media/heat/releases").isEmpty())
    }

    @Test
    fun aSeriesDispute_readsItsReleasesSeasons_matchedByBarcode() {
        scanFound(item = peaks)
        routes.on("v1/media/peaks/releases", json("[${releaseJson("012569593467", "[9]")},${releaseJson("0012569593466", "[2,1]")}]"))

        vm.startDispute().await()

        assertEquals("1, 2", form.fields.seasons)
        assertEquals(listOf(2, 1), form.release.seasons)
        assertEquals(SubmissionMediaType.TV, form.fields.mediaType)
    }

    @Test
    fun aSeriesWhoseReleasesCantBeRead_startsItsSeasonsBlank() {
        scanFound(item = peaks)
        routes.on("v1/media/peaks/releases", status(500))

        vm.startDispute().await()

        assertTrue(vm.phase is BarcodeScanPhase.Disputing)
        assertEquals("", form.fields.seasons)
        assertNull(form.release.seasons)
    }

    @Test
    fun sendingAReport_postsOnlyWhatChanged_andTheResultShowsItUnderReview() {
        scanFound()
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, json(disputeJson(fields = "[\"FORMAT\",\"DISC_COUNT\"]", proposed = """{"format":"DVD","alsoIncludes":[],"discCount":2}""")))

        vm.dispute.edit { it.copy(format = MediaFormat.DVD, alsoIncludes = emptySet(), discCount = "2") }
        vm.sendDispute().await()

        assertEquals("""{"upc":"$UPC","format":"DVD","alsoIncludes":[],"discCount":2}""", routes.bodyOf(DISPUTES_PATH))
        val found = vm.phase as BarcodeScanPhase.Found
        assertEquals(listOf("FORMAT", "DISC_COUNT"), found.yourDispute?.fields)
        assertEquals("Heat", found.item.title)
        assertNull(vm.dispute.form)
        assertTrue("only a title dispute moves copies", routes.requestsTo(LIBRARY_PATH).isEmpty())
    }

    @Test
    fun aTitleDispute_readsTheWholeLibraryAgain() {
        scanFound()
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, json(disputeJson(fields = "[\"TITLE\"]", proposed = """{"mediaItemFlyksID":"heat2","title":"Heat 2","mediaType":"movie"}""")))
        routes.on(LIBRARY_PATH, json("""{"items":[],"page":1,"totalPages":0,"totalItems":0}"""))

        vm.dispute.edit { it.copy(title = "Heat 2", year = "2026") }
        vm.sendDispute().await()

        assertEquals("""{"upc":"$UPC","title":"Heat 2","mediaType":"movie","year":2026}""", routes.bodyOf(DISPUTES_PATH))
        routes.awaitRequests(LIBRARY_PATH, 1)
        assertTrue("the full read, never the title's (a library view)", routes.requestsTo("$LIBRARY_PATH/heat").isEmpty())
    }

    @Test
    fun changingTheReport_startsFromIt_andSendsItAgain() {
        scanFound(yourDispute = disputeJson())
        vm.startDispute().await()
        assertEquals(MediaFormat.DVD, form.fields.format)
        assertEquals(emptySet<MediaFormat>(), form.fields.alsoIncludes)
        assertFalse(vm.dispute.canSend)

        routes.on(DISPUTES_PATH, json(disputeJson()))
        vm.dispute.edit { it.copy(regionCode = "B") }
        vm.sendDispute().await()

        assertEquals("""{"upc":"$UPC","format":"DVD","alsoIncludes":[],"regionCode":"B"}""", routes.bodyOf(DISPUTES_PATH))
    }

    @Test
    fun aRefusedReport_staysOnTheForm_inTheAgreedWords() {
        scanFound()
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, errorJson(422, "season_not_found", "A movie has no seasons"))

        vm.dispute.edit { it.copy(discCount = "3") }
        vm.sendDispute().await()

        assertTrue(vm.phase is BarcodeScanPhase.Disputing)
        assertEquals("A movie has no seasons. Clear the seasons, or change the type to TV Show.", vm.dispute.error)
        assertEquals("3", form.fields.discCount)
        assertFalse(vm.dispute.isSending)
    }

    @Test
    fun aRefusedTag_reloadsTheTags() {
        scanFound()
        vm.startDispute().await()
        routes.on(DISPUTES_PATH, errorJson(400, "invalid_edition_tag", "Unknown tag"))
        routes.on(TAGS_PATH, json(TAGS_JSON))

        vm.dispute.edit { it.copy(editionTags = setOf("STEELBOOK")) }
        vm.sendDispute().await()

        assertEquals("One of the edition tags isn’t one we know. Pick the tags again and resubmit.", vm.dispute.error)
        routes.awaitRequests(TAGS_PATH, 2)
    }

    @Test
    fun aFormThatChangesNothingTheServerKeeps_keepsSendOff() {
        scanFound()
        vm.startDispute().await()

        // The type is only a hint for a changed title: the form changed, the report didn't.
        vm.dispute.edit { it.copy(mediaType = SubmissionMediaType.TV) }
        assertTrue(vm.dispute.form!!.hasChanges)
        assertFalse(vm.dispute.canSend)
        assertNull(vm.sendDispute())

        assertNull(vm.dispute.error)
        assertTrue(routes.requestsTo(DISPUTES_PATH).isEmpty())
    }

    @Test
    fun cancellingTheForm_goesBackToTheResult() {
        scanFound()
        vm.startDispute().await()
        vm.dispute.edit { it.copy(discCount = "4") }

        vm.cancelDispute()

        assertEquals("Heat", (vm.phase as BarcodeScanPhase.Found).item.title)
        assertNull(vm.dispute.form)
        vm.startDispute().await()
        assertEquals("the form opens afresh", "", form.fields.discCount)
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "condition not met in 10 s" }
            Thread.sleep(5)
        }
    }
}

