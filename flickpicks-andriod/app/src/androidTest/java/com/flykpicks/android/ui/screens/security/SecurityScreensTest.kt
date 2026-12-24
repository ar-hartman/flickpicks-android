package com.flykpicks.android.ui.screens.security

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.model.profile.MFAMethodDTO
import com.flykpicks.android.model.profile.MFAStatusDTO
import com.flykpicks.android.model.profile.SessionDTO
import com.flykpicks.android.model.profile.TrustedDeviceDTO
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.ui.theme.FlykPicksTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** The security screens' layouts and wiring, over fixed state. Their logic is covered by the JVM tests. */
class SecurityScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private fun status(vararg on: String, remaining: Int? = 8) =
        SecurityStatus(MFAStatusDTO(on.map { MFAMethodDTO(it, true, false, null) }, remaining))

    private val opened = mutableListOf<String>()
    private val disabled = mutableListOf<MFAMethod>()
    private var regenerations = 0
    private var backupCodeRequests = 0
    private var deletions = 0
    private var retries = 0
    private val chosen = mutableListOf<MFAMethod>()

    private fun showSecurity(status: SecurityStatus, totp: TOTPRowState = TOTPRowState(), signInChoice: SignInChoiceState = SignInChoiceState()) {
        compose.setContent {
            FlykPicksTheme {
                SecurityContent(
                    status = status,
                    totp = totp,
                    backupCodes = BackupCodesRowState(),
                    signInChoice = signInChoice,
                    onChooseSignInMethod = { chosen += it },
                    onOpen = { opened += it },
                    onBack = {},
                    onRetry = { retries++ },
                    onDisable = { disabled += it },
                    onRegenerateTOTP = { regenerations++ },
                    onBackupCodes = { backupCodeRequests++ },
                    onDeleteAccount = { deletions++ },
                )
            }
        }
    }

    // MARK: Security

    @Test
    fun withMethodsOn_eachCanBeDisabled_theAuthenticatorRegenerated_andCodesReplaced() {
        showSecurity(status("sms", "totp", remaining = 2))

        compose.onNodeWithText("Enabled").assertIsDisplayed()
        // Each is listed twice: under MFA Methods and under Code at Sign-In.
        compose.onAllNodes(hasText("SMS"))[0].assertIsDisplayed()
        compose.onAllNodes(hasText("Authenticator"))[0].assertIsDisplayed()
        compose.onNodeWithText("2 codes remaining").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Generate a new set so you don't get locked out.").assertIsDisplayed()
        compose.onNodeWithText("PROTECT YOUR ACCOUNT").assertDoesNotExist()

        compose.onAllNodes(hasText("Disable"))[1].performScrollTo().performClick()
        compose.onAllNodes(hasText("Regenerate"))[0].performScrollTo().performClick()
        compose.onAllNodes(hasText("Regenerate"))[1].performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(listOf(MFAMethod.TOTP), disabled)
            assertEquals(1, regenerations)
            assertEquals(1, backupCodeRequests)
        }
    }

    @Test
    fun withNothingOn_itOffersSetup_andHidesTheMethods() {
        showSecurity(status(remaining = null))

        compose.onNodeWithText("Disabled").assertIsDisplayed()
        compose.onNodeWithText("MFA METHODS").assertDoesNotExist()
        compose.onNodeWithText("Set up two-factor authentication").performScrollTo().performClick()
        compose.onNodeWithText("Active Sessions").performScrollTo().performClick()
        compose.onNodeWithText("Change Password").performScrollTo().performClick()

        assertEquals(listOf(NavRoutes.MFASetup.route, NavRoutes.ActiveSessions.route, NavRoutes.ChangePassword.route), opened)
    }

    @Test
    fun aBlockedRegenerate_isDisabled_andSaysWhy() {
        showSecurity(status("totp"), TOTPRowState(isBlocked = true, errorMessage = "Already regenerated recently. Try again in a few minutes."))

        compose.onNodeWithText("Already regenerated recently. Try again in a few minutes.").assertIsDisplayed()
        compose.onAllNodes(hasText("Regenerate"))[0].assertIsNotEnabled()
        // One method: nothing to choose between.
        compose.onNodeWithText("CODE AT SIGN-IN").assertDoesNotExist()
    }

    @Test
    fun withTwoMethods_theSignInOneIsChecked_andTheOtherCanBeChosen() {
        // No choice made: sign-in asks for the authenticator first, as the server does.
        showSecurity(status("email", "totp"))

        compose.onNodeWithText("CODE AT SIGN-IN").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Asked for at sign-in").assertIsDisplayed()
        // The second "Email" is the one under Code at Sign-In; the checked row can't be tapped.
        compose.onAllNodes(hasText("Authenticator"))[1].performScrollTo().performClick()
        compose.onAllNodes(hasText("Email"))[1].performScrollTo().performClick()

        compose.runOnIdle { assertEquals(listOf(MFAMethod.EMAIL), chosen) }
    }

    @Test
    fun aRefusedSignInChoice_saysWhy() {
        showSecurity(status("email", "totp"), signInChoice = SignInChoiceState(errorMessage = "This method is not enrolled."))

        compose.onNodeWithText("This method is not enrolled.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deleteAccount_andAFailedLoad_reachTheirActions() {
        showSecurity(SecurityStatus(errorMessage = "No internet connection."))

        compose.onNodeWithText("Delete Account").performScrollTo().performClick()
        compose.onNodeWithText("Try Again").performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(1, deletions)
            assertEquals(1, retries)
        }
    }

    @Test
    fun disablingNeedsAPassword_andShowsWhyItWasRefused() {
        var sheet by mutableStateOf(DisableMethodState(MFAMethod.SMS))
        var submits = 0
        compose.setContent {
            FlykPicksTheme {
                DisableMethodContent(sheet, { sheet = sheet.copy(password = it) }, { submits++ }, onCancel = {})
            }
        }

        compose.onNodeWithText("Disable SMS").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Account password").performTextInput("pw")
        compose.onNodeWithText("Disable SMS").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, submits)
            sheet = sheet.copy(errorMessage = "Password is incorrect.")
        }
        compose.onNodeWithText("Password is incorrect.").assertIsDisplayed()
    }

    @Test
    fun deletingTheAccount_needsThePassword() {
        var dialog by mutableStateOf(DeleteAccountState())
        var deletes = 0
        compose.setContent {
            FlykPicksTheme {
                DeleteAccountDialog(dialog, { dialog = dialog.copy(password = it) }, { deletes++ }, onCancel = {})
            }
        }

        compose.onNodeWithText("Delete").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("pw")
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { assertEquals(1, deletes) }
    }

    // MARK: Backup codes

    @Test
    fun backupCodes_cantBeDismissedUntilTheUserSaysTheyreSaved() {
        var done = 0
        compose.setContent {
            FlykPicksTheme { BackupCodesContent(listOf("AAAA-1111", "BBBB-2222"), SecurityViewModel.SHOWN_ONCE, onDone = { done++ }) }
        }

        compose.onNodeWithText("AAAA-1111").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsNotEnabled()
        compose.onNodeWithText("Copy all codes").performClick()
        compose.onNodeWithText("Copied").assertIsDisplayed()
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText("Done").assertIsEnabled().performClick()

        compose.runOnIdle { assertEquals(1, done) }
    }

    // MARK: Change password

    @Test
    fun changePassword_listsTheRules_andUpdatesOnlyWhenAllAreMet() {
        var submits = 0
        var canSubmit by mutableStateOf(false)
        compose.setContent {
            FlykPicksTheme {
                ChangePasswordContent(
                    currentPassword = "old", newPassword = "abc", confirmPassword = "",
                    rules = passwordRules("old", "abc", ""), canSubmit = canSubmit, isSubmitting = false, errorMessage = null,
                    onCurrentChange = {}, onNewChange = {}, onConfirmChange = {}, onSubmit = { submits++ }, onBack = {},
                )
            }
        }

        compose.onNodeWithText("At least 8 characters").assertIsDisplayed()
        compose.onNodeWithText("Passwords match").assertIsDisplayed()
        compose.onNodeWithText("Update Password").performClick()
        compose.runOnIdle {
            assertEquals(0, submits)
            canSubmit = true
        }
        compose.onNodeWithText("Update Password").performClick()
        compose.runOnIdle { assertEquals(1, submits) }
    }

    // MARK: Two-factor setup

    @Test
    fun smsSetup_goesFromTheNumberToTheCode_withAResendCountdown() {
        var sms by mutableStateOf(SmsSetupState(phoneNumber = "+1 555 123 4567"))
        var sends = 0
        var changes = 0
        compose.setContent {
            FlykPicksTheme {
                MFASetupContent(
                    email = EmailSetupState(), onSendEmailCode = {}, onEmailCodeChange = {}, onVerifyEmail = {}, onResendEmail = {},
                    sms = sms, totp = null, isGeneratingTOTP = false, totpError = null,
                    onPhoneNumberChange = {}, onSendCode = { sends++ }, onSmsCodeChange = {}, onVerifySms = {}, onResend = {},
                    onChangeNumber = { changes++ }, onGenerateTOTP = {}, onTOTPCodeChange = {}, onVerifyTOTP = {}, onBack = {},
                )
            }
        }

        // SMS is the last card, below email and the authenticator.
        compose.onNodeWithText("SEND CODE").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
            sms = sms.copy(verificationId = "v1", resendAvailableAt = Instant.now().plusSeconds(45))
        }
        compose.onNodeWithText("Code sent to +1 555 123 4567").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Resend in", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("VERIFY").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Change").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test
    fun emailSetup_isTheFirstCard_andGoesFromSendingToTheCode_withAResendCountdown() {
        var email by mutableStateOf(EmailSetupState())
        var sends = 0
        var verifies = 0
        compose.setContent {
            FlykPicksTheme {
                MFASetupContent(
                    email = email, onSendEmailCode = { sends++ }, onEmailCodeChange = {}, onVerifyEmail = { verifies++ }, onResendEmail = {},
                    sms = SmsSetupState(), totp = null, isGeneratingTOTP = false, totpError = null,
                    onPhoneNumberChange = {}, onSendCode = {}, onSmsCodeChange = {}, onVerifySms = {}, onResend = {},
                    onChangeNumber = {}, onGenerateTOTP = {}, onTOTPCodeChange = {}, onVerifyTOTP = {}, onBack = {},
                )
            }
        }

        compose.onNodeWithText("Email Codes").assertIsDisplayed()
        compose.onNodeWithText("EMAIL ME A CODE").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, sends)
            email = email.copy(verificationId = "v2", resendAvailableAt = Instant.now().plusSeconds(45))
        }
        compose.onNodeWithText("Code sent to your account's email address.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Resend in", substring = true).assertIsDisplayed()
        compose.onNodeWithText("VERIFY").assertIsNotEnabled()
        compose.runOnIdle { email = email.copy(code = "123456") }
        compose.onNodeWithText("VERIFY").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, verifies) }
    }

    @Test
    fun authenticatorSetup_showsTheQrCodeAndSecret() {
        compose.setContent {
            FlykPicksTheme {
                MFASetupContent(
                    email = EmailSetupState(), onSendEmailCode = {}, onEmailCodeChange = {}, onVerifyEmail = {}, onResendEmail = {},
                    sms = SmsSetupState(),
                    totp = TOTPVerificationState("JBSWY3DPEHPK3PXP", "otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP", code = "123456"),
                    isGeneratingTOTP = false, totpError = null,
                    onPhoneNumberChange = {}, onSendCode = {}, onSmsCodeChange = {}, onVerifySms = {}, onResend = {},
                    onChangeNumber = {}, onGenerateTOTP = {}, onTOTPCodeChange = {}, onVerifyTOTP = {}, onBack = {},
                )
            }
        }

        compose.onNodeWithContentDescription("QR code for your authenticator app").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("JBSWY3DPEHPK3PXP").assertIsDisplayed()
        compose.onNodeWithText("Can't scan? Use this code").performScrollTo().performClick()
        compose.onNodeWithText("otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("VERIFY").performScrollTo().assertIsEnabled()
    }

    // MARK: Devices

    @Test
    fun devices_listEach_withItsActionsInAMenu_andConfirmTheSweepingOnes() {
        val signedOut = mutableListOf<String>()
        val untrusted = mutableListOf<String>()
        var allOthers = 0
        compose.setContent {
            FlykPicksTheme {
                DevicesContent(
                    state = DevicesState(
                        sessions = listOf(
                            SessionDTO("s1", "Pixel 9 (Android 17)", "2026-10-15T18:00:00Z", isCurrent = true, deviceId = "d1"),
                            SessionDTO("s2", "iPad", "2026-10-12T09:30:00Z", isCurrent = false, deviceId = "d2"),
                        ),
                        trusted = listOf(TrustedDeviceDTO("d1", "Pixel 9 (Android 17)", null, null, "2026-11-14T18:00:00Z", isCurrent = true)),
                        hasLoaded = true,
                    ),
                    onBack = {}, onRefresh = {},
                    onSignOut = { signedOut += it.id },
                    onStopTrusting = { untrusted += it.deviceId },
                    onSignOutAllOthers = { allOthers++ },
                    onStopTrustingAll = {},
                )
            }
        }

        compose.onNodeWithText("Current").assertIsDisplayed()
        compose.onNodeWithText("Trusted until", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Actions for iPad").performClick()
        compose.onNodeWithText("Stop Trusting").assertDoesNotExist()
        compose.onNodeWithText("Sign Out").performClick()
        compose.onNodeWithContentDescription("Actions for Pixel 9 (Android 17)").performClick()
        compose.onNodeWithText("Sign Out").assertDoesNotExist()
        compose.onNodeWithText("Stop Trusting").performClick()

        compose.onNodeWithText("Revoke All Other Sessions").performClick()
        compose.onNodeWithText("Revoke All").performClick()

        compose.runOnIdle {
            assertEquals(listOf("s2"), signedOut)
            assertEquals(listOf("d1"), untrusted)
            assertEquals(1, allOthers)
        }
    }
}
