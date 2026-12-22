package com.flykpicks.android.model

import com.flykpicks.android.api.endpoints.EditionTagDTO
import java.text.Normalizer
import java.util.Locale

/** How the edition form groups the tags (EP-093's `group`), in the order it shows them. */
enum class EditionTagGroup(val raw: String, val title: String) {
    PACKAGING("PACKAGING", "Packaging"),
    CUT("CUT", "Cut"),
    RELEASE("RELEASE", "Release"),
    ;

    companion object {
        fun of(raw: String): EditionTagGroup? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * The edition tags an edition name suggests, as the server's `EditionTag.suggest` finds them:
 * each tag whose keyword appears in the folded name as whole words. In [tags]' order.
 */
fun suggestedEditionTags(editionName: String, tags: List<EditionTagDTO>): Set<String> {
    if (editionName.isBlank()) return emptySet()
    val folded = " ${foldEditionText(editionName)} "
    return tags.filter { tag -> tag.keywords.any { folded.contains(" $it ") } }.mapTo(LinkedHashSet()) { it.tag }
}

/**
 * The server's `EditionTag.fold`: lowercase, accents and apostrophes dropped, every other run of
 * punctuation or space one space. EP-093's keywords are folded this way already.
 */
fun foldEditionText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("['’‘`]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

/**
 * An edition as one line, e.g. "25th Anniversary Edition · Steelbook · Arrow Video". Tags are
 * named from [tagLabels] (EP-093), or from their wire name when the list isn't loaded. Null when
 * the edition says nothing.
 */
fun EditionDTO.summary(tagLabels: Map<String, String> = emptyMap()): String? {
    val tags = editionTags.orEmpty().map { tagLabels[it] ?: it.humanizedTag() }
    val parts = listOfNotNull(editionName?.takeIf { it.isNotBlank() }) + tags +
        listOfNotNull(studioLabel?.takeIf { it.isNotBlank() })
    return parts.distinct().takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** `DIRECTORS_CUT` → "Directors cut", for a tag this build has no label for. */
private fun String.humanizedTag(): String =
    lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
