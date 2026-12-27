package ru.ardcode.boostytv.core.ui.component

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.MaterialTheme
import coil.imageLoader
import coil.request.SuccessResult
import kotlinx.coroutines.delay
import ru.ardcode.boostytv.core.ui.image.imageRequest

/**
 * Large picture fading into the page on its left and bottom edges.
 *
 * It follows focus with a pause: running along a row must not start a download
 * and a full-size decode for every card it passes. The previous picture stays
 * until the next one is ready.
 */
@Composable
fun Backdrop(url: String?, width: Dp, modifier: Modifier = Modifier, settleMillis: Long = 260) {
    val page = MaterialTheme.colorScheme.background
    val shown = remoteBitmap(url, with(LocalDensity.current) { width.roundToPx() }, settleMillis)
    Box(
        modifier.drawWithCache {
            val side = Brush.horizontalGradient(
                0f to page, 0.3f to page.copy(alpha = 0.82f), 0.75f to page.copy(alpha = 0.12f), 1f to Color.Transparent)
            val bottom = Brush.verticalGradient(0.35f to Color.Transparent, 1f to page)
            // Keeps the buttons in the corner readable over a bright picture.
            val top = Brush.verticalGradient(0f to page.copy(alpha = 0.6f), 0.4f to Color.Transparent)
            onDrawWithContent {
                drawContent()
                drawRect(side)
                drawRect(bottom)
                drawRect(top)
            }
        },
    ) {
        Crossfade(shown, animationSpec = tween(320), label = "backdrop") { bitmap ->
            if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        }
    }
}

/** The last loaded picture; it stays until the next one is ready. */
@Composable
private fun remoteBitmap(url: String?, widthPx: Int, settleMillis: Long): ImageBitmap? {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, widthPx) {
        if (shown != null) delay(settleMillis)
        if (url.isNullOrBlank() || widthPx <= 0) {
            shown = null
            return@LaunchedEffect
        }
        val result = context.imageLoader.execute(imageRequest(context, url, widthPx))
        shown = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()
    }
    return shown
}
