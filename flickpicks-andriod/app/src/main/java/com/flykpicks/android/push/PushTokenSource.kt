package com.flykpicks.android.push

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where this install's push token comes from. */
fun interface PushTokenSource {
    /** The FCM registration token, or null when there's none to give. */
    suspend fun token(): String?
}

/**
 * FCM's token for this install. A build without a Firebase config file (see app/build.gradle.kts)
 * has no Firebase app, so it has no token and the server never hears from it: expected until
 * Ops creates the Firebase project (OPS-25), as iOS gets no APNs token until its bundle id is
 * registered.
 */
@Singleton
class FirebasePushTokenSource @Inject constructor(@ApplicationContext private val context: Context) : PushTokenSource {

    @Volatile private var saidUnconfigured = false

    override suspend fun token(): String? {
        if (FirebaseApp.getApps(context).isEmpty()) {
            if (!saidUnconfigured) {
                saidUnconfigured = true
                Log.i(TAG, "This build has no Firebase config (OPS-25), so it has no push token")
            }
            return null
        }
        return try {
            suspendCancellableCoroutine { continuation ->
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        continuation.resume(task.result)
                    } else {
                        continuation.resumeWithException(task.exception ?: IllegalStateException("FCM gave no token"))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No Play services, or no network for a first token. Asked again at the next launch,
            // sign-in or token.
            Log.w(TAG, "FCM gave no token: ${e.javaClass.simpleName}")
            null
        }
    }

    private companion object {
        const val TAG = "Push"
    }
}
