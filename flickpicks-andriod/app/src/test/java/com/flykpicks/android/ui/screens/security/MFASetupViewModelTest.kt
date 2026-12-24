package com.flykpicks.android.ui.screens.security

import com.flykpicks.android.testing.EMAIL_ENROLL_PATH
import com.flykpicks.android.testing.EMAIL_RESEND_PATH
import com.flykpicks.android.testing.EMAIL_VERIFY_PATH
import com.flykpicks.android.testing.FIXED_NOW
import com.flykpicks.android.testing.MFA_STATUS_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SMS_ENROLL_PATH
import com.flykpicks.android.testing.SMS_RESEND_PATH
import com.flykpicks.android.testing.SMS_VERIFY_PATH
import com.flykpicks.android.testing.TOTP_ENROLL_PATH
import com.flykpicks.android.testing.TOTP_SECRET_JSON
import com.flykpicks.android.testing.TOTP_VERIFY_PATH
import com.flykpicks.android.testing.TestClock
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.backupCodesJson
import com.flykpicks.android.testing.json
import com.flykpicks.android.testing.mfaRejection
import com.flykpicks.android.testing.mfaStatusJson
import com.flykpicks.android.testing.rateLimitedJson
import com.flykpicks.android.testing.securityService
import com.flykpicks.android.testing.status
import com.flykpicks.android.ui.components.ToastMessage
import com.flykpicks.android.ui.components.ToastStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class MFASetupViewModelTest {

    private lateinit var server: MockWebServer
    private lateinit var net: TestNetwork
    private val routes = Routes()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val toasts = ToastStore(appScope)
    private val clock = TestClock()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { dispatcher = routes; start() }
        net = TestNetwork(server).apply { signIn() }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun viewModel() = MFASetupViewModel(securityService(net), toasts, clock)

    /** A code has been sent to +1 555 123 4567. */
    private fun codeSent() = viewModel().also {
        routes.on(SMS_ENROLL_PATH, json("""{"verificationId":"v1"}"""))
        it.onPhoneNumberChange(" +1 555 123 4567 ")
        runBlocking { it.sendSmsCode().join() }
    }

    // MARK: SMS

    @Test
    fun sendingACode_sendsTheTrimmedNumber_andAsksForTheCode_withResendAMinuteAway() {
        val viewModel = codeSent()

        assertEquals("""{"phoneNumber":"+1 555 123 4567"}""", routes.bodyOf(SMS_ENROLL_PATH))
        assertEquals("v1", viewModel.sms.verificationId)
        assertEquals(FIXED_NOW.plusSeconds(60), viewModel.sms.resendAvailableAt)
    }

    @Test
    fun theRightCode_showsTheBackupCodes_andFinishingClosesTheScreen() {
        val viewModel = codeSent()
        routes.on(SMS_VERIFY_PATH, json(backupCodesJson("AAAA-1111")))

        viewModel.onSmsCodeChange("123-456")
        assertTrue(viewModel.sms.canVerify)
        runBlocking { viewModel.verifySmsCode().join() }

        assertEquals("""{"verificationId":"v1","code":"123456"}""", routes.bodyOf(SMS_VERIFY_PATH))
        assertEquals(listOf("AAAA-1111"), viewModel.backupCodes)
        assertFalse(viewModel.isDone)

        viewModel.finish()
        assertNull(viewModel.backupCodes)
        assertTrue(viewModel.isDone)
        assertEquals(ToastMessage("Two-factor authentication enabled"), toasts.current.value)
    }

    @Test
    fun aWrongCode_isCleared_andTheCardStaysOnTheCode() {
        val viewModel = codeSent()
        routes.on(SMS_VERIFY_PATH, mfaRejection(400, "invalid_code"))

        viewModel.onSmsCodeChange("000000")
        runBlocking { viewModel.verifySmsCode().join() }

        assertEquals("v1", viewModel.sms.verificationId)
        assertEquals("", viewModel.sms.code)
        assertEquals("That code isn't right. Check it and try again.", viewModel.sms.errorMessage)
        assertEquals(1, routes.requestsTo(SMS_VERIFY_PATH).size)
    }

    @Test
    fun aCodeThatCantBeUsedAnyMore_sendsTheCardBackToTheNumber() {
        listOf(mfaRejection(410, "verification_expired") to "This code has expired. Start over to get a new one.",
            mfaRejection(403, "verification_locked") to "Too many wrong codes. Start over to get a new one.").forEach { (rejection, message) ->
            val viewModel = codeSent()
            routes.on(SMS_VERIFY_PATH, rejection)

            viewModel.onSmsCodeChange("123456")
            runBlocking { viewModel.verifySmsCode().join() }

            assertNull(viewModel.sms.verificationId)
            assertEquals(" +1 555 123 4567 ", viewModel.sms.phoneNumber)
            assertEquals(message, viewModel.sms.errorMessage)
        }
    }

    @Test
    fun resend_waitsOutItsMinute_thenStartsAnother() {
        val viewModel = codeSent()
        routes.on(SMS_RESEND_PATH, json("""{"verificationId":"v1","sentAt":"2026-10-07T21:01:00Z"}"""))

        runBlocking { viewModel.resendSmsCode().join() }
        assertTrue(routes.requestsTo(SMS_RESEND_PATH).isEmpty())

        clock.advance(Duration.ofSeconds(60))
        runBlocking { viewModel.resendSmsCode().join() }

        assertEquals("""{"verificationId":"v1"}""", routes.bodyOf(SMS_RESEND_PATH))
        assertEquals(FIXED_NOW.plusSeconds(120), viewModel.sms.resendAvailableAt)
    }

    @Test
    fun resendLimitReached_waitsUntilTheServersDeadline() {
        val viewModel = codeSent()
        clock.advance(Duration.ofSeconds(61))
        routes.on(SMS_RESEND_PATH, rateLimitedJson("rate_limited"))

        runBlocking { viewModel.resendSmsCode().join() }

        assertEquals(Instant.parse("2026-10-07T21:05:00Z"), viewModel.sms.resendAvailableAt)
        assertEquals("Resend limit reached. Try again in a few minutes.", viewModel.sms.errorMessage)
        assertEquals("v1", viewModel.sms.verificationId)
    }

    @Test
    fun aMistypedNumber_canBeChanged_orIsRefusedWithAHint() {
        val viewModel = codeSent()
        viewModel.changePhoneNumber()
        assertNull(viewModel.sms.verificationId)
        assertEquals(" +1 555 123 4567 ", viewModel.sms.phoneNumber)

        routes.on(SMS_ENROLL_PATH, mfaRejection(400, "invalid_phone_number"))
        viewModel.onPhoneNumberChange("555")
        runBlocking { viewModel.sendSmsCode().join() }
        assertEquals("Check the phone number, including its country code (for example +1).", viewModel.sms.errorMessage)
        assertNull(viewModel.sms.verificationId)
    }

    // MARK: Email (CLI-07)

    /** A code has been emailed to the account's address. */
    private fun emailSent() = viewModel().also {
        routes.on(EMAIL_ENROLL_PATH, json("""{"verificationId":"v2"}"""))
        runBlocking { it.sendEmailCode().join() }
    }

    @Test
    fun emailingACode_sendsNoAddress_andTheRightCodeShowsTheBackupCodes() {
        val viewModel = emailSent()
        assertEquals("", routes.bodyOf(EMAIL_ENROLL_PATH))
        assertEquals("v2", viewModel.email.verificationId)
        assertEquals(FIXED_NOW.plusSeconds(60), viewModel.email.resendAvailableAt)

        // A second tap while the code is out sends nothing more.
        runBlocking { viewModel.sendEmailCode().join() }
        assertEquals(1, routes.requestsTo(EMAIL_ENROLL_PATH).size)

        routes.on(EMAIL_VERIFY_PATH, json(backupCodesJson("DDDD-4444")))
        viewModel.onEmailCodeChange("12 34 56")
        assertTrue(viewModel.email.canVerify)
        runBlocking { viewModel.verifyEmailCode().join() }

        assertEquals("""{"verificationId":"v2","code":"123456"}""", routes.bodyOf(EMAIL_VERIFY_PATH))
        assertEquals(listOf("DDDD-4444"), viewModel.backupCodes)
        viewModel.finish()
        assertTrue(viewModel.isDone)
    }

    @Test
    fun aWrongEmailCode_isCleared_andTheCardStaysOnTheCode() {
        val viewModel = emailSent()
        routes.on(EMAIL_VERIFY_PATH, mfaRejection(400, "invalid_code"))

        viewModel.onEmailCodeChange("000000")
        runBlocking { viewModel.verifyEmailCode().join() }

        assertEquals("v2", viewModel.email.verificationId)
        assertEquals("", viewModel.email.code)
        assertEquals("That code isn't right. Check it and try again.", viewModel.email.errorMessage)
    }

    @Test
    fun anEmailCodeThatCantBeUsedAnyMore_goesBackToSendCode_sayingWhy() {
        listOf(mfaRejection(410, "verification_expired") to "This code has expired. Start over to get a new one.",
            mfaRejection(403, "verification_locked") to "Too many wrong codes. Start over to get a new one.").forEach { (rejection, message) ->
            val viewModel = emailSent()
            routes.on(EMAIL_VERIFY_PATH, rejection)

            viewModel.onEmailCodeChange("123456")
            runBlocking { viewModel.verifyEmailCode().join() }

            assertNull(viewModel.email.verificationId)
            assertEquals(message, viewModel.email.errorMessage)
        }
    }

    @Test
    fun emailResend_waitsOutItsMinute_thenTheServersLimit() {
        val viewModel = emailSent()
        routes.on(EMAIL_RESEND_PATH, json("""{"verificationId":"v2","sentAt":"2026-10-07T21:01:00Z"}"""), rateLimitedJson("rate_limited"))

        runBlocking { viewModel.resendEmailCode().join() }
        assertTrue(routes.requestsTo(EMAIL_RESEND_PATH).isEmpty())

        clock.advance(Duration.ofSeconds(60))
        runBlocking { viewModel.resendEmailCode().join() }
        assertEquals("""{"verificationId":"v2"}""", routes.requestsTo(EMAIL_RESEND_PATH).single().body!!.utf8())
        assertEquals(FIXED_NOW.plusSeconds(120), viewModel.email.resendAvailableAt)

        clock.advance(Duration.ofSeconds(60))
        runBlocking { viewModel.resendEmailCode().join() }
        assertEquals(Instant.parse("2026-10-07T21:05:00Z"), viewModel.email.resendAvailableAt)
        assertEquals("Resend limit reached. Try again in a few minutes.", viewModel.email.errorMessage)
        assertEquals("v2", viewModel.email.verificationId)
    }

    @Test
    fun emailCodesRefused_sayWhy_andStayOnSendCode() {
        listOf(
            mfaRejection(409, "stronger_factor_required") to "Your account needs an authenticator app or SMS alongside email. Set one up first.",
            mfaRejection(409, "email_not_verified") to "Verify your email address first, then set up email codes.",
        ).forEach { (rejection, message) ->
            val viewModel = viewModel()
            routes.on(EMAIL_ENROLL_PATH, rejection)

            runBlocking { viewModel.sendEmailCode().join() }

            assertNull(viewModel.email.verificationId)
            assertFalse(viewModel.email.isSending)
            assertEquals(message, viewModel.email.errorMessage)
        }
    }

    // MARK: Backup-code warning (CLI-02)

    /** Confirming a method issues a new set, which voids the codes the user saved. */
    @Test
    fun withUnusedCodes_theWarningSaysTheSavedOnesStoppedWorking() {
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson("totp", backupCodesRemaining = 3)))
        val viewModel = viewModel()
        runBlocking { viewModel.savedCodesCheck.join() }
        routes.on(TOTP_ENROLL_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, json(backupCodesJson("CCCC-3333")))

        runBlocking { viewModel.generateTOTP().join() }
        viewModel.onTOTPCodeChange("654321")
        runBlocking { viewModel.verifyTOTPCode().join() }

        assertEquals(listOf("CCCC-3333"), viewModel.backupCodes)
        assertEquals(
            "These are shown once and cannot be viewed again. Save them before closing. " +
                "The backup codes you saved before no longer work.",
            viewModel.backupCodesWarning,
        )
    }

    @Test
    fun withNoUnusedCodes_orNoStatus_theWarningSaysOnlyThatTheyAreShownOnce() {
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson(backupCodesRemaining = null)), json(mfaStatusJson("totp", backupCodesRemaining = 0)), status(500))

        repeat(3) {
            val viewModel = viewModel()
            runBlocking { viewModel.savedCodesCheck.join() }
            assertEquals(MFASetupViewModel.SHOWN_ONCE, viewModel.backupCodesWarning)
        }
        assertEquals(3, routes.requestsTo(MFA_STATUS_PATH).size)
    }

    // MARK: Authenticator

    @Test
    fun theAuthenticator_showsItsSecret_andTheRightCodeShowsTheBackupCodes() {
        val viewModel = viewModel()
        routes.on(TOTP_ENROLL_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, json(backupCodesJson("CCCC-3333")))

        runBlocking { viewModel.generateTOTP().join() }
        assertEquals("JBSWY3DPEHPK3PXP", viewModel.totp?.secret)

        viewModel.onTOTPCodeChange("654321")
        runBlocking { viewModel.verifyTOTPCode().join() }

        assertEquals("""{"code":"654321"}""", routes.bodyOf(TOTP_VERIFY_PATH))
        assertEquals(listOf("CCCC-3333"), viewModel.backupCodes)
    }

    @Test
    fun anAuthenticatorAlreadySetUp_saysWhereToReplaceIt() {
        val viewModel = viewModel()
        routes.on(TOTP_ENROLL_PATH, mfaRejection(409, "totp_already_enabled"))

        runBlocking { viewModel.generateTOTP().join() }

        assertNull(viewModel.totp)
        assertEquals(
            "An authenticator app is already set up. To move it to a new app, use Regenerate under Security.",
            viewModel.totpError,
        )
    }

    @Test
    fun anExpiredSecret_goesBackToGenerateQrCode_sayingWhy() {
        val viewModel = viewModel()
        routes.on(TOTP_ENROLL_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, mfaRejection(410, "enrollment_expired"))
        runBlocking { viewModel.generateTOTP().join() }

        viewModel.onTOTPCodeChange("654321")
        runBlocking { viewModel.verifyTOTPCode().join() }

        assertNull(viewModel.totp)
        assertEquals("This code has expired. Start over to get a new one.", viewModel.totpError)
    }
}
