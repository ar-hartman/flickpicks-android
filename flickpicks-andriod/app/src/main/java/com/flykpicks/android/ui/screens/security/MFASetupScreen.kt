package com.flykpicks.android.ui.screens.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.ui.components.DecoCTAButton
import com.flykpicks.android.ui.components.DecoSectionHeader
import com.flykpicks.android.ui.components.DecoTextField
import com.flykpicks.android.ui.components.DecoTextLink
import com.flykpicks.android.ui.components.InlineError
import com.flykpicks.android.ui.components.SecureWindow
import com.flykpicks.android.ui.components.TopBandDefaults
import com.flykpicks.android.ui.components.TopBandWithBack
import com.flykpicks.android.ui.components.decoCard
import com.flykpicks.android.ui.components.rememberSecondsUntil
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.textileBackground
import com.flykpicks.android.util.countdownText

/**
 * Blueprint §10.12, iOS `MFASetupView`: an SMS card and an authenticator-app card. Closes once
 * the backup codes are dismissed. iOS hides its navigation bar here; the band has a Back instead,
 * as on the library detail screens.
 */
@Composable
fun MFASetupScreen(viewModel: MFASetupViewModel, onBack: () -> Unit) {
    LaunchedEffect(viewModel.isDone) { if (viewModel.isDone) onBack() }

    MFASetupContent(
        sms = viewModel.sms,
        totp = viewModel.totp,
        isGeneratingTOTP = viewModel.isGeneratingTOTP,
        totpError = viewModel.totpError,
        onPhoneNumberChange = viewModel::onPhoneNumberChange,
        onSendCode = { viewModel.sendSmsCode() },
        onSmsCodeChange = viewModel::onSmsCodeChange,
        onVerifySms = { viewModel.verifySmsCode() },
        onResend = { viewModel.resendSmsCode() },
        onChangeNumber = viewModel::changePhoneNumber,
        onGenerateTOTP = { viewModel.generateTOTP() },
        onTOTPCodeChange = viewModel::onTOTPCodeChange,
        onVerifyTOTP = { viewModel.verifyTOTPCode() },
        onBack = onBack,
    )

    viewModel.backupCodes?.let {
        BackupCodesDialog(it, viewModel.backupCodesWarning, onDone = viewModel::finish)
    }
}

@Composable
internal fun MFASetupContent(
    sms: SmsSetupState,
    totp: TOTPVerificationState?,
    isGeneratingTOTP: Boolean,
    totpError: String?,
    onPhoneNumberChange: (String) -> Unit,
    onSendCode: () -> Unit,
    onSmsCodeChange: (String) -> Unit,
    onVerifySms: () -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
    onGenerateTOTP: () -> Unit,
    onTOTPCodeChange: (String) -> Unit,
    onVerifyTOTP: () -> Unit,
    onBack: () -> Unit,
) {
    // The authenticator secret is a credential: keep it out of screenshots and recents.
    if (totp != null) SecureWindow()

    Box(Modifier.fillMaxSize().textileBackground()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .statusBarsPadding()
                .padding(top = TopBandDefaults.ContentTopPadding + 8.dp, bottom = 32.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            DecoSectionHeader("Two-Factor Authentication", subtitle = "Add a second layer of security to your account.")
            SetupCard(Icons.Filled.Sms, "SMS Verification", "Receive a verification code via text message when signing in.") {
                SmsSteps(sms, onPhoneNumberChange, onSendCode, onSmsCodeChange, onVerifySms, onResend, onChangeNumber)
            }
            SetupCard(
                Icons.Filled.VerifiedUser,
                "Authenticator App",
                "Use an app like Google Authenticator or Authy to generate time-based codes.",
            ) {
                if (totp == null) {
                    DecoCTAButton(
                        "Generate QR Code",
                        onClick = onGenerateTOTP,
                        leadingIcon = Icons.Outlined.QrCode2,
                        isLoading = isGeneratingTOTP,
                    )
                    totpError?.let { InlineError(it) }
                } else {
                    TOTPSecretPanel(totp, onTOTPCodeChange, onVerifyTOTP)
                }
            }
        }
        TopBandWithBack(onBack)
    }
}

@Composable
private fun SetupCard(icon: ImageVector, title: String, caption: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().decoCard().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(18.dp))
            Text(title, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        }
        Text(caption, style = FlykType.Caption, color = FlykColors.InkMuted)
        content()
    }
}

@Composable
private fun SmsSteps(
    sms: SmsSetupState,
    onPhoneNumberChange: (String) -> Unit,
    onSendCode: () -> Unit,
    onSmsCodeChange: (String) -> Unit,
    onVerifySms: () -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
) {
    if (sms.verificationId == null) {
        DecoTextField(
            value = sms.phoneNumber,
            onValueChange = onPhoneNumberChange,
            placeholder = "Phone number",
            leadingIcon = Icons.Outlined.Phone,
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
            onImeAction = { if (sms.canSend) onSendCode() },
            contentType = ContentType.PhoneNumber,
            enabled = !sms.isSending,
        )
        DecoCTAButton("Send Code", onClick = onSendCode, isLoading = sms.isSending, isEnabled = sms.canSend || sms.isSending)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = FlykColors.Jade, modifier = Modifier.size(16.dp))
            Text("Code sent to ${sms.phoneNumber.trim()}", Modifier.weight(1f), style = FlykType.Footnote, color = FlykColors.InkMuted)
            DecoTextLink("Change", onChangeNumber)
        }
        DecoTextField(
            value = sms.code,
            onValueChange = onSmsCodeChange,
            placeholder = "6-digit code",
            leadingIcon = Icons.Outlined.Numbers,
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Done,
            onImeAction = { if (sms.canVerify) onVerifySms() },
            contentType = ContentType.SmsOtpCode,
            enabled = !sms.isVerifying,
        )
        DecoCTAButton("Verify", onClick = onVerifySms, isLoading = sms.isVerifying, isEnabled = sms.canVerify || sms.isVerifying)
        val wait = rememberSecondsUntil(sms.resendAvailableAt)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (sms.isResending) CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            if (wait > 0) {
                Text("Resend in ${countdownText(wait)}", Modifier.padding(vertical = 6.dp), style = FlykType.Footnote.copy(fontWeight = FontWeight.Medium), color = FlykColors.InkMuted)
            } else {
                DecoTextLink("Resend code", onClick = { if (!sms.isResending) onResend() })
            }
        }
    }
    sms.errorMessage?.let { InlineError(it) }
}

@Preview(device = "spec:width=411dp,height=1400dp")
@Composable
private fun MFASetupPreview() {
    FlykPicksTheme {
        MFASetupContent(
            sms = SmsSetupState(phoneNumber = "+1 555 123 4567", verificationId = "v1", errorMessage = "That code isn't right. Check it and try again."),
            totp = TOTPVerificationState("JBSWY3DPEHPK3PXP", "otpauth://totp/FlykPicks:ada@example.com?secret=JBSWY3DPEHPK3PXP&issuer=FlykPicks"),
            isGeneratingTOTP = false, totpError = null,
            onPhoneNumberChange = {}, onSendCode = {}, onSmsCodeChange = {}, onVerifySms = {}, onResend = {}, onChangeNumber = {},
            onGenerateTOTP = {}, onTOTPCodeChange = {}, onVerifyTOTP = {}, onBack = {},
        )
    }
}
