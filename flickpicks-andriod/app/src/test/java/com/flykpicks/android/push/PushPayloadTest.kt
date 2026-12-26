package com.flykpicks.android.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a push carries, and the channels the server names (CLI-50). */
class PushPayloadTest {

    @Test
    fun readsTheCategory_andKeepsTheOtherKeys() {
        val payload = PushPayload.from(mapOf("notificationCategory" to "LIBRARY_REMINDERS", "flyksId" to "fp-123", "unknown" to "kept"))

        assertEquals("LIBRARY_REMINDERS", payload.category)
        assertEquals(mapOf("flyksId" to "fp-123", "unknown" to "kept"), payload.data)
    }

    @Test
    fun aPushWithoutACategory_stillReads() {
        val payload = PushPayload.from(mapOf("flyksId" to "fp-123"))

        assertNull(payload.category)
        assertEquals(mapOf("flyksId" to "fp-123"), payload.data)
    }

    @Test
    fun aChannelsId_isWhatTheServerNames_theCategoryInLowerCase() {
        // FcmPushProvider: android.notification.channel_id = categoryKey().toLowerCase(ROOT).
        assertEquals(listOf("library_reminders", "promotions", "test"), PushChannels.SENT.map(PushChannels::idFor))
        assertEquals(listOf("Library Reminders", "Promotions", "Test Notifications"), PushChannels.SENT.map(PushChannels::nameFor))
    }
}
