package com.flykpicks.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.util.PaginatedListState

// iOS's segmented control track (tertiarySystemFill, light mode).
private val SegmentTrack = Color(0x1F767680)
private val SegmentTrackShape = RoundedCornerShape(9.dp)
private val SegmentShape = RoundedCornerShape(7.dp)

/** iOS's segmented control: equal segments on a gray track, the selected one raised in white. */
@Composable
fun <T> SegmentedPicker(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(SegmentTrackShape)
            .background(SegmentTrack)
            .padding(2.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(32.dp)
                    .then(
                        if (isSelected) {
                            Modifier
                                .dropShadow(SegmentShape, Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.12f), offset = DpOffset(0.dp, 2.dp)))
                                .clip(SegmentShape)
                                .background(Color.White)
                        } else {
                            Modifier.clip(SegmentShape)
                        },
                    )
                    .selectable(selected = isSelected, role = Role.Tab) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = FlykType.Footnote.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                    color = FlykColors.Ink,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * A scrolling row of filter chips, one selected: brass when selected. For filters with too many
 * options for a segmented control.
 */
@Composable
fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Text(
                label(option),
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) FlykColors.Brass else FlykColors.Ink.copy(alpha = 0.06f))
                    .selectable(selected = isSelected, role = Role.Tab) { onSelect(option) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                style = FlykType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                color = if (isSelected) Color.White else FlykColors.Ink,
                maxLines = 1,
            )
        }
    }
}

/**
 * The end of a lazy paged list: a spinner that loads the next page as it comes into view, or why
 * the last attempt failed with Try Again. Nothing once every page has loaded.
 */
@Composable
fun LoadMoreFooter(state: PaginatedListState<*>, onLoadMore: () -> Unit, modifier: Modifier = Modifier) {
    when {
        state.loadMoreError != null -> Column(
            modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(state.loadMoreError, style = FlykType.Footnote, color = FlykColors.InkMuted, textAlign = TextAlign.Center)
            Text(
                "Try Again",
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClick = onLoadMore)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = FlykColors.Brass,
            )
        }
        state.hasMore || state.isLoadingMore -> {
            Box(modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
            }
            // Again for each page while the footer stays in view, so a short page fills the screen.
            LaunchedEffect(state.page) { onLoadMore() }
        }
    }
}
