package com.flykpicks.android.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.ui.screens.search.caseText
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/**
 * The words of a removal (LIB-14, DEC-39), the same as iOS's (CLI-34, agreed with the iOS
 * session 2026-12-26). A removal keeps the copy as previously owned, so the dialog asks why, and
 * picking an answer is the confirmation.
 */
object RemoveCopyText {
    /** After any message the alert had before CLI-63. */
    const val WHY = "Why is it leaving? It moves to Previously Owned, where you can restore it."

    /** The skip: EP-040 without a `reason`. */
    const val WITHOUT_REASON = "Remove Without a Reason"

    const val MOVED = "Moved to Previously Owned"

    /** After "Added by Mistake", which EP-040b never lists. */
    const val REMOVED = "Removed from library"

    /** A removal or change answered `409 copy_no_longer_owned`. */
    const val GONE_ELSEWHERE = "This copy was removed on another device."

    /** The title has other copies, which stay. */
    fun title(otherCopies: Int): String = if (otherCopies > 0) "Remove this copy?" else "Remove this item from your library?"

    /** [first] is the alert's message from before CLI-63, if it had one. */
    fun message(first: String?): String = listOfNotNull(first, WHY).joinToString(" ")

    /** The edit sheet's message: as iOS's sheet says it, with [WHY] after. */
    fun sheetMessage(otherCopies: Int): String = message(
        when {
            otherCopies <= 0 -> null
            otherCopies == 1 -> "Your other copy stays in your library."
            else -> "Your other $otherCopies copies stay in your library."
        },
    )

    /** The library row's message for [copy], beside [copies], every copy of its title held. */
    fun rowMessage(copy: LibraryItemImpl, copies: List<LibraryItemImpl>): String = message(
        if (copies.count { it.id != copy.id } > 0) {
            "The ${copyName(copy, copies)} copy of ${copy.title} will be removed. Your other copies stay."
        } else {
            "${copy.title} will be removed."
        },
    )

    /** The toast once the server has the removal. */
    fun toast(reason: NoLongerOwnedReason?): String = if (reason == NoLongerOwnedReason.ADDED_BY_MISTAKE) REMOVED else MOVED
}

/**
 * What to call [copy] beside its title's other [copies] (iOS `LibraryTitle.name(of:)`): its case,
 * with what's missing from it ("4K UHD + DVD, DVD missing"), then its condition when another copy
 * has the same, then a number when that copy has the same condition too.
 */
fun copyName(copy: LibraryItemImpl, copies: List<LibraryItemImpl>): String {
    fun base(item: LibraryItemImpl) = item.caseText + item.missingLine?.let { ", $it" }.orEmpty()
    val sameCase = copies.filter { base(it) == base(copy) }
    if (sameCase.size <= 1) return base(copy)
    val condition = if (copy.condition == ItemCondition.UNKNOWN) "condition not sure" else copy.condition.displayName
    val name = "${base(copy)}, $condition"
    val sameCondition = sameCase.filter { it.condition == copy.condition }
    val index = sameCondition.indexOfFirst { it.id == copy.id }
    return if (sameCondition.size <= 1 || index < 0) name else "$name (${index + 1})"
}

/**
 * "Why is it leaving?": one button per [NoLongerOwnedReason], then [RemoveCopyText.WITHOUT_REASON]
 * and Cancel, in iOS's order. [onRemove] gets the reason, or null for the skip.
 */
@Composable
fun RemoveCopyDialog(
    title: String,
    message: String,
    onRemove: (NoLongerOwnedReason?) -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(message, modifier = Modifier.padding(bottom = 8.dp))
                NoLongerOwnedReason.entries.forEach { reason ->
                    ChoiceRow(reason.buttonLabel) { onRemove(reason) }
                }
                HorizontalDivider(color = FlykColors.GroupedSeparator.copy(alpha = 0.2f))
                ChoiceRow(RemoveCopyText.WITHOUT_REASON) { onRemove(null) }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun ChoiceRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        style = FlykType.Body.copy(fontWeight = FontWeight.Medium),
        color = FlykColors.Brass,
    )
}

@Preview
@Composable
private fun RemoveCopyDialogPreview() {
    FlykPicksTheme {
        RemoveCopyDialog(RemoveCopyText.title(1), RemoveCopyText.sheetMessage(1), onRemove = {}, onCancel = {})
    }
}
