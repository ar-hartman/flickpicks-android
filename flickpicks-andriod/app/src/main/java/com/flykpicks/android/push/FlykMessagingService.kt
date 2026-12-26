package com.flykpicks.android.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** FCM's way in: a new token, and a push that arrives while the app is in front (CLI-50). */
@AndroidEntryPoint
class FlykMessagingService : FirebaseMessagingService() {

    @Inject lateinit var registrar: PushRegistrar

    @Inject lateinit var notifier: PushNotifier

    override fun onNewToken(token: String) {
        registrar.onNewToken(token)
    }

    // Every push the server sends has a notification part, which the system shows itself while
    // the app is in the background. This runs for it only in the foreground. A data-only message
    // isn't sent yet, so there's nothing to show for one.
    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification ?: return
        notifier.show(notification.title, notification.body, message.data)
    }
}
