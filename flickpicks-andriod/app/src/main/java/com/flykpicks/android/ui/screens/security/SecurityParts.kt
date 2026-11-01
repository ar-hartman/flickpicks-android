package com.flykpicks.android.ui.screens.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.flykpicks.android.ui.components.DecoCTAButton
import com.flykpicks.android.ui.components.DecoTextField
import com.flykpicks.android.ui.components.DecoTopBar
import com.flykpicks.android.ui.components.InlineError
import com.flykpicks.android.ui.components.MFAQRImage
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme
import com.flykpicks.android.ui.theme.FlykType

/** A password row of a grouped card, with a show/hide toggle (iOS `SecureField` in a form). */
@Composable
internal fun GroupedPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean = true,
    contentType: ContentType = ContentType.Password,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    this.contentDescription = placeholder
                    this.contentType = contentType
                },
            enabled = enabled,
            singleLine = true,
            textStyle = FlykType.Body.copy(color = FlykColors.Ink.copy(alpha = if (enabled) 1f else 0.5f)),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = imeAction),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
            cursorBrush = SolidColor(FlykColors.Brass),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = FlykType.Body, color = PlaceholderText)
                    field()
                }
            },
        )
        IconButton(onClick = { revealed = !revealed }) {
            Icon(
                if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = if (revealed) "Hide password" else "Show password",
                tint = FlykColors.Ink.copy(alpha = 0.45f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** iOS placeholderText, light mode. */
private val PlaceholderText = Color(0x4D3C3C43)

/** iOS `.orange` (systemOrange), which its security screens use for warnings. */
internal val WarningOrange = Color(0xFFFF9500)

/**
 * An authenticator secret to confirm (iOS's TOTP card and `RegeneratedTOTPSheet`): the QR code,
 * the secret in text, the full URI behind "Can't scan?", then a code from the app and Verify.
 */
@Composable
internal fun TOTPSecretPanel(state: TOTPVerificationState, onCodeChange: (String) -> Unit, onVerify: () -> Unit) {
    var showsUri by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Scan with your authenticator app:", style = FlykType.Footnote, color = FlykColors.InkMuted)
        MFAQRImage(state.qrCodeUri, Modifier.align(Alignment.CenterHorizontally))
        SelectionContainer {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Secret:", style = FlykType.Caption, color = FlykColors.InkMuted)
                Text(state.secret, style = FlykType.Caption.copy(fontFamily = FontFamily.Monospace), color = FlykColors.Ink)
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(4.dp)).clickable { showsUri = !showsUri }.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Can't scan? Use this code", style = FlykType.Caption, color = FlykColors.InkMuted)
            Icon(if (showsUri) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(16.dp))
        }
        AnimatedVisibility(showsUri) {
            SelectionContainer {
                Text(
                    state.qrCodeUri,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(FlykColors.Ink.copy(alpha = 0.05f)).padding(10.dp),
                    style = FlykType.Caption.copy(fontFamily = FontFamily.Monospace),
                    color = FlykColors.Ink,
                )
            }
        }
        DecoTextField(
            value = state.code,
            onValueChange = onCodeChange,
            placeholder = "6-digit code",
            leadingIcon = Icons.Outlined.Numbers,
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Done,
            onImeAction = onVerify,
            contentType = ContentType.SmsOtpCode,
            enabled = !state.isVerifying && !state.isExpired,
        )
        DecoCTAButton("Verify", onClick = onVerify, isLoading = state.isVerifying, isEnabled = state.canVerify || state.isVerifying)
        state.errorMessage?.let { InlineError(it) }
    }
}

/**
 * A new set of backup codes, shown once (iOS `BackupCodesSheet`): copy them, say they're saved,
 * then Done. It can't be dismissed before that, and its window is kept out of screenshots and
 * the recents thumbnail. Copied codes are marked sensitive, so the clipboard preview hides them.
 */
@Composable
fun BackupCodesDialog(codes: List<String>, warning: String, onDone: () -> Unit) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
            usePlatformDefaultWidth = false,
        ),
    ) {
        BackupCodesContent(codes, warning, onDone)
    }
}

@Composable
internal fun BackupCodesContent(codes: List<String>, warning: String, onDone: () -> Unit) {
    val context = LocalContext.current
    var copied by rememberSaveable { mutableStateOf(false) }
    var confirmed by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(FlykColors.Canvas).systemBarsPadding()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(
                "Backup codes",
                Modifier.align(Alignment.Center).semantics { heading() },
                style = FlykType.Headline,
                color = FlykColors.Ink,
            )
            TextButton(onClick = onDone, enabled = confirmed, modifier = Modifier.align(Alignment.CenterEnd)) {
                Text(
                    "Done",
                    style = FlykType.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = FlykColors.Brass.copy(alpha = if (confirmed) 1f else 0.4f),
                )
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(WarningOrange.copy(alpha = 0.12f)).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(18.dp))
                Text(warning, style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = WarningOrange)
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    codes.forEach { code ->
                        Text(
                            code,
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Gray.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            style = FlykType.Body.copy(fontFamily = FontFamily.Monospace),
                            color = FlykColors.Ink,
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    context.copySensitive("Backup codes", codes.joinToString("\n"))
                    copied = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (copied) "Copied" else "Copy all codes", style = FlykType.Subheadline.copy(fontWeight = FontWeight.SemiBold), color = FlykColors.Brass)
            }
            Row(
                Modifier.fillMaxWidth().clickable { confirmed = !confirmed }.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("I've saved my backup codes somewhere safe.", Modifier.weight(1f), style = FlykType.Subheadline, color = FlykColors.Ink)
                Switch(
                    checked = confirmed,
                    onCheckedChange = { confirmed = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = FlykColors.Brass),
                )
            }
            Text(
                "Each code can be used once if you lose access to your device.",
                style = FlykType.Caption,
                color = FlykColors.InkMuted,
                textAlign = TextAlign.Start,
            )
        }
    }
}

private fun Context.copySensitive(label: String, text: String) {
    val clip = ClipData.newPlainText(label, text).apply {
        // ClipDescription.EXTRA_IS_SENSITIVE from API 33; the same key is honored on 30–32.
        description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

@Preview(device = "spec:width=411dp,height=891dp")
@Composable
private fun BackupCodesPreview() {
    FlykPicksTheme {
        BackupCodesContent(listOf("7KQ2-M4XD", "9PLR-2WTE", "C3VN-8HJS", "F6TB-1QZA"), SecurityViewModel.SHOWN_ONCE, onDone = {})
    }
}
