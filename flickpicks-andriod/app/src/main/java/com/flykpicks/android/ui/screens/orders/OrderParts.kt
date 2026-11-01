package com.flykpicks.android.ui.screens.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.flykpicks.android.model.enums.DisputeStatus
import com.flykpicks.android.model.enums.OrderStatus
import com.flykpicks.android.ui.components.StatusBadge
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykType

// Pieces the order and dispute screens share, after the iOS views' own inline styles.

/** iOS's status colors (`OrderStatus.color`). */
internal val OrderStatus.color: Color
    get() = when (this) {
        OrderStatus.PENDING_PAYMENT -> FlykColors.Brass
        OrderStatus.PAYMENT_RECEIVED, OrderStatus.LABEL_CREATED, OrderStatus.SHIPPED -> FlykColors.Sapphire
        OrderStatus.DELIVERED, OrderStatus.COMPLETED -> FlykColors.Jade
        OrderStatus.CANCELED -> FlykColors.DangerRed
        OrderStatus.REFUNDED -> FlykColors.Ember
        OrderStatus.RETURNED, OrderStatus.DEFAULT -> FlykColors.InkMuted
    }

/** iOS's status colors (`DisputeListView.statusColor`). */
internal val DisputeStatus.color: Color
    get() = when (this) {
        DisputeStatus.OPEN -> FlykColors.Sapphire
        DisputeStatus.UNDER_REVIEW, DisputeStatus.ESCALATED -> FlykColors.Ember
        DisputeStatus.RESOLVED -> FlykColors.Jade
        DisputeStatus.DENIED -> FlykColors.DangerRed
    }

internal val CardShape = RoundedCornerShape(14.dp)

/** iOS's plain cards on these screens: cream, ink hairline, 14pt corners (not the Deco card's brass). */
internal fun Modifier.plainCard(): Modifier = this
    .clip(CardShape)
    .background(FlykColors.Surface)
    .border(1.dp, FlykColors.Ink.copy(alpha = 0.08f), CardShape)

/** A section's title: small bold brass capitals, letter-spaced. */
@Composable
internal fun CapsHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(),
        modifier,
        style = FlykType.Caption2.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
        color = FlykColors.Brass,
    )
}

/** A format or condition: ink text on a faint ink capsule. */
@Composable
internal fun Pill(text: String, modifier: Modifier = Modifier) {
    StatusBadge(text, FlykColors.Ink, modifier, background = FlykColors.Ink.copy(alpha = 0.08f))
}

/** An order's thumbnail. Orders have none yet (the server records no artwork), so callers skip a null URL as iOS does. */
@Composable
internal fun OrderThumbnail(url: String, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(6.dp))
            .background(FlykColors.Surface),
        contentScale = ContentScale.Crop,
    )
}
