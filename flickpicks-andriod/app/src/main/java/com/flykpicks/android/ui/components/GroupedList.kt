package com.flykpicks.android.ui.components

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykType

// The detail screens use iOS's grouped-list look: white cards of rows on a gray page (plan D27).
// The security screens put the same cards on the canvas, as iOS does there (plan D37).

/** A white card of rows on the grouped page. */
@Composable
fun GroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(cornerRadius)).background(FlykColors.GroupedCard),
        content = content,
    )
}

@Composable
fun GroupedDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = FlykColors.GroupedSeparator)
}

/**
 * A pushed screen of grouped cards on the canvas under the inline bar: iOS's inset grouped lists
 * over `DecoTheme.canvas` (plan D37). Security's screens, the wallet and the addresses use it.
 */
@Composable
fun GroupedPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(FlykColors.Canvas)) {
        DecoTopBar(title, onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 32.dp),
            content = content,
        )
    }
}

/**
 * A row's actions behind a "more" button (iOS puts them in swipe actions and context menus, which
 * Android doesn't show; plan D39). Each action is a label and what it does.
 */
@Composable
fun RowActionsMenu(contentDescription: String, actions: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = contentDescription, tint = FlykColors.InkMuted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

/** iOS grouped section header: small uppercase gray text above a card. */
@Composable
fun GroupedSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(),
        modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        style = FlykType.Footnote,
        color = FlykColors.GroupedSecondaryText,
    )
}

/** iOS grouped section footer: small gray text below a card. */
@Composable
fun GroupedSectionFooter(text: String, modifier: Modifier = Modifier, color: Color = FlykColors.GroupedSecondaryText) {
    Text(text, modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp), style = FlykType.Footnote, color = color)
}

/**
 * A row of a grouped card: an icon, a title, then [trailing]. With [onClick] it's tappable, and
 * unless [chevron] is false (an action rather than a screen) it ends in a chevron.
 */
@Composable
fun GroupedRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = FlykColors.Ink,
    iconTint: Color = FlykColors.Brass,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
        }
        Text(title, Modifier.weight(1f), style = FlykType.Body, color = tint)
        trailing()
        if (chevron) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = FlykColors.GroupedSecondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** A small capsule of text, tinted (iOS's status badges). */
@Composable
fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier, background: Color = color.copy(alpha = 0.15f)) {
    Text(
        text,
        modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = FlykType.Caption.copy(fontWeight = FontWeight.Medium),
        color = color,
    )
}

/**
 * Keeps this window out of screenshots, screen recordings and the recents thumbnail while it is
 * composed, for screens showing secrets (backup codes, an authenticator secret). Dialogs and
 * sheets are their own windows and set their own secure policy.
 */
@Composable
fun SecureWindow() {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
