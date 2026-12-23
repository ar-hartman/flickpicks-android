package com.flykpicks.android.ui.screens.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.profile.PublicNameSource
import com.flykpicks.android.model.profile.UserProfileDTO
import com.flykpicks.android.ui.components.GroupedSectionHeader
import com.flykpicks.android.ui.components.GroupedSheet
import com.flykpicks.android.ui.components.PickerRow
import com.flykpicks.android.ui.components.SheetErrorCard
import com.flykpicks.android.ui.components.SheetTopBar
import com.flykpicks.android.ui.components.sheetCard
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/**
 * Names and which one others see (iOS `EditProfileSheet`). The ViewModel holds [state], so a save
 * in flight survives rotation; the sheet can't be dismissed until it answers. iOS edits the first
 * name and display name only; the last name is here too (plan D35).
 */
@Composable
fun EditProfileSheet(
    state: EditProfileState,
    onFirstNameChange: (String) -> Unit,
    onLastNameChange: (String) -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onPublicNameSourceChange: (PublicNameSource) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    GroupedSheet(isBusy = state.isSaving, onDismiss = onCancel) {
        EditProfileContent(state, onFirstNameChange, onLastNameChange, onDisplayNameChange, onPublicNameSourceChange, onSave, onCancel)
    }
}

@Composable
internal fun EditProfileContent(
    state: EditProfileState,
    onFirstNameChange: (String) -> Unit,
    onLastNameChange: (String) -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onPublicNameSourceChange: (PublicNameSource) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val editable = !state.isSaving

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SheetTopBar("Edit Profile", onCancel, enabled = editable) {
            TextButton(onClick = onSave, enabled = state.canSave) {
                if (state.isSaving) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
                } else {
                    Text(
                        "Save",
                        style = FlykType.Body.copy(fontWeight = FontWeight.SemiBold),
                        color = FlykColors.Brass.copy(alpha = if (state.canSave) 1f else 0.4f),
                    )
                }
            }
        }

        GroupedSectionHeader("Name")
        Column(Modifier.fillMaxWidth().sheetCard()) {
            FormFieldRow(
                label = "First Name",
                value = state.firstName,
                onValueChange = onFirstNameChange,
                enabled = editable,
                contentType = ContentType.PersonFirstName,
                capitalization = KeyboardCapitalization.Words,
                isError = state.firstNameError != null,
            )
            FormDivider()
            FormFieldRow(
                label = "Last Name",
                value = state.lastName,
                onValueChange = onLastNameChange,
                enabled = editable,
                contentType = ContentType.PersonLastName,
                capitalization = KeyboardCapitalization.Words,
                isError = state.lastNameError != null,
            )
            FormDivider()
            FormFieldRow(
                label = "Display Name",
                value = state.displayName,
                onValueChange = onDisplayNameChange,
                enabled = editable,
                contentType = null,
                capitalization = KeyboardCapitalization.None,
                isError = state.displayNameError != null,
                imeAction = ImeAction.Done,
                onDone = { focusManager.clearFocus() },
            )
        }
        listOfNotNull(state.firstNameError, state.lastNameError, state.displayNameError).forEach {
            Text(it, Modifier.padding(horizontal = 16.dp), style = FlykType.Footnote, color = FlykColors.DangerRed)
        }

        GroupedSectionHeader("Public Name", Modifier.padding(top = 16.dp))
        Box(Modifier.fillMaxWidth().sheetCard().padding(horizontal = 16.dp, vertical = 6.dp)) {
            PickerRow(
                "Shown to others",
                state.publicNameSource,
                PublicNameSource.entries,
                { it.label },
                onPublicNameSourceChange,
                enabled = editable,
            )
        }

        state.errorMessage?.let {
            Spacer(Modifier.size(8.dp))
            SheetErrorCard(it)
        }
    }
}

/** A label and a borderless field on one line, as in an iOS settings form. */
@Composable
private fun FormFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    contentType: ContentType?,
    capitalization: KeyboardCapitalization,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(116.dp), style = FlykType.Body, color = FlykColors.Ink)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    this.contentDescription = label
                    if (contentType != null) this.contentType = contentType
                },
            enabled = enabled,
            singleLine = true,
            textStyle = FlykType.Body.copy(color = if (isError) FlykColors.DangerRed else FlykColors.Ink.copy(alpha = if (enabled) 1f else 0.5f)),
            keyboardOptions = KeyboardOptions(capitalization = capitalization, autoCorrectEnabled = false, imeAction = imeAction),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            cursorBrush = SolidColor(FlykColors.Brass),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(label, style = FlykType.Body, color = FormPlaceholderText)
                    field()
                }
            },
        )
    }
}

@Composable
private fun FormDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = FlykColors.GroupedSeparator)
}

// iOS placeholderText, light mode.
private val FormPlaceholderText = Color(0x4D3C3C43)

@Preview(showBackground = true, backgroundColor = 0xFFF2F2F7)
@Composable
private fun EditProfilePreview() {
    FlykPicksTheme {
        EditProfileContent(
            state = EditProfileState(
                original = UserProfileDTO(
                    userId = "user-1", firstName = "Ada", lastName = "Lovelace", displayName = "ada",
                    email = "ada@example.com", avatarUrl = null, roles = listOf("USER"), createdAt = "2026-01-02T03:04:05Z",
                    publicNameSource = PublicNameSource.FIRST_NAME,
                ),
                displayName = "countess",
                displayNameError = "That display name is already taken.",
            ),
            onFirstNameChange = {}, onLastNameChange = {}, onDisplayNameChange = {}, onPublicNameSourceChange = {},
            onSave = {}, onCancel = {},
        )
    }
}
