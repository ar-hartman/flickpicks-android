package com.flykpicks.android.push

import android.util.Log
import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.service.PushDeviceService
import com.flykpicks.android.store.PerUserState
import com.flykpicks.android.store.TokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the server told which FCM token this install has (EP-084, DEC-11; CLI-50, as iOS's
 * `PushRegistrar`, CLI-17).
 *
 * - Every launch while signed in sends the token. The server deletes an install not registered
 *   for 90 days, so registering is how it knows the install is still alive.
 * - Every sign-in sends it again. An install belongs to the session that registered it: the same
 *   token under a new session moves to the new account, and without that the phone gets nothing.
 * - A new token from FCM is sent at once.
 * - Signing out sends nothing. The session's end stops its pushes, and there's no token left to
 *   call with anyway. It's a [PerUserState], so a change of session forgets what was sent.
 *
 * The same token goes once per session. A failed post is sent again at the next launch, sign-in or
 * token. The token is sent whether or not the user allows notifications: FCM issues it either way,
 * and the server needs it for the install to count once they do.
 *
 * Requests run in the application scope, so leaving a screen can't cut one short. Actions return
 * their [Job] (null when there's nothing to do) so tests can wait for them.
 */
@Singleton
class PushRegistrar @Inject constructor(
    private val service: PushDeviceService,
    private val tokens: PushTokenSource,
    private val tokenStore: TokenStore,
    @ApplicationScope private val scope: CoroutineScope,
) : PerUserState {

    // Guarded by `lock`. onNewToken arrives on FCM's own thread.
    private val lock = Any()
    /** The token this session has registered, or is registering. */
    private var sentToken: String? = null
    /** Bumped at each change of session, so an answer for an earlier one is ignored. */
    private var session = 0

    private val hasSession: Boolean get() = tokenStore.accessToken() != null

    /** The app's process has started (`Application.onCreate`): a signed-in launch registers. */
    fun appLaunched(): Job? = if (hasSession) scope.launch { fetchAndSend() } else null

    /** A sign-in has finished, after the per-user reset. */
    fun onSignedIn(): Job {
        synchronized(lock) {
            session++
            sentToken = null
        }
        return scope.launch { fetchAndSend() }
    }

    /** Sign-out, the session ending, or the start of a sign-in. */
    override fun reset() {
        synchronized(lock) {
            session++
            sentToken = null
        }
    }

    /** `FirebaseMessagingService.onNewToken`. Signed out, it waits for the next sign-in. */
    fun onNewToken(token: String): Job? = if (hasSession) scope.launch { send(token) } else null

    /**
     * Registers again though this session already has. For a test push that found no live
     * install: the server deleted it, or never got it, so it has to be told the token again.
     */
    fun renew(): Job? {
        if (!hasSession) return null
        synchronized(lock) { sentToken = null }
        return scope.launch { fetchAndSend() }
    }

    private suspend fun fetchAndSend() {
        val startedIn = synchronized(lock) { session }
        val token = tokens.token() ?: return
        if (!hasSession) return
        send(token, startedIn)
    }

    private suspend fun send(token: String, startedIn: Int? = null) {
        val sentFor = synchronized(lock) {
            // A sign-out or another sign-in came while FCM was answering; that one decides.
            if (startedIn != null && startedIn != session) return
            if (sentToken == token) return
            sentToken = token
            session
        }
        try {
            service.register(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A 400 is this app's bug and won't pass on a retry; anything else is tried again at
            // the next launch, sign-in or token. A 401 has already ended the session.
            synchronized(lock) {
                if (session == sentFor && sentToken == token) sentToken = null
            }
            Log.w(TAG, "Push registration failed: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "Push"
    }
}
