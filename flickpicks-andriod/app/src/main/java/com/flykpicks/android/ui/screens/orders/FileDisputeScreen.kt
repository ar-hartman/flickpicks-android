package com.flykpicks.android.ui.screens.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flykpicks.android.model.enums.DisputeReason
import com.flykpicks.android.model.enums.ResolutionType
import com.flykpicks.android.ui.components.CenteredSpinner
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.DateFormatting

/**
 * File a Dispute (iOS `FileDisputeView`): order, reason, description, desired resolution, Submit.
 * [onFiled] takes the new dispute's id, once the server has it.
 */
@Composable
fun FileDisputeScreen(viewModel: FileDisputeViewModel, onFiled: (String) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(viewModel.filedDisputeId) {
        viewModel.filedDisputeId?.let(onFiled)
    }
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar("File a Dispute", onBack)
        val picking = viewModel.eligibleOrders.state
        val ordersError = if (viewModel.fixedOrderId != null) {
            viewModel.fixedOrderError.takeIf { viewModel.fixedOrder == null }
        } else {
            picking.error.takeIf { picking.items.isEmpty() }
        }
        when {
            viewModel.isLoadingFixedOrder || (viewModel.fixedOrderId == null && !picking.hasLoaded && picking.isLoading) -> CenteredSpinner()
            ordersError != null -> LoadErrorNotice(ordersError, onRetry = { viewModel.retry() })
            else -> FileDisputeForm(viewModel)
        }
    }
}

@Composable
private fun FileDisputeForm(viewModel: FileDisputeViewModel) {
    val editable = !viewModel.isSubmitting
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Step(1, if (viewModel.fixedOrderId != null) "Order" else "Select Order") { OrderStep(viewModel) }
        Step(2, "Reason") {
            MenuCard(viewModel.reason, DisputeReason.entries, DisputeReason::displayName, { viewModel.reason = it }, editable, "Change reason")
        }
        Step(3, "Description") { DescriptionStep(viewModel, editable) }
        Step(4, "Desired Resolution") {
            MenuCard(viewModel.resolution, ResolutionType.entries, ResolutionType::displayName, { viewModel.resolution = it }, editable, "Change resolution")
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            viewModel.submitError?.let { Text(it, style = FlykType.Caption, color = FlykColors.DangerRed) }
            SubmitButton(isSubmitting = viewModel.isSubmitting, enabled = viewModel.canSubmit, onClick = { viewModel.submit() })
        }
    }
}

/** A numbered step: the number in a brass circle beside the step's title, then its content. */
@Composable
private fun Step(number: Int, title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(FlykColors.Brass.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Text("$number", style = FlykType.Caption.copy(fontWeight = FontWeight.Bold), color = FlykColors.Brass)
            }
            CapsHeader(title)
        }
        content()
    }
}

@Composable
private fun OrderStep(viewModel: FileDisputeViewModel) {
    val fixed = viewModel.fixedOrder
    if (fixed != null) {
        Column(Modifier.fillMaxWidth().plainCard()) {
            OrderChoice(fixed.displayTitle, fixed.orderDate, selected = true, onClick = null)
        }
        return
    }
    val state = viewModel.eligibleOrders.state
    if (state.items.isEmpty()) {
        Text(
            "No eligible orders found. Only delivered orders can be disputed.",
            Modifier.fillMaxWidth().plainCard().padding(14.dp),
            style = FlykType.Subheadline,
            color = FlykColors.InkMuted,
        )
        return
    }
    Column(Modifier.fillMaxWidth().plainCard().selectableGroup()) {
        state.items.forEachIndexed { index, order ->
            if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = FlykColors.Ink.copy(alpha = 0.06f))
            OrderChoice(
                order.displayTitle,
                order.orderDate,
                selected = viewModel.selectedOrderId == order.id,
                onClick = { viewModel.selectOrder(order.id) }.takeIf { !viewModel.isSubmitting },
            )
        }
        // A list inside the form, so more pages come on request rather than on scroll.
        when {
            state.isLoadingMore -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            }
            state.hasMore -> {
                HorizontalDivider(thickness = 0.5.dp, color = FlykColors.Ink.copy(alpha = 0.06f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { viewModel.loadMoreOrders() }
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    state.loadMoreError?.let { Text(it, style = FlykType.Caption, color = FlykColors.InkMuted) }
                    Text(
                        if (state.loadMoreError != null) "Try Again" else "Show More Orders",
                        style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.Brass,
                    )
                }
            }
        }
    }
}

/** An order to pick: a radio mark, its title and date. [onClick] null for the fixed order. */
@Composable
private fun OrderChoice(title: String, orderDate: String?, selected: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick) else Modifier)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
            contentDescription = null,
            tint = if (selected) FlykColors.Brass else FlykColors.InkMuted,
            modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium),
                color = FlykColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(DateFormatting.displayDate(orderDate), style = FlykType.Caption, color = FlykColors.InkMuted)
        }
    }
}

/** The current choice on a card; tapping it opens a menu of [options] (iOS `Picker(.menu)`). */
@Composable
private fun <T> MenuCard(
    selected: T,
    options: List<T>,
    name: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    clickLabel: String,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .plainCard()
                .clickable(enabled = enabled, onClickLabel = clickLabel, role = Role.DropdownList) { open = true }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name(selected), Modifier.weight(1f), style = FlykType.Body, color = FlykColors.Ink.copy(alpha = if (enabled) 1f else 0.5f))
            Icon(Icons.Filled.UnfoldMore, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun DescriptionStep(viewModel: FileDisputeViewModel, editable: Boolean) {
    val text = viewModel.description
    val valid = viewModel.isDescriptionValid
    val shape = RoundedCornerShape(14.dp)
    val border = when {
        text.isEmpty() -> FlykColors.Ink.copy(alpha = 0.08f)
        valid -> FlykColors.Jade.copy(alpha = 0.4f)
        else -> FlykColors.Ember.copy(alpha = 0.4f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicTextField(
            value = text,
            onValueChange = { viewModel.description = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .clip(shape)
                .background(FlykColors.Surface)
                .border(1.dp, border, shape)
                .padding(12.dp)
                .semantics { contentDescription = "Description" },
            enabled = editable,
            textStyle = FlykType.Body.copy(color = FlykColors.Ink.copy(alpha = if (editable) 1f else 0.5f)),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(FlykColors.Brass),
            decorationBox = { field ->
                Box {
                    if (text.isEmpty()) Text("What went wrong?", style = FlykType.Body, color = PlaceholderText)
                    field()
                }
            },
        )
        Row {
            if (text.isNotEmpty() && !valid) {
                Text("Minimum ${FileDisputeViewModel.MIN_DESCRIPTION_LENGTH} characters required", style = FlykType.Caption, color = FlykColors.Ember)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${viewModel.descriptionLength} / ${FileDisputeViewModel.MIN_DESCRIPTION_LENGTH} min",
                style = FlykType.Caption,
                color = if (valid) FlykColors.InkMuted else FlykColors.Ember,
            )
        }
    }
}

/** iOS's prominent button: brass fill, white label; a spinner and "Submitting..." while it runs. */
@Composable
private fun SubmitButton(isSubmitting: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled || isSubmitting) FlykColors.Brass else FlykColors.Ink.copy(alpha = 0.12f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSubmitting) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
        Text(
            if (isSubmitting) "Submitting..." else "Submit Dispute",
            style = FlykType.Callout.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            color = if (enabled || isSubmitting) Color.White else FlykColors.InkMuted,
        )
    }
}

// iOS placeholderText, light mode.
private val PlaceholderText = Color(0x4D3C3C43)
