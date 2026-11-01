package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.model.profile.AddressDTO
import com.flykpicks.android.store.AddressesState
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.GroupedPage
import com.flykpicks.android.ui.components.GroupedRow
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.PickerRow
import com.flykpicks.android.ui.components.RowActionsMenu
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

// MARK: List

/** Saved addresses (blueprint §10.14, iOS `AddressListView`). [onOpen] takes the id to edit, or null for a new one. */
@Composable
fun AddressListScreen(viewModel: AddressListViewModel, onOpen: (String?) -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    GroupedPage("Addresses", onBack) {
        AddressListContent(
            state = state,
            onRetry = { viewModel.load() },
            onAdd = { onOpen(null) },
            onEdit = { address -> address.id?.let(onOpen) },
            onSetDefault = { viewModel.setDefault(it) },
            onRemove = viewModel::askToRemove,
        )
    }

    viewModel.confirmingRemoval?.let { address ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRemoval,
            title = { Text("Remove this address?") },
            text = { Text("${address.fullName}, ${address.line1} will be removed.") },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmRemoval() }) { Text("Remove", color = FlykColors.DangerRed) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelRemoval) { Text("Cancel") } },
        )
    }
    viewModel.actionError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissError,
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissError) { Text("OK") } },
        )
    }
}

@Composable
internal fun AddressListContent(
    state: AddressesState,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (AddressDTO) -> Unit,
    onSetDefault: (AddressDTO) -> Unit,
    onRemove: (AddressDTO) -> Unit,
) {
    when {
        state.errorMessage != null -> LoadErrorNotice(state.errorMessage, onRetry)
        !state.hasLoaded && state.addresses.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = FlykColors.Brass, strokeWidth = 2.5.dp)
        }
        else -> {
            GroupedCard {
                GroupedRow(
                    "Add Address",
                    icon = Icons.Filled.AddCircle,
                    tint = FlykColors.Brass,
                    onClick = onAdd,
                    chevron = false,
                )
            }
            GroupedSectionHeader("Saved Addresses", Modifier.padding(top = 20.dp))
            GroupedCard {
                if (state.addresses.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Home, contentDescription = null, tint = FlykColors.InkMuted, modifier = Modifier.size(28.dp))
                        Text("No saved addresses", style = FlykType.Subheadline, color = FlykColors.InkMuted)
                    }
                } else {
                    state.addresses.forEachIndexed { index, address ->
                        if (index > 0) GroupedDivider(Modifier.padding(start = 16.dp))
                        AddressRow(address, onEdit, onSetDefault, onRemove)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddressRow(
    address: AddressDTO,
    onEdit: (AddressDTO) -> Unit,
    onSetDefault: (AddressDTO) -> Unit,
    onRemove: (AddressDTO) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Edit") { onEdit(address) }
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(address.fullName, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
            Text(
                address.formattedOneLine,
                style = FlykType.Caption,
                color = FlykColors.InkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (address.isDefault) StatusBadge("Default", FlykColors.Brass)
        RowActionsMenu(
            contentDescription = "Actions for ${address.fullName}, ${address.line1}",
            actions = buildList {
                if (!address.isDefault) add("Set as Default" to { onSetDefault(address) })
                add("Remove" to { onRemove(address) })
            },
        )
    }
}

// MARK: Form

/** A new address or an edit (blueprint §10.15, iOS `AddressFormView`). Closes once saved. */
@Composable
fun AddressFormScreen(viewModel: AddressFormViewModel, onBack: () -> Unit) {
    LaunchedEffect(viewModel.isSaved) {
        if (viewModel.isSaved) onBack()
    }
    GroupedPage(if (viewModel.isEditing) "Edit Address" else "New Address", onBack) {
        when {
            viewModel.loadError != null -> LoadErrorNotice(checkNotNull(viewModel.loadError), onRetry = { viewModel.retry() })
            viewModel.isLoading -> Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = FlykColors.Brass, strokeWidth = 2.5.dp)
            }
            else -> AddressFormContent(viewModel)
        }
    }
}

@Composable
private fun AddressFormContent(viewModel: AddressFormViewModel) {
    val editable = !viewModel.isSaving

    GroupedSectionHeader("Contact")
    GroupedCard {
        AddressField(viewModel.fullName, { viewModel.fullName = it }, "Full Name", ContentType.PersonFullName, editable)
    }

    GroupedSectionHeader("Street Address", Modifier.padding(top = 20.dp))
    GroupedCard {
        AddressField(viewModel.line1, { viewModel.line1 = it }, "Address Line 1", ContentType.AddressStreet, editable)
        GroupedDivider(Modifier.padding(start = 16.dp))
        AddressField(viewModel.line2, { viewModel.line2 = it }, "Address Line 2 (optional)", ContentType.AddressAuxiliaryDetails, editable)
    }

    GroupedSectionHeader("Location", Modifier.padding(top = 20.dp))
    GroupedCard {
        AddressField(viewModel.city, { viewModel.city = it }, "City", ContentType.AddressLocality, editable)
        GroupedDivider(Modifier.padding(start = 16.dp))
        AddressField(viewModel.state, { viewModel.state = it }, "State / Province", ContentType.AddressRegion, editable)
        GroupedDivider(Modifier.padding(start = 16.dp))
        AddressField(
            viewModel.postalCode,
            { viewModel.postalCode = it },
            "Postal Code",
            ContentType.PostalCode,
            editable,
            capitalization = KeyboardCapitalization.Characters,
            imeAction = ImeAction.Done,
        )
        GroupedDivider(Modifier.padding(start = 16.dp))
        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            val countries = viewModel.countries
            PickerRow(
                label = "Country",
                selected = viewModel.country,
                options = countries.map { it.first },
                name = { code -> countries.firstOrNull { it.first == code }?.second ?: code },
                onSelect = { viewModel.country = it },
                enabled = editable,
            )
        }
    }

    viewModel.errorMessage?.let {
        Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), style = FlykType.Caption, color = FlykColors.DangerRed)
    }

    GroupedCard(Modifier.padding(top = 20.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = viewModel.canSave, role = Role.Button) { viewModel.save() },
            contentAlignment = Alignment.Center,
        ) {
            if (viewModel.isSaving) {
                CircularProgressIndicator(Modifier.size(18.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            } else {
                Text(
                    if (viewModel.isEditing) "Update Address" else "Save Address",
                    style = FlykType.Subheadline.copy(fontWeight = FontWeight.Bold),
                    color = if (viewModel.canSave) FlykColors.Brass else FlykColors.InkMuted,
                )
            }
        }
    }
}

/** A borderless field filling a grouped card's row, its placeholder the label (iOS `TextField` in a `Form`). */
@Composable
private fun AddressField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    contentType: ContentType,
    enabled: Boolean,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
    imeAction: ImeAction = ImeAction.Next,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp)
            .semantics {
                this.contentDescription = placeholder
                this.contentType = contentType
            },
        enabled = enabled,
        singleLine = true,
        textStyle = FlykType.Body.copy(color = FlykColors.Ink.copy(alpha = if (enabled) 1f else 0.5f)),
        keyboardOptions = KeyboardOptions(capitalization = capitalization, autoCorrectEnabled = false, imeAction = imeAction),
        cursorBrush = SolidColor(FlykColors.Brass),
        decorationBox = { field ->
            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = FlykType.Body, color = PlaceholderText)
                field()
            }
        },
    )
}

// iOS placeholderText, light mode.
private val PlaceholderText = Color(0x4D3C3C43)

@Preview(showBackground = true, backgroundColor = 0xFFFAF7F0, widthDp = 400)
@Composable
private fun AddressListPreview() {
    FlykPicksTheme {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            AddressListContent(
                state = AddressesState(
                    addresses = listOf(
                        AddressDTO("a1", "Ada Lovelace", "12 St James's Square", null, "London", "LDN", "SW1Y 4JH", "GB", isDefault = true),
                        AddressDTO("a2", "Ada Lovelace", "1 Main St", "Apt 4", "Springfield", "IL", "62701", "US", isDefault = false),
                    ),
                    hasLoaded = true,
                ),
                onRetry = {}, onAdd = {}, onEdit = {}, onSetDefault = {}, onRemove = {},
            )
        }
    }
}
