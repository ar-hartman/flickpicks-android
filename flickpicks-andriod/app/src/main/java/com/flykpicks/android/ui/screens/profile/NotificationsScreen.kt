package com.flykpicks.android.ui.screens.profile

import android.Manifest
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.push.NotificationPermission
import com.flykpicks.android.push.markNotificationPermissionAsked
import com.flykpicks.android.push.openNotificationSettings
import com.flykpicks.android.push.readNotificationPermission
import com.flykpicks.android.store.NotificationFlag
import com.flykpicks.android.store.NotificationPreferencesState
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/**
 * Notifications (blueprint §10.17; iOS `NotificationsSettingsView`, CLI-17): the account's
 * switches, Android's permission, and the test push. The rules are in [NotificationsViewModel].
 */
@Composable
fun NotificationsScreen(viewModel: NotificationsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prompt = rememberLauncherForActivityResult(RequestPermission()) {
        viewModel.onPermissionAnswered(context.readNotificationPermission(activity))
    }
    // On opening, and back from Android's settings, where the permission may have changed.
    LifecycleResumeEffect(Unit) {
        viewModel.onPermissionRead(context.readNotificationPermission(activity))
        onPauseOrDispose {}
    }
    val wantsPrompt = viewModel.wantsPermissionPrompt
    LaunchedEffect(wantsPrompt) {
        if (!wantsPrompt) return@LaunchedEffect
        viewModel.onPermissionPromptShown()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.markNotificationPermissionAsked()
            prompt.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.onPermissionAnswered(context.readNotificationPermission(activity))
        }
    }

    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Notifications", onBack)
        NotificationsContent(
            state = state,
            permission = viewModel.permission,
            isSendingTest = viewModel.isSendingTest,
            testMessage = viewModel.testMessage,
            onRetry = { viewModel.load() },
            onChange = { flag, on -> viewModel.change(flag, on) },
            onAllowNotifications = viewModel::askPermission,
            onOpenSettings = { context.openNotificationSettings() },
            onSendTest = { viewModel.sendTest() },
        )
    }
    viewModel.updateError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissError,
            title = { Text("Update Failed") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissError) { Text("OK") } },
        )
    }
}

@Composable
internal fun NotificationsContent(
    state: NotificationPreferencesState,
    permission: NotificationPermission?,
    isSendingTest: Boolean,
    testMessage: String?,
    onRetry: () -> Unit,
    onChange: (NotificationFlag, Boolean) -> Unit,
    onAllowNotifications: () -> Unit,
    onOpenSettings: () -> Unit,
    onSendTest: () -> Unit,
) {
    when {
        state.categories.isEmpty() && state.errorMessage != null -> LoadErrorNotice(state.errorMessage, onRetry)
        !state.hasLoaded -> CenteredSpinner()
        else -> Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 32.dp),
        ) {
            if (permission != null && !permission.allowsAlerts) {
                PermissionSection(permission, onAllowNotifications, onOpenSettings)
            }

            SectionHeader("Master Toggle")
            GroupedCard {
                SwitchRow(
                    checked = state.pushEnabled,
                    onCheckedChange = { onChange(NotificationFlag.Master, it) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    tint = FlykColors.Brass,
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(20.dp))
                    Text("Push Notifications", Modifier.weight(1f), style = FlykType.Body.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                }
            }
            if (!state.pushEnabled) {
                SectionFooter("No push notifications are sent while this is off. Your choices below are kept.")
            }

            SectionHeader("Categories", Modifier.padding(top = 20.dp))
            GroupedCard {
                state.categories.forEachIndexed { index, category ->
                    if (index > 0) GroupedDivider(Modifier.padding(start = 16.dp))
                    CategoryRow(category, pushAllowed = state.pushEnabled, onChange)
                }
            }

            GroupedCard(Modifier.padding(top = 28.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSendingTest, role = Role.Button, onClick = onSendTest)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Send Test Notification", Modifier.weight(1f), style = FlykType.Body, color = FlykColors.Brass)
                    if (isSendingTest) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
                    }
                }
            }
            SectionFooter(testMessage ?: "Sends a notification to this device, whatever the switches above say.")
        }
    }
}

/** Why this device can't show notifications, and the way to change it. */
@Composable
private fun PermissionSection(permission: NotificationPermission, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    val blocked = permission == NotificationPermission.BLOCKED
    SectionHeader("This Device")
    GroupedCard(Modifier.padding(bottom = 20.dp)) {
        Text(
            if (blocked) {
                "Notifications are turned off for this app in Android Settings, so none can be shown."
            } else {
                "Allow notifications so this device can show the ones you choose below."
            },
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = FlykType.Subheadline,
            color = FlykColors.Ink,
        )
        GroupedDivider(Modifier.padding(start = 16.dp))
        Text(
            if (blocked) "Open Settings" else "Allow Notifications",
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = if (blocked) onOpenSettings else onAllow)
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            style = FlykType.Body,
            color = FlykColors.Brass,
        )
    }
}

/** iOS's custom section headers here: brass, semibold, letter-spaced. */
@Composable
private fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(),
        modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
        color = FlykColors.Brass,
    )
}

/** iOS's section footers here: a caption in muted ink under the card. */
@Composable
private fun SectionFooter(text: String) {
    Text(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp), style = FlykType.Caption, color = FlykColors.InkMuted)
}

@Composable
private fun CategoryRow(category: NotificationCategoryDTO, pushAllowed: Boolean, onChange: (NotificationFlag, Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(category.displayName, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        category.explanation?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            // Kept, not sent, while the master switch is off.
            ChannelSwitch(Icons.Outlined.PhoneAndroid, "Push", category.push, FlykColors.Brass, enabled = pushAllowed) {
                onChange(NotificationFlag.Push(category.category), it)
            }
            ChannelSwitch(Icons.Outlined.Email, "Email", category.email, FlykColors.Sapphire) {
                onChange(NotificationFlag.Email(category.category), it)
            }
        }
    }
}

@Composable
private fun ChannelSwitch(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    tint: Color,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    // Dimmed with the switch while it can't be used, as iOS's disabled toggle is.
    val dim = Modifier.alpha(if (enabled) 1f else 0.4f)
    SwitchRow(checked, onCheckedChange, tint = tint, enabled = enabled) {
        Icon(icon, contentDescription = null, tint = FlykColors.InkMuted, modifier = dim.size(16.dp))
        Text(label, dim, style = FlykType.Caption, color = FlykColors.InkMuted)
    }
}

/** A label and a switch, the whole row one toggle for touch and accessibility. */
@Composable
private fun SwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color,
    enabled: Boolean = true,
    label: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        label()
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = tint))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 900)
@Composable
private fun NotificationsPreview() {
    FlykPicksTheme {
        Column {
            NotificationsContent(
                state = NotificationPreferencesState(
                    pushEnabled = true,
                    categories = listOf(
                        NotificationCategoryDTO("LIBRARY_REMINDERS", push = true, email = false),
                        NotificationCategoryDTO("PROMOTIONS", push = false, email = false),
                    ),
                    hasLoaded = true,
                ),
                permission = NotificationPermission.NOT_ASKED,
                isSendingTest = false,
                testMessage = null,
                onRetry = {}, onChange = { _, _ -> }, onAllowNotifications = {}, onOpenSettings = {}, onSendTest = {},
            )
        }
    }
}
