package com.flykpicks.android.service

import com.flykpicks.android.api.ApiError
import com.flykpicks.android.api.endpoints.BarcodeSubmission
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.MFAError
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.model.profile.MembershipError
import com.flykpicks.android.model.profile.OrderCreationType
import com.flykpicks.android.model.profile.OrderError
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.mfaRejection
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.status
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Per-endpoint status → typed error mapping, mirroring the iOS services. */
class ServiceErrorMappingTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun failure(block: suspend () -> Unit): Throwable? = runBlocking { runCatching { block() }.exceptionOrNull() }

    private val deadline = Instant.parse("2026-10-07T21:05:00Z")

    @Test
    fun mfaDisable_mapsTheServersCodes() {
        val security = SecurityService(net.api())
        server.enqueue(mfaRejection(400, "invalid_password"))
        assertEquals(MFAError.DisableWrongPassword, failure { security.disable(MFAMethod.TOTP, "pw") })
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/base/v1/users/me/mfa/totp/disable", request.url.encodedPath)
        assertEquals("""{"password":"pw"}""", request.body!!.utf8())

        server.enqueue(mfaRejection(409, "last_method_cannot_disable"))
        assertEquals(MFAError.DisableLastMethod, failure { security.disable(MFAMethod.SMS, "pw") })
        server.enqueue(mfaRejection(409, "method_not_enabled"))
        assertEquals(MFAError.DisableNotEnrolled, failure { security.disable(MFAMethod.EMAIL, "pw") })
        server.enqueue(mfaRejection(409, "stronger_factor_required"))
        assertEquals(MFAError.StrongerFactorRequired, failure { security.disable(MFAMethod.TOTP, "pw") })
    }

    @Test
    fun smsEnrollment_mapsEachRejection_andRateLimitsKeepTheirDeadline() {
        val security = SecurityService(net.api())
        server.enqueue(mfaRejection(400, "invalid_phone_number"))
        assertEquals(MFAError.InvalidPhoneNumber, failure { security.enrollSMS("555") })
        server.enqueue(mfaRejection(400, "unsupported_phone_number"))
        assertEquals(MFAError.UnsupportedPhoneNumber, failure { security.enrollSMS("+1 800 555 0100") })
        server.enqueue(mfaRejection(503, "sms_unavailable"))
        assertEquals(MFAError.SmsUnavailable, failure { security.enrollSMS("+1 555 123 4567") })
        server.enqueue(rateLimitedJson("rate_limited"))
        assertEquals(MFAError.SmsSendLimited(deadline), failure { security.enrollSMS("+1 555 123 4567") })

        server.enqueue(mfaRejection(400, "invalid_code"))
        assertEquals(MFAError.InvalidCode, failure { security.verifySMS("v1", "000000") })
        server.enqueue(mfaRejection(410, "verification_expired"))
        assertEquals(MFAError.SetupExpired, failure { security.verifySMS("v1", "123456") })
        server.enqueue(mfaRejection(400, "invalid_verification"))
        assertEquals(MFAError.SetupExpired, failure { security.verifySMS("v1", "123456") })
        server.enqueue(mfaRejection(403, "verification_locked"))
        assertEquals(MFAError.SetupLocked, failure { security.verifySMS("v1", "123456") })

        server.enqueue(rateLimitedJson("rate_limited"))
        assertEquals(MFAError.SmsResendRateLimited(deadline), failure { security.resendSMS("v1") })
        server.enqueue(mfaRejection(410, "verification_expired"))
        assertEquals(MFAError.SetupExpired, failure { security.resendSMS("v1") })
    }

    @Test
    fun authenticatorEnrollment_mapsEachRejection() {
        val security = SecurityService(net.api())
        server.enqueue(mfaRejection(409, "totp_already_enabled"))
        assertEquals(MFAError.TOTPAlreadyEnabled, failure { security.enrollTOTP() })
        server.enqueue(mfaRejection(400, "no_pending_enrollment"))
        assertEquals(MFAError.SetupExpired, failure { security.verifyTOTP("123456") })
        server.enqueue(mfaRejection(410, "enrollment_expired"))
        assertEquals(MFAError.SetupExpired, failure { security.verifyTOTP("123456") })
        server.enqueue(rateLimitedJson("rate_limited"))
        assertEquals(MFAError.TOTPRegenerateRateLimited(deadline), failure { security.regenerateTOTP() })
    }

    @Test
    fun mfaCodesNotMeantForUsers_readAsAGenericFailure_whileOtherErrorsPassThrough() {
        val security = SecurityService(net.api())
        server.enqueue(json("""{"code":"invalid_request","message":"code is required"}""", 400))
        val generic = failure { security.verifyTOTP("") }
        assertEquals(MFAError.Unexpected, generic)
        assertEquals("Something went wrong. Please try again.", (generic as MFAError).userMessage)

        server.enqueue(json("""{"code":"internal_error","message":"Something went wrong on our end."}""", 500))
        assertEquals(ApiError.Http(500, "Something went wrong on our end.", "internal_error"), failure { security.regenerateBackupCodes() })
    }

    @Test
    fun stopTrusting_treatsMissingDeviceAsSuccess() {
        val security = SecurityService(net.api())
        server.enqueue(status(404))
        assertNull(failure { security.stopTrusting("d1") })
        server.enqueue(status(500))
        assertTrue(failure { security.stopTrusting("d1") } is ApiError.Http)
    }

    @Test
    fun revokeAllOtherSessions_sendsExceptCurrent() {
        server.enqueue(status(204))
        runBlocking { SecurityService(net.api()).revokeAllOtherSessions() }
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", request.method)
        assertEquals("true", request.url.queryParameter("exceptCurrent"))
    }

    @Test
    fun createOrder_mapsConflictMessages() {
        val orders = OrderService(net.api())
        server.enqueue(json("""{"code":"conflict","message":"Rental cap reached"}""", 409))
        assertEquals(OrderError.RentalCapReached, failure { orders.createOrder("l1", OrderCreationType.RENTAL) })
        server.enqueue(status(404))
        assertEquals(OrderError.NotFound, failure { orders.createOrder("l1", OrderCreationType.PURCHASE) })
    }

    @Test
    fun membership_sendsLowercaseTier_andMapsErrors() {
        val membership = MembershipService(net.api())
        server.enqueue(status(400))
        assertEquals(MembershipError.InvalidTier, failure { membership.changePlan(MembershipTier.PREMIUM) })
        assertEquals("""{"newTier":"premium"}""", server.takeRequest(5, TimeUnit.SECONDS)!!.body!!.utf8())
        server.enqueue(status(409))
        assertEquals(MembershipError.AlreadyCanceled, failure { membership.cancelMembership() })
    }

    @Test
    fun payments_mapRemovalErrors() {
        val payments = PaymentService(net.api())
        server.enqueue(status(404))
        assertEquals(PaymentError.PaymentMethodNotFound, failure { payments.removePaymentMethod("p1") })
        server.enqueue(json("""{"code":"stripe_error","message":"stripe_error: No such customer"}""", 502))
        assertEquals(PaymentError.ProcessorUnavailable, failure { payments.removePaymentMethod("p1") })
        // Stripe's own message never reaches the user, from any call.
        server.enqueue(json("""{"code":"stripe_error","message":"stripe_error: Invalid API key"}""", 502))
        assertEquals(PaymentError.ProcessorUnavailable, failure { payments.createSetupIntent() })
        server.enqueue(json("""{"code":"stripe_error","message":"stripe_error: Invalid API key"}""", 502))
        assertEquals(PaymentError.ProcessorUnavailable, failure { payments.fetchPaymentMethods() })
    }

    @Test
    fun barcodeLookup_returnsNullForUnknownUpc() {
        server.enqueue(status(404))
        assertNull(runBlocking { BarcodeService(net.api(), net.genres).lookupBarcode("0123") })
        assertEquals("search.barcode", server.takeRequest(5, TimeUnit.SECONDS)!!.headers["X-Flyk-Source"])
    }

    @Test
    fun barcodeSubmission_mapsNoMatchAndProviderOutages() {
        val barcode = BarcodeService(net.api(), net.genres)
        val submission = BarcodeSubmission(upc = "0123", title = "Heat", mediaType = "movie")
        server.enqueue(json("""{"code":"no_match","message":"No match"}""", 422))
        assertEquals(BarcodeServiceError.NoTMDBMatch, failure { barcode.submitUnknownTitle(submission, SubmissionPhotos.NONE) })
        server.enqueue(json("""{"code":"upstream_error","message":"Down"}""", 502))
        assertEquals(BarcodeServiceError.UpstreamUnavailable, failure { barcode.submitUnknownTitle(submission, SubmissionPhotos.NONE) })
        // A bad payload is the app's fault, not the user's details: not "no match".
        server.enqueue(json("""{"code":"invalid_request","message":"title is required"}""", 400))
        assertTrue(failure { barcode.submitUnknownTitle(submission, SubmissionPhotos.NONE) } is ApiError.Http)
    }

    /** CLI-62: EP-039's refusals of a scan's barcode or a picked release, in the app's words. */
    @Test
    fun libraryAdd_mapsTheRefusalsOfABarcodeOrRelease() {
        val library = LibraryService(net.api(), net.genres)
        val add: suspend () -> Unit = { library.addMediaItem("heat", MediaFormat.DVD, ItemCondition.UNKNOWN, upc = "012569593466") }
        server.enqueue(json("""{"code":"photo_required","message":"Photos needed"}""", 400))
        assertEquals(LibraryAddError.FormatNeedsPhotos, failure(add))
        server.enqueue(json("""{"code":"barcode_not_on_file","message":"Gone"}""", 422))
        assertEquals(LibraryAddError.BarcodeNotOnFile, failure(add))
        server.enqueue(json("""{"code":"release_not_for_title","message":"Moved"}""", 422))
        assertEquals(LibraryAddError.ReleaseNotForTitle, failure(add))
        // Only an add that sent photos can have them refused.
        server.enqueue(status(413))
        assertTrue(failure(add) is ApiError.Http)
        assertEquals(
            """{"mediaItemFlyksID":"heat","format":"DVD","condition":"UNKNOWN","selectAllSeasons":false,"upc":"012569593466"}""",
            server.takeRequest(5, TimeUnit.SECONDS)!!.body!!.utf8(),
        )
    }

    @Test
    fun titleReleases_areNoneForATitleTheCatalogDoesntHold() {
        server.enqueue(status(404))
        assertEquals(emptyList<Any>(), runBlocking { BarcodeService(net.api(), net.genres).titleReleases("gone") })
        assertEquals("/base/v1/media/gone/releases", server.takeRequest(5, TimeUnit.SECONDS)!!.url.encodedPath)
    }

    @Test
    fun library_sendsPayloadKeysAndSourceHeader() {
        server.enqueue(json("""{"mediaItemId":"t1","title":null}"""))
        runBlocking {
            LibraryService(net.api(), net.genres).updateItem(
                "u1",
                com.flykpicks.android.model.enums.MediaFormat.UHD_4K,
                com.flykpicks.android.model.enums.ItemCondition.LIKE_NEW,
            )
        }
        val request = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", request.method)
        assertEquals("library.detail", request.headers["X-Flyk-Source"])
        assertEquals(
            """{"mediaInventoryItemID":"u1","format":"FOUR_K_ULTRA_HD","condition":"LIKE_NEW"}""",
            request.body!!.utf8(),
        )
    }

    @Test
    fun genres_mergeMovieAndTvTables() = runBlocking {
        server.enqueue(json("""{"movie":{"28":"Action"},"tv":{"10759":"Action & Adventure","bad":"x"}}"""))
        GenreService(net.api(), net.genres).load()
        assertEquals("Action • Action & Adventure", net.genres.joinedNames(listOf(28, 10759)))
    }
}
