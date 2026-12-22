package com.flykpicks.android.util

import java.util.Locale

/**
 * What the sign-up form checks before it sends an address (CLI-41). The server has the last word:
 * it asks DNS, and refuses a domain that doesn't exist with `email_domain_not_found` (AUTH-21).
 * The app can't ask DNS, so it checks the shape and offers a fix for a likely typo.
 *
 * iOS `EmailAddressCheck` is the same rule and the same lists. Change both together.
 */
object EmailAddressCheck {

    /** The server's own rule (`UserService.EMAIL_PATTERN`), so the form never sends what it refuses. */
    private val SERVER_PATTERN = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    /**
     * True when the server would take the address's shape. Also false for an empty label
     * ("gmail..com"), which the pattern allows and the server then refuses as a domain that
     * doesn't exist.
     */
    fun isWellFormed(email: String): Boolean {
        val trimmed = email.trim()
        return SERVER_PATTERN.matches(trimmed) && trimmed.substringAfterLast('@').split('.').none { it.isEmpty() }
    }

    /** Mail providers worth correcting toward, most used first, so a tie goes to the earlier one. */
    private val PROVIDERS = listOf(
        "gmail.com", "yahoo.com", "hotmail.com", "outlook.com", "icloud.com", "aol.com",
        "live.com", "msn.com", "comcast.net", "me.com", "mac.com", "ymail.com",
        "googlemail.com", "att.net", "sbcglobal.net", "verizon.net", "cox.net",
        "protonmail.com", "proton.me", "mail.com", "email.com", "gmx.com", "aim.com",
        "rocketmail.com", "hotmail.co.uk", "yahoo.co.uk",
    )

    /** Endings that are not top-level domains, each a slip for the one it maps to. */
    private val TLD_SLIPS = mapOf(
        "con" to "com", "cmo" to "com", "ocm" to "com", "cpm" to "com", "vom" to "com",
        "xom" to "com", "comm" to "com", "coom" to "com",
        "nte" to "net", "ner" to "net", "nett" to "net",
        "ogr" to "org", "orgg" to "org",
    )

    /** Real country endings, but not these providers': "gmail.co" is a slip for gmail.com. */
    private val PROVIDER_TLD_SLIPS = mapOf("com" to setOf("co", "cm", "om"))

    /**
     * The address with its domain corrected, when the domain is probably a typo: a provider's name
     * a slip or two away ("gmial.com", "hotmail.con"), or an ending that isn't one ("company.con").
     * Null for anything else, including a well-known domain and an address that isn't well formed.
     * The local part is kept as typed. A suggestion is an offer: the form still sends what was typed.
     */
    fun suggestion(email: String): String? {
        val trimmed = email.trim()
        if (!isWellFormed(trimmed)) return null
        val at = trimmed.lastIndexOf('@')
        val local = trimmed.substring(0, at)
        val domain = trimmed.substring(at + 1).lowercase(Locale.ROOT)
        if (domain in PROVIDERS) return null

        val (name, tld) = splitTld(domain)
        var best: String? = null
        var bestCost = Int.MAX_VALUE
        for (provider in PROVIDERS) {
            val (providerName, providerTld) = splitTld(provider)
            val tldCost = when {
                tld == providerTld -> 0
                TLD_SLIPS[tld] == providerTld || tld in PROVIDER_TLD_SLIPS[providerTld].orEmpty() -> 1
                else -> continue
            }
            val nameCost = editDistance(name, providerName)
            if (nameCost > slipsAllowed(providerName)) continue
            if (nameCost + tldCost < bestCost) {
                best = provider
                bestCost = nameCost + tldCost
            }
        }
        val fixed = best ?: TLD_SLIPS[tld]?.let { "$name.$it" } ?: return null
        return "$local@$fixed"
    }

    // "me" or "aol" a slip away is another real name too often ("mi.com", "aim.com").
    private fun slipsAllowed(name: String) = when {
        name.length <= 2 -> 0
        name.length <= 4 -> 1
        else -> 2
    }

    private fun splitTld(domain: String): Pair<String, String> {
        val dot = domain.lastIndexOf('.')
        return domain.substring(0, dot) to domain.substring(dot + 1)
    }

    /** Optimal string alignment: insertions, deletions, substitutions and swaps of neighbours. */
    internal fun editDistance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val substitution = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + substitution)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
                }
            }
        }
        return d[a.length][b.length]
    }
}
