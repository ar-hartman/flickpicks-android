package com.flykpicks.android.util

/**
 * A wait in whole seconds as the countdowns show it: "42s" under a minute, "4:59" under an hour,
 * "1:00:00" from an hour. A lock can last a day (the SMS caps), and "Try again in 3599s" doesn't
 * read. The same text as iOS `Countdown.text`.
 */
fun countdownText(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    if (s < 60) return "${s}s"
    val hours = s / 3600
    val minutes = (s % 3600) / 60
    val secs = s % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, secs) else "%d:%02d".format(minutes, secs)
}
