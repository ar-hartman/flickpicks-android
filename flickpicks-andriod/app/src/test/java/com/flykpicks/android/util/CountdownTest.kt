package com.flykpicks.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {
    @Test
    fun underAMinute_isSeconds() {
        assertEquals("0s", countdownText(0))
        assertEquals("59s", countdownText(59))
    }

    @Test
    fun underAnHour_isMinutesAndSeconds() {
        assertEquals("1:00", countdownText(60))
        assertEquals("4:59", countdownText(299))
        assertEquals("59:59", countdownText(3599))
    }

    /** The reset-code lock lasts an hour and the SMS caps a day (the 24-hour ceiling). */
    @Test
    fun fromAnHour_isHoursMinutesAndSeconds() {
        assertEquals("1:00:00", countdownText(3600))
        assertEquals("24:00:00", countdownText(86_400))
    }

    @Test
    fun aNegativeWait_isNone() {
        assertEquals("0s", countdownText(-5))
    }
}
