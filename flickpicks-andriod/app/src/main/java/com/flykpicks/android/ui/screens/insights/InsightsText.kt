package com.flykpicks.android.ui.screens.insights

import com.flykpicks.android.model.enums.ItemCondition
import com.flykpicks.android.model.enums.MediaFormat
import com.flykpicks.android.model.profile.FranchiseProgress
import com.flykpicks.android.model.profile.InsightsPending
import com.flykpicks.android.model.profile.MissingTitle
import com.flykpicks.android.model.profile.ThemeTitle

/** How the insights screen names what EP-088 counts (CLI-38), the words iOS's `InsightsText` uses. */
object InsightsText {
    /** A `MediaFormat` token; `UNKNOWN` is "Not sure" (DEC-09), and one the app has no case for is shown from its name. */
    fun format(token: String): String = MediaFormat.fromRaw(token)?.displayName
        ?: if (token == "UNKNOWN") "Not sure" else humanized(token)

    /**
     * A `MediaCondition` token, shown beside a format: `UNKNOWN` is "Condition not sure" (DEC-44),
     * and one the app has no case for is shown from its name.
     */
    fun condition(token: String): String = ItemCondition.fromRaw(token)?.shownAlone ?: humanized(token)

    /** An `EditionTag` name, from EP-093's labels when they're loaded, else from the name. */
    fun edition(tag: String, labels: Map<String, String>): String = labels[tag] ?: humanized(tag)

    /** "BOX_SET" → "Box set". */
    fun humanized(token: String): String = token.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }

    /** "1980s". */
    fun decade(year: Int): String = "${year}s"

    /** A list's "2 of 60", a finished one's "All 3", and a rule's "38 titles", which has no list. */
    fun progress(owned: Int, total: Int?): String = when {
        total == null -> titles(owned)
        total > 0 && owned >= total -> "All $total"
        else -> "$owned of $total"
    }

    /** A franchise whose member list is still being fetched: what's owned, and that the rest is coming. */
    fun franchiseProgress(franchise: FranchiseProgress): String =
        if (franchise.total == null) "${franchise.owned} owned · counting the rest" else progress(franchise.owned, franchise.total)

    /** How many of a list's unowned titles the server left out of `missing` (it sends 20 at most). */
    fun unlistedMissing(owned: Int, total: Int?, listed: Int): Int = if (total == null) 0 else maxOf(0, total - owned - listed)

    fun titles(count: Int): String = if (count == 1) "1 title" else "$count titles"

    fun items(count: Int): String = if (count == 1) "1 item" else "$count items"

    /** A missing theme title: its place in the line first, when it has one ("#12 · Pinocchio"). */
    fun themeTitle(title: ThemeTitle): String {
        val name = title.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled"
        val number = title.number?.trim()?.takeIf { it.isNotEmpty() } ?: return name
        return "#$number · $name"
    }

    /** A missing franchise film with its year, when TMDB has a date ("The Matrix Revolutions (2003)"). */
    fun franchiseTitle(title: MissingTitle): String {
        val name = title.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled"
        val year = title.releaseDate?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) } ?: return name
        return "$name ($year)"
    }

    /** What `pending` means for the reader; null when everything is counted. */
    fun pending(pending: InsightsPending): String? {
        val titles = if (pending.titles == 1) "1 title" else "${pending.titles} titles"
        val franchises = if (pending.franchises == 1) "1 franchise" else "${pending.franchises} franchises"
        return when {
            pending.titles == 0 && pending.franchises == 0 -> null
            pending.franchises == 0 ->
                "Still fetching details for $titles. Pull to refresh in a moment to count ${if (pending.titles == 1) "it" else "them"} toward franchises, studios and directors."
            pending.titles == 0 ->
                "Still fetching $franchises. Pull to refresh in a moment for ${if (pending.franchises == 1) "its" else "their"} full count."
            else -> "Still fetching details for $titles and $franchises. Pull to refresh in a moment to count more."
        }
    }
}
