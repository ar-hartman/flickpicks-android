package com.flykpicks.android.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.flykpicks.android.R
import com.flykpicks.android.model.profile.NotificationCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a push from the server carries in its data, as iOS's `PushPayload`: `notificationCategory`
 * (a category's name, or `TEST` for the test push) and any keys a notification adds, all strings.
 * Keys the app doesn't know are kept but not acted on.
 */
data class PushPayload(val category: String?, val data: Map<String, String>) {
    companion object {
        const val CATEGORY_KEY = "notificationCategory"

        fun from(data: Map<String, String>): PushPayload = PushPayload(data[CATEGORY_KEY], data - CATEGORY_KEY)

        /**
         * A tapped notification's extras, or null when the intent didn't come from one. FCM puts
         * the data keys there, among its own `google.` and `gcm.` keys, which are dropped.
         */
        fun from(extras: Bundle?): PushPayload? {
            if (extras == null || !extras.containsKey(CATEGORY_KEY)) return null
            val data = extras.keySet()
                .filterNot { it.startsWith("google.") || it.startsWith("gcm.") || it == "from" || it == "collapse_key" }
                .mapNotNull { key -> extras.getString(key)?.let { key to it } }
                .toMap()
            return from(data)
        }
    }
}

/**
 * One notification channel per category the server sends, plus the test push's. The server names
 * a category's channel on every notification: its name in lower case, such as `promotions`. A
 * channel the app hasn't created makes FCM file a background notification under its own fallback
 * channel. Channels are also how a user silences one category in Android's settings.
 */
object PushChannels {
    /** The test push's category key (EP-087). */
    const val TEST = "TEST"

    /** The categories sent while the marketplace is off (EP-069 lists no others), and the test push. */
    val SENT = listOf(NotificationCategory.LIBRARY_REMINDERS, NotificationCategory.PROMOTIONS, TEST)

    fun idFor(category: String): String = category.lowercase(Locale.ROOT)

    fun nameFor(category: String): String =
        if (category == TEST) "Test Notifications" else NotificationCategory.displayName(category)

    /** Creates the channels that don't exist yet. A channel that does keeps its user's settings. */
    fun ensure(context: Context, categories: Collection<String>) {
        val channels = categories.map { category ->
            NotificationChannelCompat.Builder(idFor(category), importanceFor(category))
                .setName(nameFor(category))
                .setDescription(descriptionFor(category))
                .build()
        }
        NotificationManagerCompat.from(context).createNotificationChannelsCompat(channels)
    }

    // The test push is asked for on the spot, so it pops up as iOS's banner does. The others
    // sound and wait in the shade.
    private fun importanceFor(category: String): Int =
        if (category == TEST) NotificationManagerCompat.IMPORTANCE_HIGH else NotificationManagerCompat.IMPORTANCE_DEFAULT

    private fun descriptionFor(category: String): String? = when (category) {
        NotificationCategory.PROMOTIONS -> "News and offers from us. Off unless you turn it on in Notifications."
        TEST -> "Sent when you tap Send Test Notification."
        else -> null
    }
}

/** Whether the system lets this app show a notification right now. */
fun Context.canPostNotifications(): Boolean =
    NotificationManagerCompat.from(this).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

/**
 * Shows a push that arrives while the app is in front. FCM hands it to the app instead of showing
 * it, and without this it would be dropped (iOS's `willPresent`). In the background the system
 * shows it on the channel the server named.
 */
@Singleton
class PushNotifier @Inject constructor(@ApplicationContext private val context: Context) {

    private val ids = AtomicInteger((System.currentTimeMillis() / 1000).toInt())

    fun show(title: String?, body: String?, data: Map<String, String>) {
        if (title.isNullOrBlank() && body.isNullOrBlank()) return
        if (!context.canPostNotifications()) return
        val category = PushPayload.from(data).category ?: OTHER
        PushChannels.ensure(context, listOf(category))
        val id = ids.incrementAndGet()
        val notification = NotificationCompat.Builder(context, PushChannels.idFor(category))
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(tapIntent(id, data))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // The permission went between the check and the post.
            Log.w(TAG, "Couldn't show a push: ${e.javaClass.simpleName}")
        }
    }

    // A tap opens the app where it was, as the system's own notifications do: the launcher intent
    // FCM uses (it adds CLEAR_TOP), and MainActivity is singleTop, so the open screen stays. The
    // data keys ride along as extras for MainActivity.
    private fun tapIntent(requestCode: Int, data: Map<String, String>): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        data.forEach { (key, value) -> launch.putExtra(key, value) }
        return PendingIntent.getActivity(
            context,
            requestCode,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private companion object {
        const val TAG = "Push"
        /** A push without a category; the server always names one. */
        const val OTHER = "OTHER"
    }
}
