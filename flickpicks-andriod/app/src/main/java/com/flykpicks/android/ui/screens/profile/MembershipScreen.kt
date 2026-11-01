package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.model.enums.MembershipTier
import com.flykpicks.android.model.profile.MembershipDTO
import com.flykpicks.android.model.profile.MembershipTierInfo
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting
import java.util.Locale

/** The plan and the tiers to switch to (blueprint §10.16, iOS `MembershipView`). */
@Composable
fun MembershipScreen(viewModel: MembershipViewModel, onBack: () -> Unit) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("Membership", onBack)
        val membership = profile.membership
        when {
            membership != null -> MembershipContent(
                membership = membership,
                changingTo = viewModel.changingTo,
                isCanceling = viewModel.isCanceling,
                actionError = viewModel.actionError,
                onChangePlan = { viewModel.changePlan(it) },
                onCancel = viewModel::askToCancel,
                onDismissError = viewModel::dismissError,
            )
            viewModel.loadError != null -> MembershipLoadError(checkNotNull(viewModel.loadError), onRetry = { viewModel.load() })
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = FlykColors.Brass, strokeWidth = 2.5.dp)
            }
        }
    }

    if (viewModel.isConfirmingCancel) {
        AlertDialog(
            onDismissRequest = viewModel::keepMembership,
            title = { Text("Cancel Membership") },
            text = {
                Text(
                    "Are you sure you want to cancel your membership? You will lose access to premium features " +
                        "at the end of your billing period.",
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmCancel() }) { Text("Cancel Membership", color = FlykColors.DangerRed) }
            },
            dismissButton = { TextButton(onClick = viewModel::keepMembership) { Text("Keep Membership") } },
        )
    }
}

private val CardShape = RoundedCornerShape(18.dp)
private val TierShape = RoundedCornerShape(14.dp)
private val ButtonShape = RoundedCornerShape(4.dp)

/** "$9.99/mo", or null for a free plan. */
private fun monthly(price: Double): String? = if (price > 0) String.format(Locale.US, "$%.2f/mo", price) else null

@Composable
internal fun MembershipContent(
    membership: MembershipDTO,
    changingTo: MembershipTier?,
    isCanceling: Boolean,
    actionError: String?,
    onChangePlan: (MembershipTier) -> Unit,
    onCancel: () -> Unit,
    onDismissError: () -> Unit,
) {
    val current = membership.membershipTier
    val busy = changingTo != null || isCanceling
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        CurrentPlanCard(membership)

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Plans", style = FlykType.Headline.copy(fontWeight = FontWeight.Bold), color = FlykColors.Ink)
            Text(
                "Tier changes apply immediately. Billing is not enforced in this build.",
                style = FlykType.Caption,
                color = FlykColors.InkMuted,
            )
            MembershipTierInfo.allTiers.forEach { info ->
                TierCard(
                    info = info,
                    isCurrent = info.tier == current,
                    isCanceled = membership.isCanceled,
                    label = changePlanLabel(current, info.tier),
                    isChanging = changingTo == info.tier,
                    enabled = !busy,
                    onSelect = { onChangePlan(info.tier) },
                )
            }
        }

        actionError?.let { ActionErrorBanner(it, onDismissError) }

        if (!membership.isCanceled && current != MembershipTier.FREE) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(ButtonShape)
                    .border(1.dp, FlykColors.DangerRed.copy(alpha = 0.4f), ButtonShape)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onCancel)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCanceling) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.DangerRed, strokeWidth = 2.dp)
                } else {
                    Text(
                        "Cancel Membership",
                        style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
                        color = FlykColors.DangerRed,
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrentPlanCard(membership: MembershipDTO) {
    Row(
        Modifier
            .fillMaxWidth()
            .shadowed(CardShape, radius = 4.dp, alpha = 0.1f)
            .clip(CardShape)
            .background(FlykColors.Surface)
            .border(2.dp, FlykColors.Brass, CardShape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "CURRENT PLAN",
                style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
                color = FlykColors.Brass,
            )
            Text(
                membership.membershipTier.displayName,
                style = FlykType.Title2.copy(fontWeight = FontWeight.Bold),
                color = FlykColors.Ink,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val price = monthly(membership.price)
            Text(
                price ?: "Free",
                style = FlykType.Title3.copy(fontWeight = FontWeight.SemiBold),
                color = if (price != null) FlykColors.Ink else FlykColors.Jade,
            )
            val renewal = membership.renewalDate?.let { DateFormatting.displayDate(it) }
            if (membership.isCanceled) {
                Text("Canceled", style = FlykType.Caption.copy(fontWeight = FontWeight.Medium), color = FlykColors.DangerRed)
                // The blueprint's "active until renewal date"; iOS shows only "Canceled".
                if (renewal != null) Text("Ends $renewal", style = FlykType.Caption, color = FlykColors.InkMuted)
            } else if (renewal != null) {
                Text("Renews $renewal", style = FlykType.Caption, color = FlykColors.InkMuted)
            }
        }
    }
}

@Composable
private fun TierCard(
    info: MembershipTierInfo,
    isCurrent: Boolean,
    isCanceled: Boolean,
    label: String,
    isChanging: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .shadowed(TierShape, radius = 3.dp, alpha = 0.06f)
            .clip(TierShape)
            .background(FlykColors.Surface)
            .border(if (isCurrent) 2.dp else 1.dp, if (isCurrent) FlykColors.Brass else FlykColors.Ink.copy(alpha = 0.08f), TierShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                info.tier.displayName,
                Modifier.weight(1f),
                style = FlykType.Headline.copy(fontWeight = FontWeight.Bold),
                color = FlykColors.Ink,
            )
            val price = monthly(info.monthlyPrice)
            Text(
                price ?: "Free",
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = if (price != null) FlykColors.Ink else FlykColors.Jade,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            info.features.forEach { feature ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(12.dp).padding(top = 2.dp))
                    Text(feature, style = FlykType.Caption, color = FlykColors.InkMuted)
                }
            }
        }
        if (isCurrent && !isCanceled) {
            Text(
                "Current Plan",
                Modifier
                    .fillMaxWidth()
                    .clip(ButtonShape)
                    .background(FlykColors.Brass.copy(alpha = 0.1f))
                    .padding(vertical = 8.dp),
                style = FlykType.Caption.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                color = FlykColors.Brass,
                textAlign = TextAlign.Center,
            )
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(ButtonShape)
                    .background(FlykColors.Sapphire.copy(alpha = if (enabled || isChanging) 1f else 0.5f))
                    .clickable(enabled = enabled, role = Role.Button, onClick = onSelect)
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isChanging) CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Canvas, strokeWidth = 2.dp)
                Text(
                    if (isCurrent) "Resume Plan" else label,
                    style = FlykType.Caption.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                    color = FlykColors.Canvas,
                )
            }
        }
    }
}

/** iOS's inline banner for a refused change, with a close button. */
@Composable
private fun ActionErrorBanner(message: String, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(FlykColors.DangerRed.copy(alpha = 0.08f))
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Error, contentDescription = null, tint = FlykColors.DangerRed, modifier = Modifier.size(18.dp))
        Text(message, Modifier.weight(1f), style = FlykType.Caption, color = FlykColors.DangerRed)
        IconButton(onClick = onDismiss) {
            Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = FlykColors.DangerRed.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun MembershipLoadError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = FlykColors.Ember, modifier = Modifier.size(40.dp))
        Text("Failed to load membership", style = FlykType.Headline, color = FlykColors.Ink)
        Text(message, style = FlykType.Caption, color = FlykColors.InkMuted, textAlign = TextAlign.Center)
        Text(
            "Retry",
            Modifier
                .clip(ButtonShape)
                .border(1.dp, FlykColors.Brass, ButtonShape)
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            style = FlykType.Caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
            color = FlykColors.Brass,
        )
    }
}

private fun Modifier.shadowed(shape: Shape, radius: Dp, alpha: Float) =
    dropShadow(shape, Shadow(radius = radius, color = FlykColors.Ink.copy(alpha = alpha), offset = DpOffset(0.dp, radius / 2)))

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400, heightDp = 1400)
@Composable
private fun MembershipPreview() {
    FlykPicksTheme {
        MembershipContent(
            membership = MembershipDTO("premium", 9.99, "2026-11-15", isCanceled = false),
            changingTo = MembershipTier.VIP,
            isCanceling = false,
            actionError = "That tier isn't available right now.",
            onChangePlan = {}, onCancel = {}, onDismissError = {},
        )
    }
}
