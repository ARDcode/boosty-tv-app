package ru.ardcode.boostytv.core.ui.component

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.tv.material3.MaterialTheme
import coil.imageLoader
import coil.request.SuccessResult
import kotlinx.coroutines.delay
import ru.ardcode.boostytv.core.ui.image.imageRequest
import kotlin.math.roundToInt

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

/**
 * An author's cover across the top of the page, in its own proportions.
 *
 * Covers are thin banners, usually about 8:1. Cropped into a taller block one
 * would be enlarged many times over, so the height follows the picture up to
 * [maxHeight]. A small picture is not stretched past [MAX_UPSCALE] either: it
 * takes the right side and fades out towards the text.
 */
@Composable
fun CoverBanner(url: String?, maxHeight: Dp, modifier: Modifier = Modifier) {
    val page = MaterialTheme.colorScheme.background
    var widthPx by remember { mutableIntStateOf(0) }
    val cover = remoteBitmap(url, widthPx, settleMillis = 0)
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(cover) { if (cover != null) alpha.animateTo(1f, tween(280)) }
    Box(
        modifier.fillMaxWidth().height(maxHeight).onSizeChanged { widthPx = it.width }.drawWithCache {
            val place = cover?.let { placeCover(it.width, it.height, size.width, size.height) }
            val side = Brush.horizontalGradient(
                0f to page, 0.12f to page.copy(alpha = 0.86f), 0.6f to page.copy(alpha = 0.4f), 1f to page.copy(alpha = 0.22f),
                startX = place?.left ?: 0f, endX = size.width)
            val bottom = Brush.verticalGradient(
                0.4f to Color.Transparent, 1f to page, startY = 0f, endY = place?.height ?: size.height)
            onDrawBehind {
                if (cover == null || place == null) return@onDrawBehind
                val area = Size(size.width - place.left, place.height)
                drawImage(
                    cover,
                    srcOffset = IntOffset(0, place.srcTop), srcSize = IntSize(cover.width, place.srcHeight),
                    dstOffset = IntOffset(place.left.roundToInt(), 0),
                    dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt()),
                    alpha = alpha.value, filterQuality = FilterQuality.Medium,
                )
                // One pixel larger than the picture, or its last row shows through.
                drawRect(side, Offset(place.left, 0f), Size(area.width, area.height + 1f))
                drawRect(bottom, Offset(place.left, 0f), Size(area.width, area.height + 1f))
            }
        },
    )
}

internal data class CoverPlace(val left: Float, val height: Float, val srcTop: Int, val srcHeight: Int)

private const val MAX_UPSCALE = 2.2f

/** Where the picture goes at the top right of an area, and which of its rows are visible. */
internal fun placeCover(width: Int, height: Int, areaWidth: Float, areaHeight: Float): CoverPlace? {
    if (width <= 0 || height <= 0 || areaWidth <= 0f || areaHeight <= 0f) return null
    val scale = minOf(areaWidth / width, MAX_UPSCALE)
    val visible = minOf(height * scale, areaHeight)
    val srcHeight = (visible / scale).roundToInt().coerceIn(1, height)
    // Faces tend to be above the middle of a tall picture.
    return CoverPlace(areaWidth - width * scale, visible, ((height - srcHeight) * 0.35f).roundToInt(), srcHeight)
}
