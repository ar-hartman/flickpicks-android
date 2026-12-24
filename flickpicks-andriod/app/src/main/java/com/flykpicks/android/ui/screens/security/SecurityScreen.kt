package com.flykpicks.android.ui.screens.security

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import com.flykpicks.android.model.profile.MFAMethod
import com.flykpicks.android.model.profile.MFAMethodDTO
import com.flykpicks.android.model.profile.MFAStatusDTO
import com.flykpicks.android.ui.components.DecoSecureField
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.GroupedPage
import com.flykpicks.android.ui.components.GroupedRow
import com.flykpicks.android.ui.components.GroupedSectionFooter
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.components.GroupedSheet
import com.flykpicks.android.ui.components.SheetTopBar
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.components.sheetCard
import com.flykpicks.android.ui.navigation.NavRoutes
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** Blueprint §10.9, iOS `SecurityView`. [onOpen] takes a route. */
@Composable
fun SecurityScreen(viewModel: SecurityViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    // Every time the screen comes back into view (from setting up MFA, say), as iOS's `.task` does.
    LaunchedEffect(Unit) { viewModel.load() }

    SecurityContent(
        status = viewModel.status,
        totp = TOTPRowState(viewModel.isRegeneratingTOTP, viewModel.isTOTPRegenerationBlocked, viewModel.totpError),
        backupCodes = BackupCodesRowState(viewModel.isRegeneratingBackupCodes, viewModel.backupCodesError),
        signInChoice = SignInChoiceState(viewModel.choosingSignInMethod, viewModel.signInMethodError),
        onChooseSignInMethod = { viewModel.chooseSignInMethod(it) },
        onOpen = onOpen,
        onBack = onBack,
        onRetry = { viewModel.load() },
        onDisable = viewModel::startDisabling,
        onRegenerateTOTP = { viewModel.regenerateTOTP() },
        onBackupCodes = { viewModel.requestBackupCodes() },
        onDeleteAccount = viewModel::startDeletingAccount,
    )

    viewModel.disabling?.let { sheet ->
        DisableMethodSheet(
            state = sheet,
            onPasswordChange = viewModel::onDisablePasswordChange,
            onSubmit = { viewModel.submitDisable() },
            onCancel = viewModel::cancelDisabling,
        )
    }
    viewModel.regeneratedTOTP?.let { sheet ->
        RegeneratedTOTPSheet(
            state = sheet,
            onCodeChange = viewModel::onRegeneratedCodeChange,
            onVerify = { viewModel.verifyRegeneratedTOTP() },
            onCancel = viewModel::cancelRegeneratedTOTP,
        )
    }
    if (viewModel.confirmingBackupCodeRegeneration) {
        AlertDialog(
            onDismissRequest = viewModel::cancelBackupCodeRegeneration,
            title = { Text("Regenerate backup codes?") },
            text = { Text("Your previous backup codes will stop working immediately. Save the new set before closing.") },
            confirmButton = {
                TextButton(onClick = { viewModel.regenerateBackupCodes() }) { Text("Regenerate", color = FlykColors.DangerRed) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelBackupCodeRegeneration) { Text("Cancel") } },
        )
    }
    viewModel.backupCodes?.let { BackupCodesDialog(it.codes, it.warning, onDone = viewModel::dismissBackupCodes) }
    viewModel.deleting?.let { dialog ->
        DeleteAccountDialog(
            state = dialog,
            onPasswordChange = viewModel::onDeletePasswordChange,
            onDelete = { viewModel.deleteAccount() },
            onCancel = viewModel::cancelDeletingAccount,
        )
    }
}

internal data class TOTPRowState(val isRegenerating: Boolean = false, val isBlocked: Boolean = false, val errorMessage: String? = null)

internal data class BackupCodesRowState(val isRegenerating: Boolean = false, val errorMessage: String? = null)

/** [choosing] is the method being made the sign-in one, while that runs. */
internal data class SignInChoiceState(val choosing: MFAMethod? = null, val errorMessage: String? = null)

@Composable
internal fun SecurityContent(
    status: SecurityStatus,
    totp: TOTPRowState,
    backupCodes: BackupCodesRowState,
    signInChoice: SignInChoiceState,
    onChooseSignInMethod: (MFAMethod) -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onDisable: (MFAMethod) -> Unit,
    onRegenerateTOTP: () -> Unit,
    onBackupCodes: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    GroupedPage("Security", onBack) {
        GroupedSectionHeader("Account Security")
        GroupedCard {
            GroupedRow("Change Password", icon = Icons.Outlined.Lock, onClick = { onOpen(NavRoutes.ChangePassword.route) })
            GroupedDivider(Modifier.padding(start = 52.dp))
            GroupedRow("Multi-Factor Authentication", icon = Icons.Outlined.Shield, onClick = { onOpen(NavRoutes.MFASetup.route) }) {
                when {
                    status.isLoading && status.mfa == null ->
                        CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
                    status.isMFAEnabled -> StatusBadge("Enabled", FlykColors.Brass)
                    else -> StatusBadge("Disabled", FlykColors.InkMuted, background = FlykColors.Ink.copy(alpha = 0.08f))
                }
            }
        }

        if (status.isMFAEnabled) {
            SectionGap()
            GroupedSectionHeader("MFA Methods")
            GroupedCard {
                status.enabledMethods.forEachIndexed { index, method ->
                    if (index > 0) GroupedDivider(Modifier.padding(start = 52.dp))
                    MethodRow(method, totp, onDisable = { onDisable(method) }, onRegenerate = onRegenerateTOTP)
                }
            }

            if (status.showsSignInChoice) {
                SectionGap()
                GroupedSectionHeader("Code at Sign-In")
                GroupedCard {
                    status.enabledMethods.forEachIndexed { index, method ->
                        if (index > 0) GroupedDivider(Modifier.padding(start = 52.dp))
                        SignInMethodRow(
                            method,
                            isChosen = status.mfa?.signInMethod == method,
                            isChoosing = signInChoice.choosing == method,
                            enabled = signInChoice.choosing == null,
                            onClick = { onChooseSignInMethod(method) },
                        )
                    }
                }
                GroupedSectionFooter(
                    signInChoice.errorMessage ?: "Signing in asks for a code from the checked method. A backup code works instead.",
                    color = if (signInChoice.errorMessage != null) FlykColors.DangerRed else FlykColors.GroupedSecondaryText,
                )
            }

            SectionGap()
            GroupedSectionHeader("Backup Codes")
            GroupedCard { BackupCodesRow(status.mfa?.backupCodesRemaining, backupCodes, onBackupCodes) }
            GroupedSectionFooter(
                "Codes are shown once when generated and cannot be re-viewed. Regenerating issues a new set and " +
                    "immediately invalidates all previous codes.",
            )
        }

        if (status.showsSetupPrompt) {
            SectionGap()
            GroupedSectionHeader("Protect Your Account")
            GroupedCard {
                GroupedRow(
                    "Set up two-factor authentication",
                    icon = Icons.Outlined.GppMaybe,
                    tint = FlykColors.Brass,
                    onClick = { onOpen(NavRoutes.MFASetup.route) },
                )
            }
            GroupedSectionFooter("Set up email codes or an authenticator app to protect your account.")
        }

        SectionGap()
        GroupedSectionHeader("Sessions")
        GroupedCard {
            GroupedRow("Active Sessions", icon = Icons.Outlined.Devices, onClick = { onOpen(NavRoutes.ActiveSessions.route) })
        }

        SectionGap()
        GroupedSectionHeader("Danger Zone")
        GroupedCard {
            GroupedRow(
                "Delete Account",
                icon = Icons.Outlined.Delete,
                tint = FlykColors.DangerRed,
                iconTint = FlykColors.DangerRed,
                onClick = onDeleteAccount,
                chevron = false,
            )
        }
        GroupedSectionFooter("Permanently deletes your account and all associated data. This action cannot be undone.")

        status.errorMessage?.let { message ->
            SectionGap()
            GroupedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, style = FlykType.Subheadline, color = FlykColors.DangerRed)
                    Text(
                        "Try Again",
                        Modifier.padding(vertical = 2.dp).clickable(role = Role.Button, onClick = onRetry),
                        style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.Brass,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionGap() = Spacer(Modifier.size(20.dp))

private val MFAMethod.icon: ImageVector
    get() = when (this) {
        MFAMethod.SMS -> Icons.Outlined.Sms
        MFAMethod.TOTP -> Icons.Outlined.VerifiedUser
        MFAMethod.EMAIL -> Icons.Outlined.Email
    }

/** A method that's on: its name, "Regenerate" for the authenticator, and "Disable". */
@Composable
private fun MethodRow(method: MFAMethod, totp: TOTPRowState, onDisable: () -> Unit, onRegenerate: () -> Unit) {
    Column {
        GroupedRow(method.displayName, icon = method.icon) {
            if (method == MFAMethod.TOTP) {
                if (totp.isRegenerating) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
                } else {
                    SmallAction("Regenerate", if (totp.isBlocked) FlykColors.InkMuted else FlykColors.Brass, enabled = !totp.isBlocked, onRegenerate)
                }
            }
            SmallAction("Disable", FlykColors.DangerRed, enabled = true, onClick = onDisable)
        }
        if (method == MFAMethod.TOTP) {
            totp.errorMessage?.let {
                Text(it, Modifier.padding(start = 52.dp, end = 16.dp, bottom = 10.dp), style = FlykType.Caption, color = FlykColors.DangerRed)
            }
        }
    }
}

/** One choice under "Code at Sign-In": checked when sign-in asks for it; tap to choose it. */
@Composable
private fun SignInMethodRow(method: MFAMethod, isChosen: Boolean, isChoosing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    GroupedRow(
        method.displayName,
        modifier = Modifier.semantics { selected = isChosen },
        icon = method.icon,
        onClick = if (enabled && !isChosen) onClick else null,
        chevron = false,
    ) {
        when {
            isChoosing -> CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            isChosen -> Icon(Icons.Filled.Check, contentDescription = "Asked for at sign-in", tint = FlykColors.Brass, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SmallAction(title: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(title, style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}

/** iOS's wording and colors by how many codes are left: none set up, none left, 1–2, more. */
@Composable
private fun BackupCodesRow(remaining: Int?, state: BackupCodesRowState, onClick: () -> Unit) {
    val color = when (remaining) {
        null -> FlykColors.InkMuted
        0 -> FlykColors.DangerRed
        1, 2 -> WarningOrange
        else -> FlykColors.Ink
    }
    val label = when (remaining) {
        null -> "Not set up"
        0 -> "No codes remaining"
        1 -> "1 code remaining"
        else -> "$remaining codes remaining"
    }
    val secondary = when (remaining) {
        0 -> "If you lose your authenticator you won't be able to sign in."
        1, 2 -> "Generate a new set so you don't get locked out."
        else -> null
    }
    Column(Modifier.padding(bottom = if (secondary != null || state.errorMessage != null) 10.dp else 0.dp)) {
        GroupedRow(label, icon = Icons.Outlined.Key, tint = color, iconTint = color) {
            if (state.isRegenerating) {
                CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            } else {
                SmallAction(if (remaining == null || remaining == 0) "Generate" else "Regenerate", FlykColors.Brass, enabled = true, onClick)
            }
        }
        secondary?.let { Text(it, Modifier.padding(start = 52.dp, end = 16.dp), style = FlykType.Caption, color = color) }
        state.errorMessage?.let { Text(it, Modifier.padding(start = 52.dp, end = 16.dp), style = FlykType.Caption, color = FlykColors.DangerRed) }
    }
}

/** Password, then "Disable <method>" (iOS `DisableMethodSheet`). Can't be dismissed mid-request. */
@Composable
internal fun DisableMethodSheet(state: DisableMethodState, onPasswordChange: (String) -> Unit, onSubmit: () -> Unit, onCancel: () -> Unit) {
    GroupedSheet(isBusy = state.isSubmitting, onDismiss = onCancel) {
        DisableMethodContent(state, onPasswordChange, onSubmit, onCancel)
    }
}

@Composable
internal fun DisableMethodContent(state: DisableMethodState, onPasswordChange: (String) -> Unit, onSubmit: () -> Unit, onCancel: () -> Unit) {
    val name = state.method.displayName
    val canSubmit = state.password.isNotEmpty() && !state.isSubmitting
    Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        SheetTopBar("Disable", onCancel, enabled = !state.isSubmitting)
        GroupedSectionHeader("Disable $name", Modifier.padding(top = 8.dp))
        Column(Modifier.fillMaxWidth().sheetCard()) {
            GroupedPasswordField(
                state.password,
                onPasswordChange,
                "Account password",
                enabled = !state.isSubmitting,
                imeAction = ImeAction.Done,
                onDone = { if (canSubmit) onSubmit() },
            )
        }
        if (state.errorMessage != null) {
            GroupedSectionFooter(state.errorMessage, color = FlykColors.DangerRed)
        } else {
            GroupedSectionFooter("Confirm your password to disable this method.")
        }
        Spacer(Modifier.size(20.dp))
        Row(
            Modifier.fillMaxWidth().sheetCard().clickable(enabled = canSubmit, role = Role.Button, onClick = onSubmit).padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isSubmitting) CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.DangerRed, strokeWidth = 2.dp)
            Text(
                if (state.isSubmitting) "Disabling..." else "Disable $name",
                style = FlykType.Body.copy(fontWeight = FontWeight.Bold),
                color = FlykColors.DangerRed.copy(alpha = if (canSubmit || state.isSubmitting) 1f else 0.4f),
            )
        }
    }
}

/**
 * The new authenticator secret, confirmed with a code from it (iOS `RegeneratedTOTPSheet`, which
 * only shows the secret). Kept out of screenshots; can't be dismissed while verifying.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RegeneratedTOTPSheet(
    state: TOTPVerificationState,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onCancel: () -> Unit,
) {
    val busy by rememberUpdatedState(state.isVerifying)
    val staysOpenWhileBusy = remember { { value: SheetValue -> value != SheetValue.Hidden || !busy } }
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = staysOpenWhileBusy),
        containerColor = FlykColors.Canvas,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetTopBar("New authenticator code", onCancel, enabled = !state.isVerifying)
            Text(
                "Scan this new code with your authenticator app, then enter a code from it. Until you do, your current code keeps working.",
                style = FlykType.Subheadline,
                color = FlykColors.InkMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            TOTPSecretPanel(state, onCodeChange, onVerify)
        }
    }
}

/** iOS's "Delete Account" alert: a password, then Delete. Its error shows in the dialog. */
@Composable
internal fun DeleteAccountDialog(state: DeleteAccountState, onPasswordChange: (String) -> Unit, onDelete: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Delete Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    state.errorMessage ?: "Enter your password to confirm account deletion. This cannot be undone.",
                    color = if (state.errorMessage != null) FlykColors.DangerRed else FlykColors.Ink,
                )
                DecoSecureField(
                    state.password,
                    onPasswordChange,
                    "Enter your password",
                    imeAction = ImeAction.Done,
                    enabled = !state.isDeleting,
                )
                if (state.isDeleting) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
                        Text("Deleting account...", style = FlykType.Footnote, color = FlykColors.InkMuted)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDelete, enabled = state.password.isNotEmpty() && !state.isDeleting) {
                Text("Delete", color = FlykColors.DangerRed.copy(alpha = if (state.password.isNotEmpty() && !state.isDeleting) 1f else 0.4f))
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !state.isDeleting) { Text("Cancel") } },
    )
}

@Preview(device = "spec:width=411dp,height=1300dp")
@Composable
private fun SecurityPreview() {
    FlykPicksTheme {
        SecurityContent(
            status = SecurityStatus(
                MFAStatusDTO(
                    listOf(MFAMethodDTO("sms", true, true, null), MFAMethodDTO("totp", true, false, null)),
                    backupCodesRemaining = 2,
                ),
            ),
            totp = TOTPRowState(errorMessage = "Already regenerated recently. Try again in a few minutes."),
            backupCodes = BackupCodesRowState(),
            signInChoice = SignInChoiceState(), onChooseSignInMethod = {},
            onOpen = {}, onBack = {}, onRetry = {}, onDisable = {}, onRegenerateTOTP = {}, onBackupCodes = {}, onDeleteAccount = {},
        )
    }
}
