package com.flykpicks.android.ui.screens.security

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.profile.SessionDTO
import com.flykpicks.android.model.profile.TrustedDeviceDTO
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.GroupedSectionFooter
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting
import java.time.ZoneId
import java.util.Locale

/** Blueprint §10.10–10.11, iOS `ActiveSessionsView`, which titles itself "Devices". */
@Composable
fun DevicesScreen(viewModel: DevicesViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.load() }
    DevicesContent(
        state = viewModel.state,
        onBack = onBack,
        onRefresh = { viewModel.load() },
        onSignOut = { viewModel.signOut(it) },
        onStopTrusting = { viewModel.stopTrusting(it) },
        onSignOutAllOthers = { viewModel.signOutAllOthers() },
        onStopTrustingAll = { viewModel.stopTrustingAll() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DevicesContent(
    state: DevicesState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSignOut: (SessionDTO) -> Unit,
    onStopTrusting: (TrustedDeviceDTO) -> Unit,
    onSignOutAllOthers: () -> Unit,
    onStopTrustingAll: () -> Unit,
) {
    var confirmingSignOutAll by rememberSaveable { mutableStateOf(false) }
    var confirmingStopTrustingAll by rememberSaveable { mutableStateOf(false) }
    val nothingYet = state.sessions.isEmpty() && state.trusted.isEmpty()

    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Devices", onBack)
        PullToRefreshBox(
            isRefreshing = state.isLoading && state.hasLoaded,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                nothingYet && !state.hasLoaded && state.errorMessage == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
                        Text("Loading devices...", style = FlykType.Subheadline, color = FlykColors.InkMuted)
                    }
                }
                nothingYet && state.errorMessage != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(36.dp))
                        Text(state.errorMessage, style = FlykType.Subheadline, color = FlykColors.DangerRed, textAlign = TextAlign.Center)
                        TextButton(onClick = onRefresh) { Text("Retry", color = FlykColors.Brass) }
                    }
                }
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 32.dp),
                ) {
                    GroupedSectionHeader("Devices")
                    GroupedCard {
                        state.rows.forEachIndexed { index, row ->
                            if (index > 0) GroupedDivider(Modifier.padding(start = 56.dp))
                            DeviceRowView(row, onSignOut, onStopTrusting)
                        }
                        if (state.rows.isEmpty()) {
                            Text(
                                "No active sessions or trusted devices.",
                                Modifier.padding(16.dp),
                                style = FlykType.Subheadline,
                                color = FlykColors.InkMuted,
                            )
                        }
                    }
                    state.errorMessage?.let { GroupedSectionFooter(it, color = FlykColors.DangerRed) }

                    Spacer(Modifier.size(20.dp))
                    if (state.hasOtherSessions || state.hasTrustedDevices) {
                        GroupedCard {
                            if (state.hasOtherSessions) {
                                CenteredAction("Revoke All Other Sessions", state.isRevokingAll) { confirmingSignOutAll = true }
                            }
                            if (state.hasOtherSessions && state.hasTrustedDevices) GroupedDivider(Modifier.padding(start = 16.dp))
                            if (state.hasTrustedDevices) {
                                CenteredAction("Stop Trusting All Devices", state.isStoppingTrustAll) { confirmingStopTrustingAll = true }
                            }
                        }
                    }
                    if (!state.hasTrustedDevices) {
                        GroupedSectionFooter(
                            "No trusted devices. To trust a device, sign in and enable \"Don't ask for a code on this device\" " +
                                "when prompted for a verification code.",
                        )
                    }
                }
            }
        }
    }

    if (confirmingSignOutAll) {
        ConfirmDialog(
            title = "Revoke All Sessions",
            message = "This will sign out all other devices. You will remain signed in on this device.",
            confirm = "Revoke All",
            onConfirm = {
                confirmingSignOutAll = false
                onSignOutAllOthers()
            },
            onDismiss = { confirmingSignOutAll = false },
        )
    }
    if (confirmingStopTrustingAll) {
        ConfirmDialog(
            title = "Stop Trusting All Devices",
            message = "This device is included. The next sign-in on any device will require a verification code.",
            confirm = "Stop Trusting All",
            onConfirm = {
                confirmingStopTrustingAll = false
                onStopTrustingAll()
            },
            onDismiss = { confirmingStopTrustingAll = false },
        )
    }
}

/**
 * Icon, name, "Current" and "Trusted until" badges, when it was last seen; the row's actions
 * (sign out, stop trusting) are in its menu. iOS hides them behind a swipe.
 */
@Composable
private fun DeviceRowView(row: DeviceRow, onSignOut: (SessionDTO) -> Unit, onStopTrusting: (TrustedDeviceDTO) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            deviceIcon(row.name),
            contentDescription = null,
            tint = if (row.isCurrent) FlykColors.Brass else FlykColors.InkMuted,
            modifier = Modifier.width(28.dp).size(24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.name, style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                if (row.isCurrent) StatusBadge("Current", FlykColors.Brass)
                trustedUntil(row.trusted)?.let { StatusBadge(it, TrustedGreen) }
            }
            Text(subtitle(row), style = FlykType.Caption, color = FlykColors.InkMuted)
        }
        if (row.canSignOut || row.canStopTrusting) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Actions for ${row.name}", tint = FlykColors.InkMuted)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (row.canSignOut) {
                        DropdownMenuItem(
                            text = { Text("Sign Out", color = FlykColors.DangerRed) },
                            onClick = {
                                menuOpen = false
                                row.session?.let(onSignOut)
                            },
                        )
                    }
                    if (row.canStopTrusting) {
                        DropdownMenuItem(
                            text = { Text("Stop Trusting") },
                            onClick = {
                                menuOpen = false
                                row.trusted?.let(onStopTrusting)
                            },
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** iOS's `.green`. */
private val TrustedGreen = Color(0xFF34C759)

/** iOS shows the server's raw timestamps here (ios-gaps.md G46). */
internal fun subtitle(row: DeviceRow, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String = when {
    row.session != null -> "Last active: ${DateFormatting.displayDateTime(row.session.lastActive, zone, locale)}"
    row.trusted != null -> "Trusted · not signed in · Last used: ${DateFormatting.displayDateTime(row.trusted.lastUsedAt, zone, locale)}"
    else -> ""
}

internal fun trustedUntil(trusted: TrustedDeviceDTO?, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? {
    val expiresAt = trusted?.expiresAt ?: return null
    if (DateFormatting.parseInstant(expiresAt) == null) return "Trusted"
    return "Trusted until ${DateFormatting.displayDate(expiresAt, zone, locale)}"
}

/** By what the device calls itself, as iOS guesses; Android devices name themselves "… (Android N)". */
private fun deviceIcon(name: String): ImageVector {
    val lowered = name.lowercase(Locale.ROOT)
    return when {
        "ipad" in lowered || "tablet" in lowered -> Icons.Outlined.TabletAndroid
        "iphone" in lowered || "phone" in lowered || "android" in lowered -> Icons.Outlined.PhoneAndroid
        "mac" in lowered || "desktop" in lowered -> Icons.Outlined.DesktopWindows
        "web" in lowered || "browser" in lowered -> Icons.Outlined.Language
        else -> Icons.Outlined.Laptop
    }
}

@Composable
private fun CenteredAction(title: String, isBusy: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !isBusy, role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        if (isBusy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.DangerRed, strokeWidth = 2.dp)
        } else {
            Text(title, style = FlykType.Body.copy(fontWeight = FontWeight.Medium), color = FlykColors.DangerRed)
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = FlykColors.DangerRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun DevicesPreview() {
    FlykPicksTheme {
        DevicesContent(
            state = DevicesState(
                sessions = listOf(
                    SessionDTO("s1", "Google Pixel 9 (Android 17)", "2026-10-15T18:00:00Z", isCurrent = true, deviceId = "d1"),
                    SessionDTO("s2", "iPhone (iOS 18.1)", "2026-10-12T09:30:00Z", isCurrent = false, deviceId = "d2"),
                    SessionDTO("s3", "Admin portal", null, isCurrent = false, deviceId = null),
                ),
                trusted = listOf(TrustedDeviceDTO("d1", "Google Pixel 9 (Android 17)", null, null, "2026-11-14T18:00:00Z", isCurrent = true)),
                hasLoaded = true,
            ),
            onBack = {}, onRefresh = {}, onSignOut = {}, onStopTrusting = {}, onSignOutAllOthers = {}, onStopTrustingAll = {},
        )
    }
}
