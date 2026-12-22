package com.flykpicks.android.api

import com.flykpicks.android.testing.TestClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.Duration

/** When a new telemetry session starts (backend DEC-20). */
class TelemetrySessionTest {

    private val clock = TestClock()
    private val session = TelemetrySession(clock)

    private fun awayFor(duration: Duration) {
        session.onBackground()
        clock.advance(duration)
        session.onForeground()
    }

    @Test
    fun aShortTripOutOfTheApp_keepsTheSession() {
        val first = session.sessionId
        awayFor(Duration.ofMinutes(29).plusSeconds(59))
        assertEquals(first, session.sessionId)
    }

    @Test
    fun thirtyMinutesAway_startsANewSession() {
        val first = session.sessionId
        awayFor(TelemetrySession.IDLE_TIMEOUT)
        assertNotEquals(first, session.sessionId)
    }

    @Test
    fun theAbsenceIsMeasuredFromTheLatestTripOut() {
        val first = session.sessionId
        awayFor(Duration.ofMinutes(20))
        clock.advance(Duration.ofHours(2))
        awayFor(Duration.ofMinutes(20))
        assertEquals("two hours on screen in between doesn't count as away", first, session.sessionId)
    }

    @Test
    fun comingToTheForegroundAtLaunch_keepsTheLaunchSession() {
        val first = session.sessionId
        session.onForeground()
        assertEquals(first, session.sessionId)
    }

    @Test
    fun aChangeOfAccount_startsANewSession() {
        val first = session.sessionId
        session.reset()
        assertNotEquals(first, session.sessionId)
    }

    @Test
    fun theIdIsAnUppercaseUuid_likeIos() {
        assertEquals(session.sessionId.uppercase(), session.sessionId)
        assertEquals(36, session.sessionId.length)
    }
}
