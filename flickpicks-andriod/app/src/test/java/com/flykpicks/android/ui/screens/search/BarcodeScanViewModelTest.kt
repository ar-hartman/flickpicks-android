package com.flykpicks.android.ui.screens.search

import androidx.lifecycle.SavedStateHandle
import com.flykpicks.android.api.endpoints.FlykSource
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.service.BarcodeService
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.TestStores
import com.flykpicks.android.testing.errorJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.movieItemJson
import com.flykpicks.android.testing.status
import com.flykpicks.android.testing.tvItemJson
import com.flykpicks.android.ui.navigation.NavRoutes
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
private const val UPC = "012569593466"

/** The barcode sheet's steps, against the production networking stack. */
@OptIn(ExperimentalCoroutinesApi::class)
class BarcodeScanViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private lateinit var stores: TestStores
    private lateinit var vm: BarcodeScanViewModel
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val heat = movieItemJson("heat", "Heat", "[80, 18]")
    private val peaks = tvItemJson("peaks", "Twin Peaks")

    /** A scan result since DEP-16: the title inside an envelope with the barcode's consensus. */
    private fun lookupJson(item: String, status: String = "CONFIRMED") =
        """{"item":$item,"status":"$status","votes":3,"votesAgainst":1,"alternatives":[],"yourVote":null}"""

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
        stores = TestStores(net, appScope)
        vm = BarcodeScanViewModel(BarcodeService(net.api(), net.genres), stores.genres, stores.search)
        vm.open()
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun Job?.await() = runBlocking { checkNotNull(this@await).join() }

    /** Scans [UPC] into the form, the way a barcode nobody has mapped arrives there. */
    private fun scanUnknown() {
        routes.on(LOOKUP_PATH, errorJson(404, "not_found", "No catalog title is mapped to that barcode"))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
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
    fun aDisputedBarcode_stillShowsItsLeadingTitle() {
        routes.on(LOOKUP_PATH, json(lookupJson(peaks, status = "DISPUTED")))
        vm.onBarcodeScanned(UPC).await()

        val found = vm.phase as BarcodeScanPhase.Found
        assertEquals(MediaType.TV, found.item.mediaType)
        assertEquals("Twin Peaks", found.item.title)
    }

    @Test
    fun anUnmappedBarcode_goesToAnEmptyForm() {
        scanUnknown()
        assertEquals(UnknownTitleForm(), vm.form)
        assertNull(vm.submissionError)
    }

    @Test
    fun aServerAnsweringTheBareTitle_asBeforeDep16_readsAsUnknown() {
        routes.on(LOOKUP_PATH, json(heat))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
    }

    @Test
    fun aFailedLookup_goesToTheFormToo_asOnIos() {
        routes.on(LOOKUP_PATH, status(500))
        vm.onBarcodeScanned(UPC).await()
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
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

        vm.close()
        assertFalse(vm.isOpen)
        assertNull(vm.onBarcodeScanned(UPC))

        vm.open()
        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
        assertEquals(UnknownTitleForm(), vm.form)
    }

    // MARK: Submission

    @Test
    fun aFilm_isSubmittedWithItsHints_andItsMatchIsShownToConfirm() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm {
            it.copy(
                title = "  Heat ",
                year = "1995",
                // Typed while "TV Show" was picked, then switched back: a film has no season.
                season = "2",
                format = MediaFormat.DVD,
                edition = " Director’s Cut ",
                distributor = "   ",
            )
        }

        vm.submit().await()

        val confirming = vm.phase as BarcodeScanPhase.Confirming
        assertEquals("Heat", confirming.item.title)
        assertEquals(
            """{"upc":"$UPC","title":"Heat","mediaType":"movie","year":1995,"format":"DVD","edition":"Director’s Cut"}""",
            routes.bodyOf(SUBMIT_PATH),
        )
    }

    @Test
    fun aSeries_sendsItsSeason() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$peaks}"""))
        vm.editForm { it.copy(title = "Twin Peaks", mediaType = SubmissionMediaType.TV, season = "2") }

        vm.submit().await()

        assertEquals(
            """{"upc":"$UPC","title":"Twin Peaks","mediaType":"tv","season":2,"format":"BLURAY"}""",
            routes.bodyOf(SUBMIT_PATH),
        )
    }

    @Test
    fun withoutATitle_nothingIsSubmitted() {
        scanUnknown()
        vm.editForm { it.copy(title = "   ", year = "1995") }

        assertNull(vm.submit())
        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertTrue(routes.requestsTo(SUBMIT_PATH).isEmpty())
    }

    @Test
    fun noMatch_returnsToTheFilledForm_sayingWhy() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(422, "no_match", "No catalog title could be matched from those details."))
        vm.editForm { it.copy(title = "Hezt", year = "1995") }

        vm.submit().await()

        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertEquals("No TMDB match found. Try adjusting the title or year and searching again.", vm.submissionError)
        assertEquals("Hezt", vm.form.title)
        assertEquals("1995", vm.form.year)
    }

    @Test
    fun anUnavailableProvider_saysSo() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(502, "upstream_error", "Provider down"))
        vm.editForm { it.copy(title = "Heat") }

        vm.submit().await()

        assertEquals("TMDB is temporarily unavailable. Please try again in a moment.", vm.submissionError)
    }

    @Test
    fun aNewSubmission_clearsTheLastError() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(502, "upstream_error", "Provider down"), json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat") }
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
        vm.submit().await()

        vm.backToForm()

        assertEquals(BarcodeScanPhase.Unknown(UPC), vm.phase)
        assertEquals("1996", vm.form.year)
    }

    @Test
    fun theFormCanOnlyBeEditedWhileShowing() {
        vm.editForm { it.copy(title = "Heat") }
        assertEquals(UnknownTitleForm(), vm.form)
    }

    @Test
    fun scanningAgain_clearsTheForm() {
        scanUnknown()
        routes.on(SUBMIT_PATH, errorJson(422, "no_match", "No match"))
        vm.editForm { it.copy(title = "Heat") }
        vm.submit().await()

        vm.scanAgain()

        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
        assertEquals(UnknownTitleForm(), vm.form)
        assertNull(vm.submissionError)
    }

    @Test
    fun closingWhileSubmitting_dropsTheAnswer() {
        scanUnknown()
        val held = routes.hold(SUBMIT_PATH)
        routes.on(SUBMIT_PATH, json("""{"item":$heat}"""))
        vm.editForm { it.copy(title = "Heat") }
        val job = vm.submit()
        routes.awaitRequests(SUBMIT_PATH, 1)

        vm.close()
        held.countDown()
        job.await()

        assertFalse(vm.isOpen)
        assertEquals(BarcodeScanPhase.Scanning, vm.phase)
    }

    // MARK: Opening the title

    @Test
    fun viewingAFoundTitle_closesTheSheet_andTheDetailScreenHasItAtOnce() {
        routes.on(LOOKUP_PATH, json(lookupJson(heat)))
        routes.on("v1/media/heat", json(heat))
        vm.onBarcodeScanned(UPC).await()

        val item = vm.accept()

        assertEquals("heat", item?.flyksId)
        assertFalse(vm.isOpen)
        val detail = SearchItemDetailViewModel(
            SavedStateHandle(mapOf(NavRoutes.ARG_FLYKS_ID to "heat", NavRoutes.ARG_SOURCE to FlykSource.SEARCH_BARCODE)),
            stores.search,
            stores.recommendations,
            stores.library,
            stores.asset,
            appScope,
        )
        assertEquals("Heat", detail.item?.title)
        routes.awaitRequests("v1/media/heat", 1)
        assertEquals(FlykSource.SEARCH_BARCODE, routes.requestsTo("v1/media/heat").single().headers[FlykSource.HEADER])
    }

    @Test
    fun acceptingAConfirmedMatch_opensIt() {
        scanUnknown()
        routes.on(SUBMIT_PATH, json("""{"item":$peaks}"""))
        vm.editForm { it.copy(title = "Twin Peaks", mediaType = SubmissionMediaType.TV) }
        vm.submit().await()

        assertEquals("peaks", vm.accept()?.flyksId)
        assertEquals("Twin Peaks", stores.search.item("peaks")?.title)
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
}
