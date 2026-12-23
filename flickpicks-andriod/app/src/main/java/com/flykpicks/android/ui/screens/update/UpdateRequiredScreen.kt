package com.flykpicks.android.ui.screens.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flykpicks.android.BuildConfig
import com.flykpicks.android.api.AppUpdateGate
import com.flykpicks.android.api.UPDATE_REQUIRED_MESSAGE
import com.flykpicks.android.api.UpdateRequired
import com.flykpicks.android.ui.components.DecoAuthScreen
import com.flykpicks.android.ui.components.DecoCTAButton
import com.flykpicks.android.ui.components.DecoSectionHeader
import com.flykpicks.android.ui.components.ErrorBanner
import com.flykpicks.android.ui.components.NavigationBarIcons
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** Shows [UpdateRequiredScreen] in place of [content] once the server has refused this build. */
@Composable
fun UpdateRequiredGate(gate: AppUpdateGate, content: @Composable () -> Unit) {
    val update by gate.required.collectAsStateWithLifecycle()
    when (val required = update) {
        null -> content()
        else -> UpdateRequiredScreen(required)
    }
}

/**
 * DEC-36 (CLI-49): the server refused this build as too old. It replaces the whole app, signed in
 * or not, and stays until the process ends; system back leaves the app. There is no retry: every
 * route would give the same answer. The session is kept, so the user is still signed in after
 * updating. iOS shows the same screen (CLI-11).
 */
@Composable
fun UpdateRequiredScreen(update: UpdateRequired) {
    val context = LocalContext.current
    var storeUnavailable by rememberSaveable { mutableStateOf(false) }
    UpdateRequiredContent(
        message = update.message,
        version = BuildConfig.VERSION_NAME,
        storeUnavailable = storeUnavailable,
        onUpdate = { storeUnavailable = !context.openStoreListing() },
    )
}

@Composable
internal fun UpdateRequiredContent(
    message: String,
    version: String,
    storeUnavailable: Boolean,
    onUpdate: () -> Unit,
) {
    NavigationBarIcons(light = false)
    DecoAuthScreen {
        DecoSectionHeader("Update required", subtitle = message)
        DecoCTAButton("Update in Google Play", onClick = onUpdate, leadingIcon = Icons.Outlined.SystemUpdate)
        // The marketing version: what the server compares with its minimum.
        Text(
            text = "This is version $version.",
            modifier = Modifier.fillMaxWidth(),
            style = FlykType.Footnote,
            color = FlykColors.InkMuted,
            textAlign = TextAlign.Center,
        )
        if (storeUnavailable) ErrorBanner(STORE_UNAVAILABLE_MESSAGE)
    }
}

internal const val STORE_UNAVAILABLE_MESSAGE = "Google Play couldn't be opened. Update the app from the Play Store."

/**
 * Opens this app's Play Store listing: in the Play Store app if it's installed, otherwise its web
 * page in a browser. False when neither can be opened.
 */
private fun Context.openStoreListing(): Boolean {
    val inStore = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
        .setPackage(PLAY_STORE_PACKAGE)
    val onWeb = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
    return listOf(inStore, onWeb).any { intent ->
        try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

private const val PLAY_STORE_PACKAGE = "com.android.vending"

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun UpdateRequiredPreview() {
    FlykPicksTheme {
        UpdateRequiredContent(
            message = "This version of the app is no longer supported. Update to version 1.2 or later.",
            version = "1.0",
            storeUnavailable = false,
            onUpdate = {},
        )
    }
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun UpdateRequiredFallbackPreview() {
    FlykPicksTheme {
        UpdateRequiredContent(UPDATE_REQUIRED_MESSAGE, version = "1.0", storeUnavailable = true, onUpdate = {})
    }
}
