package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.background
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.model.profile.NotificationCategoryDTO
import com.flykpicks.android.store.NotificationPreferencesState
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** Notifications (blueprint §10.17, iOS `NotificationsSettingsView`). */
@Composable
fun NotificationsScreen(viewModel: NotificationsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Notifications", onBack)
        NotificationsContent(
            state = state,
            onRetry = { viewModel.load() },
            onPushForAll = { viewModel.setPushForAll(it) },
            onPush = { category, on -> viewModel.setPush(category, on) },
            onEmail = { category, on -> viewModel.setEmail(category, on) },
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
    onRetry: () -> Unit,
    onPushForAll: (Boolean) -> Unit,
    onPush: (NotificationCategoryDTO, Boolean) -> Unit,
    onEmail: (NotificationCategoryDTO, Boolean) -> Unit,
) {
    when {
        state.categories.isEmpty() && state.errorMessage != null -> LoadErrorNotice(state.errorMessage, onRetry)
        !state.hasLoaded && state.categories.isEmpty() -> CenteredSpinner()
        else -> Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 32.dp),
        ) {
            SectionHeader("Master Toggle")
            GroupedCard {
                SwitchRow(
                    checked = state.pushOn,
                    onCheckedChange = onPushForAll,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    tint = FlykColors.Brass,
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(20.dp))
                    Text("Push Notifications", Modifier.weight(1f), style = FlykType.Body.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                }
            }
            SectionHeader("Categories", Modifier.padding(top = 20.dp))
            GroupedCard {
                state.categories.forEachIndexed { index, category ->
                    if (index > 0) GroupedDivider(Modifier.padding(start = 16.dp))
                    CategoryRow(category, onPush, onEmail)
                }
            }
        }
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

@Composable
private fun CategoryRow(
    category: NotificationCategoryDTO,
    onPush: (NotificationCategoryDTO, Boolean) -> Unit,
    onEmail: (NotificationCategoryDTO, Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(category.displayName, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            ChannelSwitch(Icons.Outlined.PhoneAndroid, "Push", category.push, FlykColors.Brass) { onPush(category, it) }
            ChannelSwitch(Icons.Outlined.Email, "Email", category.email, FlykColors.Sapphire) { onEmail(category, it) }
        }
    }
}

@Composable
private fun ChannelSwitch(icon: ImageVector, label: String, checked: Boolean, tint: Color, onCheckedChange: (Boolean) -> Unit) {
    SwitchRow(checked, onCheckedChange, tint = tint) {
        Icon(icon, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(16.dp))
        Text(label, style = FlykType.Caption, color = FlykColors.InkMuted)
    }
}

/** A label and a switch, the whole row one toggle for touch and accessibility. */
@Composable
private fun SwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color,
    label: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        label()
        Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = tint))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 800)
@Composable
private fun NotificationsPreview() {
    FlykPicksTheme {
        Column {
            NotificationsContent(
                state = NotificationPreferencesState(
                    categories = listOf(
                        NotificationCategoryDTO("ORDER_UPDATES", push = true, email = true),
                        NotificationCategoryDTO("PRICE_DROPS", push = true, email = false),
                        NotificationCategoryDTO("PROMOTIONS", push = false, email = false),
                    ),
                    hasLoaded = true,
                ),
                onRetry = {}, onPushForAll = {}, onPush = { _, _ -> }, onEmail = { _, _ -> },
            )
        }
    }
}
