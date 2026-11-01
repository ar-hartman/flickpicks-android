package com.flykpicks.android.ui.screens.security

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.GroupedPage
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** Blueprint §10.9, iOS `ChangePasswordView`. Closes itself once the server accepts the change. */
@Composable
fun ChangePasswordScreen(viewModel: ChangePasswordViewModel, onBack: () -> Unit) {
    LaunchedEffect(viewModel.isDone) { if (viewModel.isDone) onBack() }

    ChangePasswordContent(
        currentPassword = viewModel.currentPassword,
        newPassword = viewModel.newPassword,
        confirmPassword = viewModel.confirmPassword,
        rules = viewModel.rules,
        canSubmit = viewModel.canSubmit,
        isSubmitting = viewModel.isSubmitting,
        errorMessage = viewModel.errorMessage,
        onCurrentChange = { viewModel.currentPassword = it },
        onNewChange = { viewModel.newPassword = it },
        onConfirmChange = { viewModel.confirmPassword = it },
        onSubmit = { viewModel.submit() },
        onBack = onBack,
    )
}

@Composable
internal fun ChangePasswordContent(
    currentPassword: String,
    newPassword: String,
    confirmPassword: String,
    rules: List<PasswordRule>,
    canSubmit: Boolean,
    isSubmitting: Boolean,
    errorMessage: String?,
    onCurrentChange: (String) -> Unit,
    onNewChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    GroupedPage("Change Password", onBack) {
        GroupedSectionHeader("Current Password")
        GroupedCard {
            GroupedPasswordField(currentPassword, onCurrentChange, "Current Password", enabled = !isSubmitting)
        }

        Spacer(Modifier.size(20.dp))
        GroupedSectionHeader("New Password")
        GroupedCard {
            GroupedPasswordField(newPassword, onNewChange, "New Password", enabled = !isSubmitting, contentType = ContentType.NewPassword)
            GroupedDivider(Modifier.padding(start = 16.dp))
            GroupedPasswordField(
                confirmPassword,
                onConfirmChange,
                "Confirm New Password",
                enabled = !isSubmitting,
                contentType = ContentType.NewPassword,
                imeAction = ImeAction.Done,
                onDone = { if (canSubmit) onSubmit() },
            )
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rules.forEach { RuleRow(it) }
        }

        errorMessage?.let {
            Spacer(Modifier.size(20.dp))
            GroupedCard { Text(it, Modifier.padding(16.dp), style = FlykType.Subheadline, color = FlykColors.DangerRed) }
        }

        Spacer(Modifier.size(20.dp))
        GroupedCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canSubmit, role = Role.Button, onClick = onSubmit)
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
                } else {
                    Text(
                        "Update Password",
                        style = FlykType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canSubmit) FlykColors.Brass else FlykColors.InkMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun RuleRow(rule: PasswordRule) {
    val (icon, color) = when (rule.state) {
        PasswordRule.State.MET -> Icons.Filled.CheckCircle to FlykColors.Brass
        PasswordRule.State.VIOLATED -> Icons.Filled.Cancel to FlykColors.DangerRed
        PasswordRule.State.PENDING -> Icons.Outlined.Circle to FlykColors.InkMuted
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
        Text(
            rule.label,
            style = FlykType.Caption,
            color = if (rule.state == PasswordRule.State.MET) FlykColors.Ink else color,
        )
    }
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun ChangePasswordPreview() {
    FlykPicksTheme {
        ChangePasswordContent(
            currentPassword = "old", newPassword = "newpass1", confirmPassword = "newpass",
            rules = passwordRules("old", "newpass1", "newpass"), canSubmit = false, isSubmitting = false,
            errorMessage = "This password has appeared in a data breach. Choose a different one.",
            onCurrentChange = {}, onNewChange = {}, onConfirmChange = {}, onSubmit = {}, onBack = {},
        )
    }
}
