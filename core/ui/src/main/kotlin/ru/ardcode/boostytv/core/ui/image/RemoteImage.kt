package ru.ardcode.boostytv.core.ui.image

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** A cropped remote picture, downloaded and decoded for the given [width]. */
@Composable
fun RemoteImage(url: String?, width: Dp, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val widthPx = with(LocalDensity.current) { width.roundToPx() }
    val request = remember(url, widthPx) { imageRequest(context, url, widthPx) }
    AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

internal fun imageRequest(context: android.content.Context, url: String, widthPx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(sizedImageUrl(url, widthPx))
        .size(widthPx, widthPx)
        .scale(coil.size.Scale.FIT)
        .build()
