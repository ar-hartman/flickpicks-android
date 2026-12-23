package com.flykpicks.android.service

import com.flykpicks.android.api.UserFacingError
import com.flykpicks.android.model.auth.AuthError
import com.flykpicks.android.testing.TestNetwork
import com.flykpicks.android.testing.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * CLI-43 (2): the server sends all four `/v2/auth/mfa` refusals with the bare code as the message,
 * as a live run showed on iOS. Each must read in words, not "invalid_mfa_code".
 */
class MfaSignInRefusalTest {

    private lateinit var server: MockWebServer
    private lateinit var auth: AuthService

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val net = TestNetwork(server)
        auth = AuthService(net.api(), net.tokenStore, net.device, Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        server.close()
    }

    /** What the server sends: the code as the message. */
    private fun refusal(status: Int, code: String): Throwable {
        server.enqueue(json("""{"code":"$code","message":"$code"}""", code = status))
        return runBlocking { runCatching { auth.verifyMFA("mfa-1", "000000", rememberDevice = false) }.exceptionOrNull()!! }
    }

    @Test
    fun aWrongCode_saysSo() {
        val error = refusal(401, "invalid_mfa_code")
        assertEquals(AuthError.InvalidMFACode(null), error)
        assertEquals("Code is incorrect.", (error as UserFacingError).userMessage)
    }

    @Test
    fun aChallengeThatIsNoLongerValid_saysSo() {
        val error = refusal(401, "invalid_mfa_challenge")
        assertEquals(AuthError.InvalidMFAChallenge(null), error)
        assertEquals("Your verification session is no longer valid. Please sign in again.", (error as UserFacingError).userMessage)
    }

    @Test
    fun aLockedChallenge_saysSo() {
        val error = refusal(403, "mfa_challenge_locked")
        assertEquals(AuthError.MFAChallengeLocked(null), error)
        assertEquals("Too many attempts. Please sign in again.", (error as UserFacingError).userMessage)
    }

    @Test
    fun anExpiredChallenge_saysSo() {
        val error = refusal(410, "mfa_challenge_expired")
        assertEquals(AuthError.MFAChallengeExpired(null), error)
        assertEquals("Your verification session has expired. Please sign in again.", (error as UserFacingError).userMessage)
    }

    /** A message written for people still shows. */
    @Test
    fun aRealMessage_isKept() {
        server.enqueue(json("""{"code":"invalid_mfa_code","message":"That code didn't work."}""", code = 401))
        val error = runBlocking { runCatching { auth.verifyMFA("mfa-1", "000000", rememberDevice = false) }.exceptionOrNull()!! }
        assertEquals("That code didn't work.", (error as UserFacingError).userMessage)
    }
}
