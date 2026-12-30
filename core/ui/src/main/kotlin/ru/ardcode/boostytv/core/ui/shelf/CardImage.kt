package ru.ardcode.boostytv.core.ui.shelf

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.view.View
import coil.imageLoader
import coil.request.Disposable
import ru.ardcode.boostytv.core.ui.Motion
import ru.ardcode.boostytv.core.ui.image.imageRequest

/**
 * A remote picture of a card, cropped to its place. It is used as paint, so the
 * corners are rounded by the shape it fills and need no clipping.
 */
internal class CardImage(private val view: View) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var url: String? = null
    private var load: Disposable? = null
    private var fade: ValueAnimator? = null

    /** False while something of the background is still visible. */
    val isOpaque: Boolean get() = paint.shader != null && paint.alpha == 255

    fun show(url: String?, width: Int, height: Int) {
        if (url == this.url) return
        clear()
        this.url = url
        if (url.isNullOrBlank()) return
        // A picture that is in memory arrives before enqueue returns.
        var isInMemory = true
        val request = imageRequest(view.context, url, width).newBuilder()
            .target(onSuccess = { set((it as? BitmapDrawable)?.bitmap, width, height, appear = !isInMemory) })
            .build()
        load = view.context.imageLoader.enqueue(request)
        isInMemory = false
    }

    private fun set(bitmap: Bitmap?, width: Int, height: Int, appear: Boolean) {
        bitmap ?: return
        val scale = maxOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate((width - bitmap.width * scale) / 2, (height - bitmap.height * scale) / 2)
            })
        }
        if (appear && !Motion.isReduced) {
            fade = ValueAnimator.ofInt(0, 255).apply {
                duration = 150
                addUpdateListener {
                    paint.alpha = it.animatedValue as Int
                    view.invalidate()
                }
                start()
            }
        }
        view.invalidate()
    }

    fun clear() {
        load?.dispose()
        load = null
        fade?.cancel()
        fade = null
        url = null
        paint.shader = null
        paint.alpha = 255
    }

    fun drawRounded(canvas: Canvas, width: Float, height: Float, radius: Float) {
        if (paint.shader != null) canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
    }

    fun drawCircle(canvas: Canvas, radius: Float) {
        if (paint.shader != null) canvas.drawCircle(radius, radius, radius, paint)
    }
}

/** The author's picture. Until it has loaded, the first letter of the name. */
internal class AvatarImage(view: View, private val style: ShelfStyle, private val side: Int) {
    private val image = CardImage(view)
    private val font = style.Font(side / style.dp(1f) * 0.42f, side / style.dp(1f) * 0.5f, 700)
    private var letter: Line? = null

    fun show(name: String, url: String?) {
        letter = font.line(name.trim().take(1).uppercase())
        image.show(url, side, side)
    }

    fun clear() = image.clear()

    fun draw(canvas: Canvas) {
        val radius = side / 2f
        if (!image.isOpaque) {
            style.fill.color = style.raised
            canvas.drawCircle(radius, radius, radius, style.fill)
            letter?.let { it.draw(canvas, radius - it.width / 2, radius - it.height / 2, style.accent) }
        }
        image.drawCircle(canvas, radius)
    }
}
