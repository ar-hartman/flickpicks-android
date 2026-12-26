package com.flykpicks.android.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.model.LibraryItemImpl
import com.flykpicks.android.model.PreviouslyOwnedCopy
import com.flykpicks.android.model.PreviouslyOwnedTitle
import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.enums.MediaType
import com.flykpicks.android.model.enums.NoLongerOwnedReason
import com.flykpicks.android.ui.components.AsyncPosterImage
import com.flykpicks.android.ui.components.EmptyNotice
import com.flykpicks.android.ui.components.GroupedCard
import com.flykpicks.android.ui.components.GroupedDivider
import com.flykpicks.android.ui.components.LoadErrorNotice
import com.flykpicks.android.ui.components.TopBandDefaults
import com.flykpicks.android.ui.components.TopBandWithBack
import com.flykpicks.android.ui.screens.search.caseText
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.SerifFamily

/** The copies the user removed, each with Restore (CLI-63; iOS CLI-34 (2)). */
@Composable
fun PreviouslyOwnedScreen(viewModel: PreviouslyOwnedViewModel, onBack: () -> Unit) {
    PreviouslyOwnedContent(
        titles = viewModel.titles,
        hasLoaded = viewModel.hasLoaded,
        loadError = viewModel.loadError,
        hasMore = viewModel.hasMore,
        moreFailed = viewModel.moreFailed,
        restoring = viewModel.restoring,
        onBack = onBack,
        onRetry = { viewModel.load() },
        onLoadMore = { viewModel.loadMore() },
        onRestore = { viewModel.restore(it) },
    )

    viewModel.restoreError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRestoreError,
            title = { Text("Couldn't restore") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::dismissRestoreError) { Text("OK") } },
        )
    }
}

@Composable
internal fun PreviouslyOwnedContent(
    titles: List<PreviouslyOwnedTitle>,
    hasLoaded: Boolean,
    loadError: String?,
    hasMore: Boolean,
    moreFailed: Boolean,
    restoring: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRestore: (PreviouslyOwnedCopy) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(FlykColors.GroupedBackground)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = TopBandDefaults.ContentTopPadding + 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "heading") {
                Text(
                    PreviouslyOwnedText.TITLE,
                    modifier = Modifier.semantics { heading() },
                    style = FlykType.LargeTitle.copy(fontFamily = SerifFamily, fontWeight = FontWeight.Bold),
                    color = FlykColors.Ink,
                )
            }
            when {
                titles.isNotEmpty() -> {
                    items(titles, key = { it.titleId }) { title -> TitleCard(title, restoring, onRestore) }
                    if (hasMore) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                if (moreFailed) {
                                    TextButton(onClick = onLoadMore) { Text("Try Again", color = FlykColors.Brass) }
                                } else {
                                    // Shown when the list's end scrolls into view: the next page.
                                    LaunchedEffect(titles.size) { onLoadMore() }
                                    CircularProgressIndicator(Modifier.size(22.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
                loadError != null -> item(key = "error") { LoadErrorNotice(loadError, onRetry) }
                hasLoaded -> item(key = "empty") {
                    EmptyNotice(Icons.Outlined.History, PreviouslyOwnedText.EMPTY_HEADING, PreviouslyOwnedText.EMPTY_BODY)
                }
                else -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = FlykColors.InkMuted, strokeWidth = 2.5.dp)
                    }
                }
            }
        }
        TopBandWithBack(onBack)
    }
}

@Composable
private fun TitleCard(title: PreviouslyOwnedTitle, restoring: Set<String>, onRestore: (PreviouslyOwnedCopy) -> Unit) {
    GroupedCard(cornerRadius = 10.dp) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumb = RoundedCornerShape(8.dp)
            AsyncPosterImage(
                posterUrl = title.posterUrl,
                modifier = Modifier.size(width = 44.dp, height = 66.dp).clip(thumb).border(1.dp, FlykColors.Ink.copy(alpha = 0.12f), thumb),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title.title,
                    style = FlykType.Headline.copy(fontFamily = SerifFamily, fontWeight = FontWeight.Bold),
                    color = FlykColors.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // The year is 0 when the server had no release date.
                title.year.takeIf { it > 0 }?.let {
                    Text(it.toString(), style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.5f))
                }
            }
        }
        title.copies.forEach { copy ->
            GroupedDivider(Modifier.padding(start = 14.dp))
            CopyRow(copy, isRestoring = copy.item.id in restoring, onRestore = { onRestore(copy) })
        }
    }
}

@Composable
private fun CopyRow(copy: PreviouslyOwnedCopy, isRestoring: Boolean, onRestore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(copy.item.caseText, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Ink)
            copy.item.missingLine?.let { MissingLine(it) }
            Text(copy.item.condition.shownAlone, style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.55f))
            Text(PreviouslyOwnedText.leftLine(copy), style = FlykType.Caption, color = FlykColors.Ink.copy(alpha = 0.45f))
        }
        if (isRestoring) {
            CircularProgressIndicator(Modifier.size(16.dp), color = FlykColors.Brass, strokeWidth = 2.dp)
        } else {
            PillButton(PreviouslyOwnedText.RESTORE, onRestore)
        }
    }
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun PreviouslyOwnedPreview() {
    val item = LibraryItemImpl(
        id = "u1", titleId = "t1", title = "Heat", mediaType = MediaType.FILM, year = 1995, genre = "Crime",
        posterUrl = null, season = null, ownedSeasons = null, format = MediaFormat.UHD_4K, condition = ItemCondition.GOOD,
        appraisalValue = 0.0, appraisalSource = "DEFAULT", dateAdded = null, overview = "",
        alsoIncludes = listOf(MediaFormat.BLURAY, MediaFormat.DIGITAL), missingFormats = listOf(MediaFormat.DIGITAL),
    )
    FlykPicksTheme {
        PreviouslyOwnedContent(
            titles = listOf(
                PreviouslyOwnedTitle(
                    "t1",
                    listOf(
                        PreviouslyOwnedCopy(item, "2026-12-03T10:00:00Z", NoLongerOwnedReason.SOLD),
                        PreviouslyOwnedCopy(item.copy(id = "u2", format = MediaFormat.DVD, alsoIncludes = emptyList(), missingFormats = emptyList()), "2026-11-20T10:00:00Z", null),
                    ),
                ),
            ),
            hasLoaded = true, loadError = null, hasMore = false, moreFailed = false, restoring = emptySet(),
            onBack = {}, onRetry = {}, onLoadMore = {}, onRestore = {},
        )
    }
}
