package com.flykpicks.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.BarcodeDisputeDTO
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykType

// The user's own report of a barcode's release (DEC-32, CLI-60), where a release's details show:
// the scan result and a scanned copy's edit sheet. Wording agreed with iOS (CLI-31).

/**
 * Under a release's details: "Something wrong with these details?", or, once the user has
 * reported them, the report as under review with a way to change it.
 */
@Composable
fun DisputeSection(report: BarcodeDisputeDTO?, isPreparing: Boolean, onDispute: () -> Unit, modifier: Modifier = Modifier) {
    if (report == null) {
        DisputeLink("Something wrong with these details?", isPreparing, onDispute, modifier)
    } else {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DisputeReviewNote(report)
            DisputeLink("Change Your Report", isPreparing, onDispute)
        }
    }
}

/** "Under review: …" and what the report changed. */
@Composable
fun DisputeReviewNote(report: BarcodeDisputeDTO, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Schedule, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Under review: you reported a problem with these details.",
                style = FlykType.Footnote.copy(fontWeight = FontWeight.Medium),
                color = FlykColors.Ink.copy(alpha = 0.75f),
            )
            disputedFieldsLine(report.fields)?.let {
                Text(it, style = FlykType.Footnote, color = FlykColors.InkMuted)
            }
        }
    }
}

@Composable
private fun DisputeLink(label: String, isPreparing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, enabled = !isPreparing, modifier = modifier) {
        if (isPreparing) {
            CircularProgressIndicator(Modifier.size(14.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            label,
            style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
            color = FlykColors.Brass,
            textAlign = TextAlign.Center,
        )
    }
}

/** A report's `fields`, named as the form names them, in the server's order; unknown names skipped. */
fun disputedFieldNames(fields: List<String>): List<String> =
    DISPUTED_FIELD_NAMES.filterKeys { it in fields }.values.toList()

/** "You changed: Title, Format.", or null when no field is one the app knows. */
fun disputedFieldsLine(fields: List<String>): String? =
    disputedFieldNames(fields).takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "You changed: ", postfix = ".")

// `ReleaseField`, in its order.
private val DISPUTED_FIELD_NAMES = linkedMapOf(
    "TITLE" to "Title",
    "FORMAT" to "Format",
    "EDITION_NAME" to "Edition name",
    "EDITION_TAGS" to "Tags",
    "STUDIO_LABEL" to "Label",
    "REGION_CODE" to "Region",
    "DISC_COUNT" to "Discs",
    "SEASONS" to "Seasons",
    "OUT_OF_PRINT" to "Out of print",
)
