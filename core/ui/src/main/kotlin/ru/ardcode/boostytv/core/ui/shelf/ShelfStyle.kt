package ru.ardcode.boostytv.core.ui.shelf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.ColorUtils
import ru.ardcode.boostytv.core.ui.R
import kotlin.math.roundToInt

/** Sizes, colours and texts of the cards, prepared once for a page. */
internal class ShelfStyle(private val context: Context) {
    private val metrics = context.resources.displayMetrics

    fun dp(value: Float): Float = value * metrics.density
    fun px(value: Float): Int = dp(value).roundToInt()
    private fun color(@ColorRes id: Int): Int = context.getColor(id)

    val page = color(R.color.boosty_background)
    val accent = color(R.color.boosty_accent)
    val onAccent = color(R.color.boosty_on_accent)
    val live = color(R.color.boosty_live)
    val text = color(R.color.boosty_text)
    val textDim = text.withAlpha(0.82f)
    val secondary = color(R.color.boosty_text_secondary)
    val surface = color(R.color.boosty_surface)
    val raised = color(R.color.boosty_surface_raised)

    /** Set once, before the first card is made. */
    var videoWidth = px(208f)
    val pictureHeight get() = videoWidth * 9 / 16
    val videoHeight get() = pictureHeight + px(8f + 56f)
    val authorWidth = px(96f)
    val avatar = px(80f)
    val authorHeight = px(80f + 24f)
    val corner = dp(12f)

    val title = Font(14f, 18f, 600)
    val detail = Font(12f, 16f, 400)
    val badge = Font(11f, 15f, 600)
    val pinned = Font(11f, 16f, 500)
    val onAir = Font(11f, 15f, 800)
    val onAirSmall = Font(9f, 12f, 800)
    val name = Font(12f, 16f, 500)
    val heading = Font(18f, 24f, 700)

    val play = icon(Icons.Default.PlayArrow, 36f)
    val lock = icon(Icons.Default.Lock, 12f)
    val check = icon(Icons.Default.Check, 12f)
    val more = icon(Icons.AutoMirrored.Filled.ArrowForward, 26f)

    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        color = Color.WHITE
    }

    /** Makes the progress readable on a bright picture. */
    val shade by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, pictureHeight / 2f, 0f, pictureHeight.toFloat(),
                Color.TRANSPARENT, Color.BLACK.withAlpha(0.8f), Shader.TileMode.CLAMP)
        }
    }

    /** A text style. [size] and [line] are in sp, as everywhere else in the app. */
    inner class Font(size: Float, line: Float, weight: Int) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = sp(size)
            typeface = typeface(weight)
            letterSpacing = 0.5f / size
        }
        val lineHeight = sp(line)
        private val leading = lineHeight - (paint.descent() - paint.ascent())
        val baseline = leading / 2 - paint.ascent()

        private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics)

        fun line(text: String, maxWidth: Float = Float.MAX_VALUE) = Line(this, text, maxWidth)

        fun block(text: String, width: Int, lines: Int) = Block(
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setIncludePad(false).setLineSpacing(leading, 1f)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build(),
            this, leading / 2)
    }

    private fun typeface(weight: Int): Typeface = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> Typeface.create(Typeface.DEFAULT, weight, false)
        weight >= 600 -> Typeface.DEFAULT_BOLD
        weight == 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.DEFAULT
    }

    private fun icon(vector: ImageVector, size: Float): Icon {
        val side = dp(size)
        val path = Path()
        vector.root.forEach { if (it is VectorPath) path.addPath(it.pathData.toPath().asAndroidPath()) }
        path.transform(Matrix().apply { setScale(side / vector.viewportWidth, side / vector.viewportHeight) })
        return Icon(path, side)
    }

    class Icon(val path: Path, val side: Float)
}

@ColorInt
internal fun Int.withAlpha(alpha: Float): Int = ColorUtils.setAlphaComponent(this, (alpha * 255).roundToInt())

/** A single line, cut with an ellipsis when it is too long. */
internal class Line(private val font: ShelfStyle.Font, full: String, maxWidth: Float) {
    private val shown: String
    val width: Float

    init {
        val whole = font.paint.measureText(full)
        shown = if (whole <= maxWidth) full
            else TextUtils.ellipsize(full, font.paint, maxWidth, TextUtils.TruncateAt.END).toString()
        width = if (whole <= maxWidth) whole else font.paint.measureText(shown)
    }

    val height: Float get() = font.lineHeight

    fun draw(canvas: Canvas, x: Float, y: Float, color: Int) {
        font.paint.color = color
        canvas.drawText(shown, x, y + font.baseline, font.paint)
    }
}

/** Several lines. */
internal class Block(private val layout: StaticLayout, private val font: ShelfStyle.Font, private val offset: Float) {
    val height: Float get() = font.lineHeight * layout.lineCount

    fun draw(canvas: Canvas, x: Float, y: Float, color: Int) {
        font.paint.color = color
        canvas.save()
        canvas.translate(x, y + offset)
        layout.draw(canvas)
        canvas.restore()
    }
}

/** A label on a picture: an optional icon or dot and a text on a rounded plate. */
internal class Badge(
    private val style: ShelfStyle,
    val label: String,
    font: ShelfStyle.Font = style.badge,
    private val plate: Int = PLATE,
    private val color: Int = Color.WHITE,
    private val icon: ShelfStyle.Icon? = null,
    private val dot: Float = 0f,
    private val radius: Float = style.dp(5f),
    private val padX: Float = style.dp(6f),
    private val padY: Float = style.dp(2f),
) {
    private val line = font.line(label)
    private val mark = (icon?.side ?: dot).let { if (it > 0) it + style.dp(if (icon != null) 4f else 5f) else 0f }
    val width = line.width + mark + padX * 2
    val height = line.height + padY * 2

    fun draw(canvas: Canvas, x: Float, y: Float) {
        val round = minOf(radius, height / 2)
        style.fill.color = plate
        canvas.drawRoundRect(x, y, x + width, y + height, round, round, style.fill)
        if (icon != null) canvas.drawIcon(style, icon, x + padX, y + (height - icon.side) / 2, color)
        else if (dot > 0) {
            style.fill.color = color
            canvas.drawCircle(x + padX + dot / 2, y + height / 2, dot / 2, style.fill)
        }
        line.draw(canvas, x + padX + mark, y + padY, color)
    }

    companion object {
        private val PLATE = Color.BLACK.withAlpha(0.78f)

        fun onAir(style: ShelfStyle, isSmall: Boolean = false) =
            if (isSmall) Badge(style, "LIVE", style.onAirSmall, style.live, dot = style.dp(5f), radius = style.dp(50f), padY = style.dp(1f))
            else Badge(style, "В ЭФИРЕ", style.onAir, style.live, dot = style.dp(6f), radius = style.dp(4f), padX = style.dp(7f))
    }
}

internal fun Canvas.drawIcon(style: ShelfStyle, icon: ShelfStyle.Icon, x: Float, y: Float, color: Int) {
    style.fill.color = color
    save()
    translate(x, y)
    drawPath(icon.path, style.fill)
    restore()
}
