package com.flykpicks.android.ui.screens.profile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.flykpicks.android.BuildConfig
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.decoCard
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType
import com.flykpicks.android.ui.theme.textileBackground
import com.flykpicks.android.util.deviceDescription

const val SUPPORT_EMAIL = "support@flykpicks.com"

/** "1.0 (1)": version name and build number, as iOS shows them. */
val appVersionLabel: String get() = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

/**
 * Plan Q5, iOS `HelpSupportView`: write to support, report a bug, and the app version.
 *
 * iOS's "Report a Bug" takes a description and says "Bug Report Submitted", but sends it nowhere
 * (ios-gaps.md G39), and the backend has no endpoint for one. Here it opens an email to support
 * with the app version and device filled in (plan D35).
 */
@Composable
fun HelpSupportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var noEmailApp by rememberSaveable { mutableStateOf(false) }

    HelpSupportContent(
        version = appVersionLabel,
        onBack = onBack,
        onContactSupport = { if (!context.composeSupportEmail(subject = null, body = null)) noEmailApp = true },
        onReportBug = {
            val body = "What happened, and what did you expect?\n\n\n—\nFlykPicks $appVersionLabel\n${deviceDescription()}"
            if (!context.composeSupportEmail(subject = "Bug Report", body = body)) noEmailApp = true
        },
    )

    if (noEmailApp) {
        AlertDialog(
            onDismissRequest = { noEmailApp = false },
            title = { Text("No email app") },
            text = { Text("Write to us at $SUPPORT_EMAIL.") },
            confirmButton = { TextButton(onClick = { noEmailApp = false }) { Text("OK") } },
        )
    }
}

@Composable
internal fun HelpSupportContent(
    version: String,
    onBack: () -> Unit,
    onContactSupport: () -> Unit,
    onReportBug: () -> Unit,
) {
    Column(Modifier.fillMaxSize().textileBackground()) {
        DecoTopBar("Help & Support", onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(Modifier.fillMaxWidth().decoCard()) {
                ActionRow(Icons.Outlined.Email, "Contact Support", onContactSupport)
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = FlykColors.Ink.copy(alpha = 0.08f))
                ActionRow(Icons.Outlined.BugReport, "Report a Bug", onReportBug)
            }
            Row(
                Modifier.fillMaxWidth().decoCard().padding(vertical = 12.dp, horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Version", style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
                Spacer(Modifier.weight(1f))
                Text(version, style = FlykType.Subheadline, color = FlykColors.InkMuted)
            }
        }
    }
}

/** Brass icon and label; opens another app, so no chevron. */
@Composable
private fun ActionRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(20.dp))
        }
        Text(title, style = FlykType.Subheadline.copy(fontWeight = FontWeight.Medium), color = FlykColors.Ink)
    }
}

/** Opens the user's email app on a message to support. False when there is no email app. */
private fun Context.composeSupportEmail(subject: String?, body: String?): Boolean {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
        if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
        if (body != null) putExtra(Intent.EXTRA_TEXT, body)
    }
    return try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

@Preview
@Composable
private fun HelpSupportPreview() {
    FlykPicksTheme { HelpSupportContent("1.0 (1)", onBack = {}, onContactSupport = {}, onReportBug = {}) }
}
