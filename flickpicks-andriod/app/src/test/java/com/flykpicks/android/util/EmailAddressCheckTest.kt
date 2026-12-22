package com.flykpicks.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CLI-41. iOS `EmailAddressCheckTests` asserts the same cases. */
class EmailAddressCheckTest {

    // MARK: Shape: the server's rule

    @Test
    fun acceptsWhatTheServerAccepts() {
        listOf(
            "ada@example.com", " Ada.Lovelace+films@Example.co.uk ", "a_b%c-d@sub.example.io", "x@x.museum",
        ).forEach { assertTrue(it, EmailAddressCheck.isWellFormed(it)) }
    }

    @Test
    fun refusesWhatTheServerRefuses() {
        listOf(
            "", "ada", "ada@", "@example.com", "ada@example", "ada@example.c", "ada@example.c0m",
            "ada lovelace@example.com", "ada@exam ple.com", "o'brien@example.com", "ädä@example.com",
            "ada@exämple.com", "ada@@example.com",
            // The Kelvin sign, which a case-insensitive A-Z can take; the server's ASCII match doesn't.
            "ada@\u212A.com",
        ).forEach { assertFalse(it, EmailAddressCheck.isWellFormed(it)) }
    }

    /* The server's pattern allows these; the server then refuses them as domains that don't exist. */
    @Test
    fun refusesAnEmptyLabel() {
        assertFalse(EmailAddressCheck.isWellFormed("ada@gmail..com"))
        assertFalse(EmailAddressCheck.isWellFormed("ada@.gmail.com"))
    }

    // MARK: Suggestions

    @Test
    fun suggestsTheProviderForANameSlip() {
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@gmial.com"))
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@gmal.com"))
        assertEquals("ada@hotmail.com", EmailAddressCheck.suggestion("ada@hotmial.com"))
        assertEquals("ada@yahoo.com", EmailAddressCheck.suggestion("ada@yaho.com"))
        assertEquals("ada@outlook.com", EmailAddressCheck.suggestion("ada@outlok.com"))
        assertEquals("ada@icloud.com", EmailAddressCheck.suggestion("ada@icoud.com"))
    }

    @Test
    fun suggestsTheProviderForAnEndingSlip() {
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@gmail.con"))
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@gmail.co"))
        assertEquals("ada@yahoo.com", EmailAddressCheck.suggestion("ada@yahoo.cm"))
        assertEquals("ada@comcast.net", EmailAddressCheck.suggestion("ada@comcast.nte"))
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@gmial.con"))
    }

    @Test
    fun fixesAnEndingThatIsNotOneOnAnyDomain() {
        assertEquals("ada@company.com", EmailAddressCheck.suggestion("ada@company.con"))
        assertEquals("ada@company.net", EmailAddressCheck.suggestion("ada@company.nett"))
        assertEquals("ada@charity.org", EmailAddressCheck.suggestion("ada@charity.ogr"))
    }

    @Test
    fun keepsTheLocalPartAsTypedAndLowersTheDomain() {
        assertEquals("Ada.Lovelace@gmail.com", EmailAddressCheck.suggestion(" Ada.Lovelace@GMIAL.com "))
    }

    @Test
    fun suggestsNothingForAKnownOrUnrelatedDomain() {
        listOf(
            "ada@gmail.com", "ada@GMAIL.COM", "ada@mail.com", "ada@email.com", "ada@ymail.com", "ada@me.com",
            "ada@example.com", "ada@company.co", "ada@fastmail.com", "ada@hey.com",
        ).forEach { assertNull(it, EmailAddressCheck.suggestion(it)) }
    }

    /* Real domains a slip from a provider: other countries' ends, and short names. */
    @Test
    fun leavesRealLookalikesAlone() {
        listOf(
            "ada@yahoo.ca", "ada@hotmail.fr", "ada@live.ca", "ada@yahoo.co.jp", "ada@gmx.de", "ada@mi.com",
            "ada@web.de", "ada@hotmail.co.uk",
        ).forEach { assertNull(it, EmailAddressCheck.suggestion(it)) }
    }

    @Test
    fun suggestsNothingForAMalformedAddress() {
        assertNull(EmailAddressCheck.suggestion("ada@gmial"))
        assertNull(EmailAddressCheck.suggestion("ada@gmial..com"))
    }

    @Test
    fun aTieGoesToTheMoreUsedProvider() {
        // One slip from gmail.com, ymail.com, mail.com and email.com; gmail.com is listed first.
        assertEquals("ada@gmail.com", EmailAddressCheck.suggestion("ada@xmail.com"))
    }

    @Test
    fun editDistanceCountsASwapAsOne() {
        assertEquals(1, EmailAddressCheck.editDistance("gmial", "gmail"))
        assertEquals(1, EmailAddressCheck.editDistance("gmal", "gmail"))
        assertEquals(2, EmailAddressCheck.editDistance("ca", "com"))
        assertEquals(0, EmailAddressCheck.editDistance("", ""))
        assertEquals(3, EmailAddressCheck.editDistance("", "abc"))
    }
}
