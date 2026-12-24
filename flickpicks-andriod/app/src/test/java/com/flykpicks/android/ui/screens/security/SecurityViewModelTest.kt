package com.flykpicks.android.ui.screens.security

import com.flykpicks.android.api.SessionEvent
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.testing.BACKUP_CODES_PATH
import com.flykpicks.android.testing.DELETE_ACCOUNT_PATH
import com.flykpicks.android.testing.MFA_PRIMARY_PATH
import com.flykpicks.android.testing.MFA_STATUS_PATH
import com.flykpicks.android.testing.Routes
import com.flykpicks.android.testing.SERVER_FAILURE
import com.flykpicks.android.testing.TOTP_REGENERATE_PATH
import com.flykpicks.android.testing.TOTP_SECRET_JSON
import com.flykpicks.android.testing.TOTP_VERIFY_PATH
import com.flykpicks.android.testing.TestClock
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.authService
import com.flykpicks.android.testing.backupCodesJson
import com.flykpicks.android.testing.disablePath
import com.flykpicks.android.testing.errorJson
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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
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
class SecurityViewModelTest {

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
        net = TestNetwork(server).apply {
            signIn()
            tokenStore.saveTrust("trust-1", "2027-01-01T00:00:00Z")
        }
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        Dispatchers.resetMain()
    }

    private fun viewModel() = SecurityViewModel(securityService(net), authService(net), net.sessionEvents, toasts, clock)

    private fun loaded(statusJson: String = mfaStatusJson("sms", "totp")) = viewModel().also {
        routes.on(MFA_STATUS_PATH, json(statusJson))
        runBlocking { it.load().join() }
    }

    // MARK: Status

    @Test
    fun load_showsWhatsOn_inIosOrder() {
        val viewModel = loaded(mfaStatusJson("totp", "sms", "email", backupCodesRemaining = 5))

        val status = viewModel.status
        assertTrue(status.isMFAEnabled)
        assertEquals(listOf(MFAMethod.EMAIL, MFAMethod.SMS, MFAMethod.TOTP), status.enabledMethods)
        assertEquals(5, status.mfa?.backupCodesRemaining)
        assertFalse(status.showsSetupPrompt)
        assertFalse(status.isLoading)
    }

    @Test
    fun theSetupPrompt_showsWhenNothingIsOn_evenIfOldMethodsAreListed() {
        assertFalse("not before the status arrives", SecurityStatus().showsSetupPrompt)
        assertTrue(loaded(mfaStatusJson(backupCodesRemaining = null)).status.showsSetupPrompt)

        val reset = loaded(mfaStatusJson(off = listOf("sms", "totp")))
        assertTrue(reset.status.showsSetupPrompt)
        assertFalse(reset.status.isMFAEnabled)
        assertTrue(reset.status.enabledMethods.isEmpty())
    }

    // MARK: Code at sign-in (CLI-07)

    @Test
    fun theSignInMethod_isTheChosenOne_orElseTheServersOrder() {
        fun signIn(json: String) = loaded(json).status

        // No choice: authenticator, then SMS, then email.
        assertEquals(MFAMethod.TOTP, signIn(mfaStatusJson("email", "totp", "sms")).mfa?.signInMethod)
        assertEquals(MFAMethod.SMS, signIn(mfaStatusJson("email", "sms")).mfa?.signInMethod)
        assertEquals(MFAMethod.EMAIL, signIn(mfaStatusJson("email", "totp", primary = "email")).mfa?.signInMethod)
        // A choice naming a method that is off is ignored, as the server ignores it.
        assertEquals(MFAMethod.EMAIL, signIn(mfaStatusJson("email", off = listOf("totp"), primary = "totp")).mfa?.signInMethod)

        assertTrue(signIn(mfaStatusJson("email", "totp")).showsSignInChoice)
        assertFalse("one method: nothing to choose", signIn(mfaStatusJson("email")).showsSignInChoice)
    }

    @Test
    fun choosingASignInMethod_putsIt_saysSo_andReloads() {
        val viewModel = loaded(mfaStatusJson("email", "totp"))
        routes.on(MFA_PRIMARY_PATH, json("{}"))
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson("email", "totp", primary = "email")))

        runBlocking { viewModel.chooseSignInMethod(MFAMethod.EMAIL).join() }

        val request = routes.requestsTo(MFA_PRIMARY_PATH).single()
        assertEquals("PUT", request.method)
        assertEquals("""{"method":"email"}""", request.body!!.utf8())
        assertEquals(MFAMethod.EMAIL, viewModel.status.mfa?.signInMethod)
        assertEquals(ToastMessage("Sign-in will ask for a code sent to your email"), toasts.current.value)
        assertNull(viewModel.choosingSignInMethod)
        assertNull(viewModel.signInMethodError)
    }

    @Test
    fun choosingTheMethodAlreadyAskedFor_sendsNothing() {
        val viewModel = loaded(mfaStatusJson("email", "totp"))

        runBlocking { viewModel.chooseSignInMethod(MFAMethod.TOTP).join() }

        assertTrue(routes.requestsTo(MFA_PRIMARY_PATH).isEmpty())
    }

    @Test
    fun aMethodTurnedOffMeanwhile_isRefused_saysWhy_andDropsOut() {
        val viewModel = loaded(mfaStatusJson("email", "totp"))
        routes.on(MFA_PRIMARY_PATH, mfaRejection(409, "method_not_enabled"))
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson("totp", off = listOf("email"))))

        runBlocking { viewModel.chooseSignInMethod(MFAMethod.EMAIL).join() }

        assertEquals("This method is not enrolled.", viewModel.signInMethodError)
        assertEquals(listOf(MFAMethod.TOTP), viewModel.status.enabledMethods)
        assertFalse(viewModel.status.showsSignInChoice)
        assertNull(viewModel.choosingSignInMethod)
    }

    @Test
    fun aFailedLoad_saysWhy() {
        val viewModel = viewModel()
        routes.on(MFA_STATUS_PATH, status(500))

        runBlocking { viewModel.load().join() }

        assertEquals(SERVER_FAILURE, viewModel.status.errorMessage)
        assertNull(viewModel.status.mfa)
    }

    // MARK: Disabling a method

    @Test
    fun disabling_sendsThePassword_forgetsThisDevicesTrust_saysSo_andReloads() {
        val viewModel = loaded()
        routes.on(disablePath("sms"), json("{}"))
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson("totp")))

        viewModel.startDisabling(MFAMethod.SMS)
        viewModel.onDisablePasswordChange("correct horse")
        runBlocking { viewModel.submitDisable().join() }

        assertEquals("""{"password":"correct horse"}""", routes.bodyOf(disablePath("sms")))
        assertNull(viewModel.disabling)
        assertNull(net.tokenStore.trustToken())
        assertEquals(ToastMessage("SMS disabled"), toasts.current.value)
        assertEquals(listOf(MFAMethod.TOTP), viewModel.status.enabledMethods)
    }

    @Test
    fun aWrongPassword_keepsTheSheetOpen_andTheTrust_untilThePasswordIsEdited() {
        val viewModel = loaded()
        routes.on(disablePath("totp"), mfaRejection(400, "invalid_password"))

        viewModel.startDisabling(MFAMethod.TOTP)
        viewModel.onDisablePasswordChange("wrong")
        runBlocking { viewModel.submitDisable().join() }

        assertEquals("Password is incorrect.", viewModel.disabling?.errorMessage)
        assertFalse(viewModel.disabling!!.isSubmitting)
        assertEquals("trust-1", net.tokenStore.trustToken())
        // The wrong password went out once: nothing refreshed the session and resent it.
        assertEquals(1, routes.requestsTo(disablePath("totp")).size)

        viewModel.onDisablePasswordChange("wrong2")
        assertNull(viewModel.disabling?.errorMessage)
    }

    @Test
    fun theLastMethod_cantBeTurnedOff() {
        val viewModel = loaded(mfaStatusJson("totp"))
        routes.on(disablePath("totp"), mfaRejection(409, "last_method_cannot_disable"))

        viewModel.startDisabling(MFAMethod.TOTP)
        viewModel.onDisablePasswordChange("pw")
        runBlocking { viewModel.submitDisable().join() }

        assertTrue(viewModel.disabling!!.errorMessage!!.startsWith("You must keep at least one MFA method enabled."))
    }

    @Test
    fun whileSubmitting_theSheetCantBeClosed() {
        val viewModel = loaded()
        routes.on(disablePath("sms"), json("{}"))
        val held = routes.hold(disablePath("sms"))
        viewModel.startDisabling(MFAMethod.SMS)
        viewModel.onDisablePasswordChange("pw")

        val submit = viewModel.submitDisable()
        routes.awaitRequests(disablePath("sms"), 1)
        viewModel.cancelDisabling()
        viewModel.onDisablePasswordChange("other")
        assertEquals("pw", viewModel.disabling?.password)

        held.countDown()
        runBlocking { submit.join() }
        assertNull(viewModel.disabling)
    }

    // MARK: Authenticator

    @Test
    fun regenerating_showsANewSecret_whichOnlyACodeFromItActivates() {
        val viewModel = loaded()
        routes.on(TOTP_REGENERATE_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, json(backupCodesJson("NEW1-AAAA", "NEW2-BBBB")))

        runBlocking { viewModel.regenerateTOTP().join() }
        val sheet = viewModel.regeneratedTOTP!!
        assertEquals("JBSWY3DPEHPK3PXP", sheet.secret)
        assertFalse(sheet.canVerify)

        viewModel.onRegeneratedCodeChange("12 3-45678")
        assertEquals("123456", viewModel.regeneratedTOTP!!.code)
        runBlocking { viewModel.verifyRegeneratedTOTP().join() }

        assertEquals("""{"code":"123456"}""", routes.bodyOf(TOTP_VERIFY_PATH))
        assertNull(viewModel.regeneratedTOTP)
        // The loaded status held 8 unused codes, which the new set voided (CLI-02).
        val warning = "${SecurityViewModel.SHOWN_ONCE} ${SecurityViewModel.SAVED_CODES_VOIDED}"
        assertEquals(BackupCodesDisplay(listOf("NEW1-AAAA", "NEW2-BBBB"), warning, "Authenticator app updated"), viewModel.backupCodes)

        viewModel.dismissBackupCodes()
        assertNull(viewModel.backupCodes)
        assertEquals(ToastMessage("Authenticator app updated"), toasts.current.value)
    }

    @Test
    fun regenerating_withNoUnusedCodes_doesNotSayAnyStoppedWorking() {
        val viewModel = loaded(mfaStatusJson("totp", backupCodesRemaining = 0))
        routes.on(TOTP_REGENERATE_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, json(backupCodesJson("NEW1-AAAA")))

        runBlocking { viewModel.regenerateTOTP().join() }
        viewModel.onRegeneratedCodeChange("123456")
        runBlocking { viewModel.verifyRegeneratedTOTP().join() }

        assertEquals(SecurityViewModel.SHOWN_ONCE, viewModel.backupCodes?.warning)
    }

    @Test
    fun aWrongCode_isCleared_andAnExpiredSecret_cantBeVerifiedAnyMore() {
        val viewModel = loaded()
        routes.on(TOTP_REGENERATE_PATH, json(TOTP_SECRET_JSON))
        routes.on(TOTP_VERIFY_PATH, mfaRejection(400, "invalid_code"), mfaRejection(410, "enrollment_expired"))
        runBlocking { viewModel.regenerateTOTP().join() }

        viewModel.onRegeneratedCodeChange("111111")
        runBlocking { viewModel.verifyRegeneratedTOTP().join() }
        assertEquals("", viewModel.regeneratedTOTP!!.code)
        assertEquals("That code isn't right. Check it and try again.", viewModel.regeneratedTOTP!!.errorMessage)

        viewModel.onRegeneratedCodeChange("222222")
        runBlocking { viewModel.verifyRegeneratedTOTP().join() }
        assertTrue(viewModel.regeneratedTOTP!!.isExpired)
        assertFalse(viewModel.regeneratedTOTP!!.canVerify)

        viewModel.cancelRegeneratedTOTP()
        assertNull(viewModel.regeneratedTOTP)
    }

    @Test
    fun regeneratingTooSoon_blocksRegenerate_untilTheServersDeadline() {
        val viewModel = loaded()
        routes.on(TOTP_REGENERATE_PATH, rateLimitedJson("rate_limited"))

        runBlocking { viewModel.regenerateTOTP().join() }

        assertEquals(Instant.parse("2026-10-07T21:05:00Z"), viewModel.totpRegenerationBlockedUntil)
        assertEquals("Already regenerated recently. Try again in a few minutes.", viewModel.totpError)
        assertTrue(viewModel.isTOTPRegenerationBlocked)
        runBlocking { viewModel.regenerateTOTP().join() }
        assertEquals(1, routes.requestsTo(TOTP_REGENERATE_PATH).size)

        clock.advance(Duration.ofMinutes(5))
        assertFalse(viewModel.isTOTPRegenerationBlocked)
    }

    // MARK: Backup codes

    @Test
    fun replacingCodesThatStillWork_asksFirst() {
        val viewModel = loaded(mfaStatusJson("totp", backupCodesRemaining = 3))
        routes.on(BACKUP_CODES_PATH, json("""{"backupCodes":["C1","C2"],"viewOnce":true}"""))
        routes.on(MFA_STATUS_PATH, json(mfaStatusJson("totp", backupCodesRemaining = 2)))

        assertNull(viewModel.requestBackupCodes())
        assertTrue(viewModel.confirmingBackupCodeRegeneration)
        assertTrue(routes.requestsTo(BACKUP_CODES_PATH).isEmpty())

        runBlocking { viewModel.regenerateBackupCodes().join() }

        assertFalse(viewModel.confirmingBackupCodeRegeneration)
        assertEquals(BackupCodesDisplay(listOf("C1", "C2"), SecurityViewModel.SHOWN_ONCE), viewModel.backupCodes)
        assertEquals(2, viewModel.status.mfa?.backupCodesRemaining)
        viewModel.dismissBackupCodes()
        assertNull(toasts.current.value)
    }

    @Test
    fun withNoCodesLeft_generatingGoesStraightAhead_andAFailureShowsInTheRow() {
        val viewModel = loaded(mfaStatusJson("totp", backupCodesRemaining = 0))
        routes.on(BACKUP_CODES_PATH, status(503))

        runBlocking { viewModel.requestBackupCodes()!!.join() }

        assertFalse(viewModel.confirmingBackupCodeRegeneration)
        assertEquals(1, routes.requestsTo(BACKUP_CODES_PATH).size)
        assertEquals(SERVER_FAILURE, viewModel.backupCodesError)
        assertNull(viewModel.backupCodes)
    }

    // MARK: Delete account

    @Test
    fun deletingTheAccount_forgetsTheSessionAndTrust_andReturnsToLogin_withoutALogoutCall() = runBlocking {
        val viewModel = loaded()
        routes.on(DELETE_ACCOUNT_PATH, json("""{"message":"User deleted successfully"}"""))
        val events = mutableListOf<SessionEvent>()
        val collector = launch(Dispatchers.Unconfined) { net.sessionEvents.events.toList(events) }

        viewModel.startDeletingAccount()
        viewModel.onDeletePasswordChange("correct horse")
        viewModel.deleteAccount().join()
        collector.cancel()

        assertEquals("""{"password":"correct horse"}""", routes.bodyOf(DELETE_ACCOUNT_PATH))
        assertNull(net.tokenStore.accessToken())
        assertNull(net.tokenStore.refreshToken())
        assertNull(net.tokenStore.trustToken())
        assertEquals(listOf(SessionEvent.Ended(SessionEvent.Reason.ACCOUNT_DELETED)), events)
        assertEquals("Your account has been deleted.", events.single().let { (it as SessionEvent.Ended).userMessage })
        assertTrue(routes.requestsTo("v2/auth/logout").isEmpty())
    }

    @Test
    fun aWrongPassword_keepsTheAccount_andTheDialogOpenWithTheReason() {
        val viewModel = loaded()
        routes.on(DELETE_ACCOUNT_PATH, errorJson(400, "bad_request", "Invalid password"))

        viewModel.startDeletingAccount()
        viewModel.onDeletePasswordChange("wrong")
        runBlocking { viewModel.deleteAccount().join() }

        assertEquals("Invalid password", viewModel.deleting?.errorMessage)
        assertFalse(viewModel.deleting!!.isDeleting)
        assertEquals("access-1", net.tokenStore.accessToken())

        viewModel.cancelDeletingAccount()
        assertNull(viewModel.deleting)
    }
}
