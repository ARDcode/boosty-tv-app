package ru.ardcode.boostytv.core.ui.shelf

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import coil.imageLoader
import coil.request.Disposable
import coil.size.Size
import coil.transform.Transformation
import ru.ardcode.boostytv.core.ui.Motion
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.image.imageRequest

private const val TEXT_SETTLE_MS = 90L
private const val PICTURE_SETTLE_MS = 260L

/**
 * The top of the page: the focused video in full, as its own title is cut to
 * two short lines, over its picture.
 *
 * Both follow focus with a pause. Running along a row must not lay out every
 * title it passes, let alone download and decode a large picture for it.
 */
class HeroView(context: Context) : View(context) {
    private val style = ShelfStyle(context)
    private val author = style.Font(14f, 18f, 600)
    private val title = style.Font(28f, 34f, 700)
    private val details = style.Font(14f, 18f, 400)

    private val pictureWidth = style.px(560f)
    private val pictureHeight = style.px(276f)
    private val left = style.dp(48f)
    private val textBottom = style.dp(214f)

    /** The described video. */
    var item: VideoItem? = null
        private set
    private var authorLine: Line? = null
    private var titleBlock: Block? = null
    private var detailLine: Line? = null
    private var live: Badge? = null

    private val fade = FadeIntoPage(pictureWidth, pictureHeight, style.page)
    private val paint = Paint()
    private var shown: Bitmap? = null
    private var previous: Bitmap? = null
    private var url: String? = null
    private var load: Disposable? = null
    private var change: ValueAnimator? = null
    private val showText = Runnable { layoutText() }
    private val showPicture = Runnable { loadPicture() }

    fun show(new: VideoItem?) {
        if (new == item) return
        val isFirst = item == null
        item = new
        removeCallbacks(showText)
        if (isFirst) layoutText() else postDelayed(showText, TEXT_SETTLE_MS)
        if (new?.imageUrl == url) return
        url = new?.imageUrl
        removeCallbacks(showPicture)
        load?.dispose()
        if (isFirst) loadPicture() else postDelayed(showPicture, PICTURE_SETTLE_MS)
    }

    private fun layoutText() {
        val item = item
        val width = style.px(470f)
        authorLine = item?.let { author.line(it.author, width.toFloat()) }
        titleBlock = item?.let { title.block(it.title, width, lines = 2) }
        detailLine = item?.let { details.line(it.details(), width.toFloat()) }
        live = if (item?.live != null) Badge.onAir(style) else null
        invalidate()
    }

    private fun VideoItem.details() = listOf(
        date, duration,
        live?.elapsed.orEmpty().replaceFirstChar { it.uppercase() }, live?.viewers.orEmpty(),
        when (state) {
            VideoItem.State.Locked -> "Доступно по подписке"
            VideoItem.State.Processing -> "Видео обрабатывается"
            VideoItem.State.Ready -> ""
        },
    ).filter { it.isNotEmpty() }.joinToString("  ·  ")

    private fun loadPicture() {
        val url = url
        if (url.isNullOrBlank()) return setPicture(null)
        val request = imageRequest(context, url, pictureWidth).newBuilder()
            .transformations(fade)
            // 65 thousand colours would show as stripes in the dark part.
            .allowRgb565(false)
            // The previous picture stays until the next one is ready.
            .target(onSuccess = { setPicture((it as? BitmapDrawable)?.bitmap) }, onError = { setPicture(null) })
            .build()
        load = context.imageLoader.enqueue(request)
    }

    private fun setPicture(new: Bitmap?) {
        change?.cancel()
        previous = if (Motion.isReduced) null else shown
        shown = new
        paint.alpha = 255
        if (!Motion.isReduced && isLaidOut) {
            paint.alpha = 0
            change = ValueAnimator.ofInt(0, 255).apply {
                duration = 320
                addUpdateListener {
                    paint.alpha = it.animatedValue as Int
                    if (paint.alpha == 255) previous = null
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = (width - pictureWidth).toFloat()
        previous?.let { canvas.drawBitmap(it, x, 0f, null) }
        shown?.let { canvas.drawBitmap(it, x, 0f, paint) }

        val gap = style.dp(8f)
        var y = textBottom
        detailLine?.let {
            if (item?.details().isNullOrEmpty()) return@let
            y -= it.height
            it.draw(canvas, left, y, style.secondary)
            y -= gap
        }
        titleBlock?.let {
            y -= it.height
            it.draw(canvas, left, y, style.text)
            y -= gap
        }
        authorLine?.let {
            y -= it.height
            val badge = live
            badge?.draw(canvas, left, y + (it.height - badge.height) / 2)
            it.draw(canvas, left + if (badge != null) badge.width + style.dp(10f) else 0f, y, style.accent)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(showText)
        removeCallbacks(showPicture)
        load?.dispose()
        change?.cancel()
    }

    override fun hasOverlappingRendering() = false

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.text = item?.let { listOf(it.author, it.title, it.details()).filter(String::isNotEmpty).joinToString(", ") }
    }
}

/**
 * Paints the shades into the picture, once and off the main thread. Drawn over
 * it they were three more layers for the graphics chip in every frame.
 */
private class FadeIntoPage(private val width: Int, private val height: Int, private val page: Int) : Transformation {
    override val cacheKey = "fade:$width:$height:$page"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(page)
        val scale = maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
        // Fills the place and is cut at the bottom, where it is darkest anyway.
        canvas.drawBitmap(input, Matrix().apply {
            setScale(scale, scale)
            postTranslate((width - input.width * scale) / 2, 0f)
        }, Paint(Paint.FILTER_BITMAP_FLAG))
        val right = width.toFloat()
        val bottom = height.toFloat()
        canvas.shade(right, 0f, 0f to 1f, 0.3f to 0.82f, 0.75f to 0.12f, 1f to 0f)
        canvas.shade(0f, bottom, 0.35f to 0f, 1f to 1f)
        // Keeps the buttons in the corner readable over a bright picture.
        canvas.shade(0f, bottom, 0f to 0.6f, 0.4f to 0f)
        result.setHasAlpha(false)
        return result
    }

    /** The page's colour from the top left corner towards ([x], [y]): position to opacity. */
    private fun Canvas.shade(x: Float, y: Float, vararg stops: Pair<Float, Float>) {
        val paint = Paint(Paint.DITHER_FLAG)
        paint.shader = LinearGradient(0f, 0f, x, y,
            IntArray(stops.size) { page.withAlpha(stops[it].second) },
            FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)
        drawPaint(paint)
    }
}
