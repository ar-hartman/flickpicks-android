package com.flykpicks.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.flykpicks.android.image.CatalogImageNetworkClient
import com.flykpicks.android.image.catalogImageRetries
import com.flykpicks.android.ui.theme.DS
import com.flykpicks.android.ui.theme.FlykColors
import com.flykpicks.android.ui.theme.FlykPicksTheme

/**
 * A title's poster, cropped to fill the space the [modifier] gives it (iOS `AsyncPosterImage`,
 * blueprint §11.10). Loads [posterUrl], the absolute CDN URL the server sends, with no token.
 *
 * While loading it shows the gradient placeholder with a spinner; with nothing to load, or on
 * failure, the placeholder alone. A poster not on the CDN yet (403) is retried per
 * [CatalogImageNetworkClient], and after that the next time the poster appears.
 */
@Composable
fun AsyncPosterImage(
    posterUrl: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val url = posterUrl?.takeIf { it.isNotBlank() }
    Box(modifier.clipToBounds()) {
        if (url == null || LocalInspectionMode.current) {
            PosterPlaceholder(loading = false, Modifier.matchParentSize())
        } else {
            var state by remember(url) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
            val context = LocalPlatformContext.current
            val request = remember(url) {
                ImageRequest.Builder(context)
                    .data(url)
                    .catalogImageRetries()
                    .build()
            }
            if (state !is AsyncImagePainter.State.Success) {
                PosterPlaceholder(loading = state is AsyncImagePainter.State.Loading, Modifier.matchParentSize())
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                onState = { state = it },
            )
        }
    }
}

/**
 * Cream-to-jewel gradient with a brass film icon; [loading] adds a spinner. The cream base keeps
 * it opaque: on iOS the gradient's translucent stops sit over the cream row, and a poster's drop
 * shadow must not show through.
 */
@Composable
internal fun PosterPlaceholder(loading: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(FlykColors.Canvas)
            .background(
                Brush.linearGradient(
                    listOf(FlykColors.Canvas, FlykColors.Sapphire.copy(alpha = 0.15f), FlykColors.Jade.copy(alpha = 0.10f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Theaters, contentDescription = null, tint = FlykColors.Brass, modifier = Modifier.size(36.dp))
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), color = FlykColors.InkMuted, strokeWidth = 2.dp)
        }
    }
}

@Preview
@Composable
private fun PosterPlaceholderPreview() {
    FlykPicksTheme {
        PosterPlaceholder(loading = true, Modifier.width(DS.PosterWidthLarge).aspectRatio(2f / 3f))
    }
}
