package com.flykpicks.android.push

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit

/**
 * Whether Android lets this app show notifications, in the terms of iOS's authorization status
 * (CLI-17): asked for only when the user turns a push switch on or sends a test, never at launch.
 */
enum class NotificationPermission {
    ALLOWED,

    /** Android 13 and later, never asked: the system's prompt will show (iOS `.notDetermined`). */
    NOT_ASKED,

    /** Refused once. The system will show its prompt again if asked, but the app doesn't ask by itself. */
    ASK_AGAIN,

    /** Off for this app, and only Android's settings can turn it back on (iOS `.denied`). */
    BLOCKED,
    ;

    val allowsAlerts: Boolean get() = this == ALLOWED
}

private const val PREFS = "push"
private const val ASKED = "notification_permission_asked"

/**
 * Reads the permission. Android doesn't say whether its prompt has ever shown, so the app keeps
 * its own note ([markNotificationPermissionAsked]); [activity] answers whether the prompt would
 * show again after a refusal.
 */
fun Context.readNotificationPermission(activity: Activity?): NotificationPermission {
    if (NotificationManagerCompat.from(this).areNotificationsEnabled()) return NotificationPermission.ALLOWED
    // Before Android 13 there's no prompt: notifications are on unless the user turned them off.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return NotificationPermission.BLOCKED
    val permission = Manifest.permission.POST_NOTIFICATIONS
    if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
        return NotificationPermission.BLOCKED
    }
    if (!getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ASKED, false)) return NotificationPermission.NOT_ASKED
    return if (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
        NotificationPermission.ASK_AGAIN
    } else {
        NotificationPermission.BLOCKED
    }
}

fun Context.markNotificationPermissionAsked() {
    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(ASKED, true) }
}

/** This app's page of Android's notification settings (iOS's "Open Settings"). */
fun Context.openNotificationSettings() {
    startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
