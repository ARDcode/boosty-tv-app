package ru.ardcode.boostytv.core.ui.shelf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import ru.ardcode.boostytv.core.ui.Motion
import ru.ardcode.boostytv.core.ui.component.VideoItem

private const val FOCUSED_SCALE = 1.06f

/**
 * A card that draws itself. Focus redraws it once and enlarges its layer; while
 * the page scrolls it is not drawn at all.
 */
@SuppressLint("ViewConstructor")
internal abstract class CardView(context: Context, protected val style: ShelfStyle) : View(context) {
    var card: ShelfCard? = null
        private set

    init {
        isFocusable = true
        // After a touch or with an air mouse there would be no focus otherwise.
        isFocusableInTouchMode = true
        isClickable = true
        isSoundEffectsEnabled = false
        // A finished picture in the memory of the graphics chip: scrolling and the
        // focus only move it, without drawing its texts and shapes in every frame.
        setLayerType(LAYER_TYPE_HARDWARE, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
    }

    protected abstract val label: String

    open fun bind(card: ShelfCard) {
        this.card = card
        invalidate()
    }

    /** Back to the pool: nothing of the old card may show up on the next one. */
    open fun recycle() {
        card = null
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
        val scale = if (gainFocus) FOCUSED_SCALE else 1f
        if (Motion.isReduced) {
            scaleX = scale
            scaleY = scale
        } else animate().scaleX(scale).scaleY(scale).duration = 160
    }

    /** One click opens the card, although it takes focus with the same click. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP || !isPressed || isFocused) return super.onTouchEvent(event)
        isPressed = false
        requestFocus()
        return performClick()
    }

    override fun hasOverlappingRendering() = false

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.text = label
    }

    protected fun drawFrame(canvas: Canvas, left: Float, width: Float, height: Float, radius: Float) {
        val half = style.frame.strokeWidth / 2
        canvas.drawRoundRect(left + half, half, left + width - half, height - half, radius - half, radius - half, style.frame)
    }
}

/**
 * The picture carries the focus frame; the title and the date sit on the page
 * below it. A broadcast has no date: it says whose it is and for how long it
 * has been on air.
 */
internal class VideoCardView(context: Context, style: ShelfStyle) : CardView(context, style) {
    private val image = CardImage(this)
    private var item: VideoItem? = null
    private var title: Block? = null
    private var detail: Line? = null
    private var state: Badge? = null
    private var finished: Badge? = null
    private var corner: Badge? = null

    override val label: String get() = item?.let { item ->
        listOfNotNull(item.title, detailOf(item), finished?.label, state?.label, corner?.label)
            .filter { it.isNotEmpty() }.joinToString(", ")
    }.orEmpty()

    private fun detailOf(item: VideoItem): String {
        val live = item.live ?: return item.date
        val showAuthor = (card as? ShelfCard.Video)?.showAuthor == true
        return listOf(if (showAuthor) item.author else "", live.elapsed).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    override fun bind(card: ShelfCard) {
        super.bind(card)
        val item = (card as ShelfCard.Video).item
        this.item = item
        val width = style.videoWidth - style.px(4f)
        title = style.title.block(item.title, width, lines = 2)
        detail = style.detail.line(detailOf(item), width.toFloat())
        state = when (item.state) {
            VideoItem.State.Locked -> Badge(style, "По подписке", icon = style.lock)
            VideoItem.State.Processing -> Badge(style, "Обрабатывается")
            VideoItem.State.Ready -> (item.live?.viewers ?: item.duration).takeIf { it.isNotEmpty() }?.let { Badge(style, it) }
        }
        // A locked card has no room for a second label, and the lock matters more.
        finished = if (item.isFinished && item.state == VideoItem.State.Ready)
            Badge(style, "Просмотрено", icon = style.check) else null
        corner = when {
            item.live != null -> Badge.onAir(style)
            item.isPinned -> Badge(style, "Закреплено", style.pinned, style.accent, style.onAccent)
            else -> null
        }
        image.show(item.imageUrl, style.videoWidth, style.pictureHeight)
    }

    override fun recycle() {
        super.recycle()
        image.clear()
    }

    override fun onDraw(canvas: Canvas) {
        val item = item ?: return
        val width = style.videoWidth.toFloat()
        val height = style.pictureHeight.toFloat()
        val round = style.corner
        val fill = style.fill
        if (!image.isOpaque) {
            fill.color = style.raised
            canvas.drawRoundRect(0f, 0f, width, height, round, round, fill)
            val icon = style.play
            canvas.drawIcon(style, icon, (width - icon.side) / 2, (height - icon.side) / 2, style.secondary.withAlpha(0.35f))
        }
        image.drawRounded(canvas, width, height, round)
        if (finished != null && !isFocused) {
            fill.color = Color.BLACK.withAlpha(0.5f)
            canvas.drawRoundRect(0f, 0f, width, height, round, round, fill)
        }

        val margin = style.dp(8f)
        val bottom = height - margin
        var lift = 0f
        if (item.progress > 0f) {
            canvas.drawRoundRect(0f, 0f, width, height, round, round, style.shade)
            // Kept off the edge, where the rounded corners and the focus frame would hide it.
            val bar = style.dp(6f)
            val length = width - margin * 2
            fill.color = Color.WHITE.withAlpha(0.4f)
            canvas.drawRoundRect(margin, bottom - bar, margin + length, bottom, bar / 2, bar / 2, fill)
            fill.color = style.accent
            canvas.drawRoundRect(margin, bottom - bar, margin + length * item.progress.coerceIn(0.04f, 1f), bottom,
                bar / 2, bar / 2, fill)
            lift = bar + style.dp(6f)
        }
        finished?.let { it.draw(canvas, margin, bottom - it.height) }
        state?.let { it.draw(canvas, width - margin - it.width, bottom - lift - it.height) }
        corner?.draw(canvas, margin, margin)
        if (isFocused) drawFrame(canvas, 0f, width, height, round)

        val left = style.dp(2f)
        val top = height + margin
        title?.let {
            it.draw(canvas, left, top, if (isFocused) style.text else style.textDim)
            detail?.draw(canvas, left, top + it.height + style.dp(3f), style.secondary.withAlpha(0.8f))
        }
    }
}

internal class AuthorCardView(context: Context, style: ShelfStyle) : CardView(context, style) {
    private val avatar = AvatarImage(this, style, style.avatar)
    private var name: Line? = null
    private var live: Badge? = null
    override val label: String get() = (card as? ShelfCard.Author)?.let { if (it.isLive) "${it.name}, LIVE" else it.name }.orEmpty()

    override fun bind(card: ShelfCard) {
        super.bind(card)
        val author = card as ShelfCard.Author
        avatar.show(author.name, author.avatarUrl)
        name = style.name.line(author.name, style.authorWidth.toFloat())
        live = if (author.isLive) Badge.onAir(style, isSmall = true) else null
    }

    override fun recycle() {
        super.recycle()
        avatar.clear()
    }

    override fun onDraw(canvas: Canvas) {
        val side = style.avatar.toFloat()
        val left = (width - side) / 2
        canvas.save()
        canvas.translate(left, 0f)
        avatar.draw(canvas)
        canvas.restore()
        if (isFocused) drawFrame(canvas, left, side, side, side / 2)
        live?.let { it.draw(canvas, (width - it.width) / 2, side - it.height + style.dp(4f)) }
        name?.let { it.draw(canvas, (width - it.width) / 2, side + style.dp(8f), if (isFocused) style.text else style.secondary) }
    }
}

/** Leads from an author's row to their page. */
internal class MoreCardView(context: Context, style: ShelfStyle) : CardView(context, style) {
    private val font = style.Font(14f, 20f, 600)
    private var text: Line? = null
    override val label: String get() = (card as? ShelfCard.More)?.text.orEmpty()

    override fun bind(card: ShelfCard) {
        super.bind(card)
        text = font.line((card as ShelfCard.More).text, style.videoWidth.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val width = style.videoWidth.toFloat()
        val height = style.pictureHeight.toFloat()
        val text = text ?: return
        style.fill.color = if (isFocused) style.raised else style.surface
        canvas.drawRoundRect(0f, 0f, width, height, style.corner, style.corner, style.fill)
        val icon = style.more
        val gap = style.dp(8f)
        val top = (height - icon.side - gap - text.height) / 2
        canvas.drawIcon(style, icon, (width - icon.side) / 2, top, style.accent)
        text.draw(canvas, (width - text.width) / 2, top + icon.side + gap, style.text)
        if (isFocused) drawFrame(canvas, 0f, width, height, style.corner)
    }
}

/** The outline of a card that is still loading. */
internal class LoadingCardView(context: Context, style: ShelfStyle) : CardView(context, style) {
    override val label: String get() = "Загружаем видео"

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
    }

    override fun onDraw(canvas: Canvas) {
        val width = style.videoWidth.toFloat()
        val height = style.pictureHeight.toFloat()
        style.fill.color = style.raised
        canvas.drawRoundRect(0f, 0f, width, height, style.corner, style.corner, style.fill)
        val round = style.dp(6f)
        val first = height + style.dp(8f)
        canvas.drawRoundRect(0f, first, width * 0.9f, first + style.dp(14f), round, round, style.fill)
        val second = first + style.dp(22f)
        canvas.drawRoundRect(0f, second, width * 0.55f, second + style.dp(12f), round, round, style.fill)
    }
}
