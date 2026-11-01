package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.profile.PaymentMethodDTO
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.GroupedPage
import com.flykpicks.android.ui.components.GroupedRow
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.RowActionsMenu
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult
import com.stripe.android.paymentsheet.rememberPaymentSheet
import java.util.Locale

/** The saved cards (blueprint §10.13, iOS `PaymentWalletView`), with Stripe's sheet for adding one (§15.1). */
@Composable
fun PaymentWalletScreen(viewModel: PaymentWalletViewModel, onBack: () -> Unit) {
    if (viewModel.canAddCards) StripeCardSetup(viewModel)

    GroupedPage("Payment Wallet", onBack) {
        PaymentWalletContent(
            methods = viewModel.methods,
            isLoading = viewModel.isLoading,
            loadError = viewModel.loadError,
            canAddCards = viewModel.canAddCards,
            isPreparingCard = viewModel.isPreparingCard,
            addCardError = viewModel.addCardError,
            onRetry = { viewModel.load() },
            onAddCard = { viewModel.addCard() },
            onSetDefault = { viewModel.setDefault(it) },
            onRemove = viewModel::askToRemove,
        )
    }

    viewModel.confirmingRemoval?.let { method ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRemoval,
            title = { Text("Remove this card?") },
            text = { Text("${method.brandName} •••• ${method.last4} will be removed from your wallet.") },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmRemoval() }) { Text("Remove", color = FlykColors.DangerRed) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelRemoval) { Text("Cancel") } },
        )
    }
    viewModel.failure?.let { failure ->
        AlertDialog(
            onDismissRequest = viewModel::dismissFailure,
            text = { Text(failure.message) },
            confirmButton = {
                if (failure.retryRemoving != null) {
                    TextButton(onClick = { viewModel.retryFailure() }) { Text("Retry") }
                } else {
                    TextButton(onClick = viewModel::dismissFailure) { Text("OK") }
                }
            },
            dismissButton = if (failure.retryRemoving != null) {
                { TextButton(onClick = viewModel::dismissFailure) { Text("Dismiss") } }
            } else {
                null
            },
        )
    }
}

/** Opens Stripe's sheet in setup mode for each setup intent the ViewModel creates. */
@Composable
private fun StripeCardSetup(viewModel: PaymentWalletViewModel) {
    val sheet = rememberPaymentSheet { result ->
        viewModel.onSetupFinished(
            when (result) {
                is PaymentSheetResult.Completed -> CardSetupOutcome.SAVED
                is PaymentSheetResult.Canceled -> CardSetupOutcome.CANCELED
                is PaymentSheetResult.Failed -> CardSetupOutcome.FAILED
            },
        )
    }
    val secret = viewModel.pendingSetup
    LaunchedEffect(secret) {
        if (secret == null) return@LaunchedEffect
        sheet.presentWithSetupIntent(secret, PaymentSheet.Configuration.Builder(MERCHANT_NAME).build())
        viewModel.onSetupPresented()
    }
}

private const val MERCHANT_NAME = "FlykPicks"

/** "Visa", "Mastercard", as iOS's `brand.capitalized`. */
internal val PaymentMethodDTO.brandName: String
    get() = brand.replaceFirstChar { it.titlecase(Locale.getDefault()) }

@Composable
internal fun PaymentWalletContent(
    methods: List<PaymentMethodDTO>,
    isLoading: Boolean,
    loadError: String?,
    canAddCards: Boolean,
    isPreparingCard: Boolean,
    addCardError: String?,
    onRetry: () -> Unit,
    onAddCard: () -> Unit,
    onSetDefault: (PaymentMethodDTO) -> Unit,
    onRemove: (PaymentMethodDTO) -> Unit,
) {
    when {
        loadError != null -> LoadErrorNotice(loadError, onRetry)
        isLoading && methods.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = FlykColors.Brass, strokeWidth = 2.5.dp)
        }
        else -> {
            GroupedCard {
                AddCardRow(enabled = canAddCards && !isPreparingCard, isPreparing = isPreparingCard, onClick = onAddCard)
                val note = addCardError ?: if (!canAddCards) "Adding cards isn't available in this build." else null
                if (note != null) {
                    Text(
                        note,
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        style = FlykType.Caption,
                        color = if (addCardError != null) FlykColors.DangerRed else FlykColors.InkMuted,
                    )
                }
            }

            GroupedSectionHeader("Saved Cards", Modifier.padding(top = 20.dp))
            GroupedCard {
                if (methods.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.CreditCard, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(28.dp))
                        Text("No saved payment methods", style = FlykType.Subheadline, color = FlykColors.InkMuted)
                    }
                } else {
                    methods.forEachIndexed { index, method ->
                        if (index > 0) GroupedDivider(Modifier.padding(start = 60.dp))
                        PaymentMethodRow(method, onSetDefault, onRemove)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCardRow(enabled: Boolean, isPreparing: Boolean, onClick: () -> Unit) {
    GroupedRow(
        title = "Add Card",
        icon = Icons.Filled.AddCircle,
        tint = FlykColors.Brass.copy(alpha = if (enabled || isPreparing) 1f else 0.4f),
        iconTint = FlykColors.Brass.copy(alpha = if (enabled || isPreparing) 1f else 0.4f),
        onClick = if (enabled) onClick else null,
        chevron = false,
    ) {
        if (isPreparing) CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
    }
}

@Composable
private fun PaymentMethodRow(method: PaymentMethodDTO, onSetDefault: (PaymentMethodDTO) -> Unit, onRemove: (PaymentMethodDTO) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CreditCard, contentDescription = null, tint = FlykColors.Ink, modifier = Modifier.size(32.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "${method.brandName}  •••• ${method.last4}",
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = FlykColors.Ink,
            )
            Text("Expires ${method.displayExpiry}", style = FlykType.Caption, color = FlykColors.InkMuted)
        }
        if (method.isDefault) StatusBadge("Default", FlykColors.Brass)
        RowActionsMenu(
            contentDescription = "Actions for ${method.brandName} ending ${method.last4}",
            actions = buildList {
                if (!method.isDefault) add("Set as Default" to { onSetDefault(method) })
                add("Remove" to { onRemove(method) })
            },
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400)
@Composable
private fun PaymentWalletPreview() {
    FlykPicksTheme {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            PaymentWalletContent(
                methods = listOf(
                    PaymentMethodDTO("pm_1", "visa", "4242", 4, 2028, isDefault = true),
                    PaymentMethodDTO("pm_2", "mastercard", "4444", 11, 2027, isDefault = false),
                ),
                isLoading = false, loadError = null, canAddCards = true, isPreparingCard = false,
                addCardError = "Payments temporarily unavailable — try again.",
                onRetry = {}, onAddCard = {}, onSetDefault = {}, onRemove = {},
            )
        }
    }
}
