package ru.ardcode.boostytv.core.ui.shelf

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.SparseArray
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.core.util.forEach
import androidx.core.util.size
import ru.ardcode.boostytv.core.ui.Motion

private const val SCROLL_MS = 220L

/** The remote has rested: views that are out of sight can go and the next ones be prepared. */
private const val SETTLED_MS = 300L

/**
 * Rows of cards moved with a remote. The focused card stays in one place and
 * the content moves under it.
 *
 * Made of plain views on purpose. An app installed from a file is not compiled
 * by Android, and the interpreter spent up to a second on every step of a list
 * built with Compose on the processor of a cheap TV. Here a step creates the
 * few cards that come into sight; the movement itself is done by the system,
 * which shifts layers that are already drawn.
 */
@SuppressLint("ViewConstructor")
class ShelvesView(
    context: Context,
    /**
     * Makes the rows a grid that fills the width with this many cards. Focus goes
     * on in the same column; other rows start over at their first card.
     */
    private val columns: Int? = null,
) : ViewGroup(context) {
    private val style = ShelfStyle(context)
    private val isGrid = columns != null

    /** Where the row with focus begins, from the top of this view. */
    var pinTop = 0
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    var onFocused: (Shelf, ShelfCard) -> Unit = { _, _ -> }
    var onClick: (Shelf, ShelfCard) -> Unit = { _, _ -> }
    /** Up was pressed in the first row. */
    var onExitUp: () -> Unit = {}
    /** How far the first row has moved up from its place, in pixels. */
    var onScroll: ((Float) -> Unit)? = null

    private val gapY = style.px(if (isGrid) 24f else 22f)
    private val videoGap = style.px(18f)
    private val authorGap = style.px(14f)
    private val sidePadding = style.px(48f)
    private val titleHeight = style.px(28f)
    private val titleGap = style.px(12f)

    private var shelves: List<Shelf> = emptyList()
    private var tops = IntArray(0)
    private var row = 0
    private val rows = SparseArray<RowView>()
    private val spareRows = ArrayList<RowView>()
    private val spareCards = HashMap<Class<*>, ArrayList<CardView>>()
    private val content = Layer(context)
    private val easing = DecelerateInterpolator(1.6f)
    private val settling = Runnable { settle() }

    /** Focus is asked for before there is a card to give it to. */
    private var wantsFocus = false

    init {
        clipChildren = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        isMotionEventSplittingEnabled = false
        addView(content)
    }

    val focusedShelf: Shelf? get() = shelves.getOrNull(row)
    private val column: Int get() = rows[row]?.column ?: pendingColumn
    val focusedCard: ShelfCard? get() = focusedShelf?.cards?.getOrNull(column)

    /**
     * Shows [new]. Focus stays on its card by name: rows and cards may have
     * appeared in front of it. [startAt] is a place to go to instead.
     */
    fun submit(new: List<Shelf>, startAt: Pair<String, String>? = null) {
        if (new === shelves && startAt == null) return
        // Nobody has chosen the first card yet: what comes first now is shown first.
        val isUntouched = row == 0 && column == 0 && !hasFocus()
        val cardKey = startAt?.second ?: focusedCard?.key?.takeIf { !isUntouched }
        val shelfId = startAt?.first ?: when {
            isUntouched -> null
            // Cards of a grid move on to other rows when some appear in front of them.
            isGrid -> new.firstOrNull { shelf -> shelf.cards.any { it.key == cardKey } }?.id
            else -> focusedShelf?.id
        }
        val previousRow = row
        val previousColumn = column
        shelves = new

        row = new.indexOfFirst { it.id == shelfId }.takeIf { it >= 0 }
            ?: previousRow.coerceIn(0, (new.size - 1).coerceAtLeast(0))
        if (row > 0 && new[row].isLoading) row--
        val column = new.getOrNull(row)?.cards?.indexOfFirst { it.key == cardKey }?.takeIf { it >= 0 }
            ?: if (startAt == null && new.getOrNull(row)?.id == shelfId) previousColumn else 0
        rebuild(column)
    }

    private fun heightOf(shelf: Shelf): Int = titleSpace(shelf) + cardHeight(shelf)
    private fun titleSpace(shelf: Shelf) = if (shelf.title.isEmpty()) 0 else titleHeight + titleGap
    private fun cardHeight(shelf: Shelf) = if (shelf.cards.firstOrNull() is ShelfCard.Author) style.authorHeight else style.videoHeight
    private fun cardWidth(shelf: Shelf) = if (shelf.cards.firstOrNull() is ShelfCard.Author) style.authorWidth else style.videoWidth
    private fun cardGap(shelf: Shelf) = if (shelf.cards.firstOrNull() is ShelfCard.Author) authorGap else videoGap

    /** Puts everything in its place at once, reusing the rows and cards that remain. */
    private fun rebuild(column: Int = this.column) {
        if (width == 0 || shelves.isEmpty()) {
            pendingColumn = column
            return
        }
        tops = IntArray(shelves.size + 1)
        for (i in shelves.indices) tops[i + 1] = tops[i] + heightOf(shelves[i]) + gapY
        val hadFocus = hasFocus() || wantsFocus
        val target = scrollOf(row)
        // Rows that arrive at the end must not interrupt the movement on the page.
        val isMoving = isScrolling && target == scrollTarget
        if (!isMoving) stopScrolling()
        content.layout(0, 0, width, tops.last() + height)
        val byId = HashMap<String, RowView>()
        rows.forEach { _, view -> view.shelf?.let { byId[it.id] = view } }
        rows.clear()
        rowsIn(if (isMoving) -content.translationY else target, target).forEach { index ->
            val view = byId.remove(shelves[index].id) ?: newRow()
            rows.put(index, view)
            view.bind(shelves[index], if (index == row) column else 0)
            view.place(index)
        }
        if (!isMoving) {
            content.translationY = -target
            onScroll?.invoke(target - scrollOf(0))
        }
        // Only now: taking a card with focus away would send the focus elsewhere.
        if (hadFocus) focusCard()
        leaving.forEach(::releaseCard)
        leaving.clear()
        byId.values.forEach(::release)
        scheduleSettle()
    }

    /** For the time before there are rows. */
    private var pendingColumn = 0

    /** Cards that a new version of their row no longer has. */
    private val leaving = ArrayList<CardView>()

    /** The scroll position at which [index] is at [pinTop]. */
    private fun scrollOf(index: Int): Float = ((tops.getOrNull(index) ?: 0) - pinTop).toFloat()

    /** Rows seen while the content moves between two positions. */
    private fun rowsIn(from: Float, to: Float): IntRange {
        val top = minOf(from, to)
        val bottom = maxOf(from, to) + height
        var first = 0
        while (first < shelves.size && tops[first + 1] - gapY <= top) first++
        var last = first
        while (last < shelves.size && tops[last] < bottom) last++
        return first until last
    }

    private fun newRow(): RowView = (spareRows.removeLastOrNull() ?: RowView(context)).also(content::attach)

    private fun release(view: RowView) {
        content.detach(view)
        view.recycle()
        spareRows += view
    }

    /** Moves focus to a card, creating what comes into sight on the way. */
    private fun moveTo(newRow: Int, newColumn: Int) {
        val old = rows[row]
        val from = -content.translationY
        val to = scrollOf(newRow)
        val changesRow = newRow != row
        row = newRow
        if (changesRow) {
            val range = rowsIn(from, to)
            range.forEach { if (rows[it] == null) addRow(it) }
            // One more on each side stays, as it was prepared in advance.
            removeRowsOutside(range.first - 1..range.last + 1)
        }
        rows[row]?.scrollTo(newColumn, isAnimated = !changesRow)
        focusCard()
        if (changesRow) {
            if (!isGrid) old?.scrollTo(0, isAnimated = false)
            scrollContent(from, to)
        }
        scheduleSettle()
    }

    private var scrollTarget = 0f
    private var isScrolling = false

    private fun stopScrolling() {
        content.animate().cancel()
        isScrolling = false
    }

    private fun scrollContent(from: Float, to: Float) {
        val origin = scrollOf(0)
        stopScrolling()
        if (Motion.isReduced) {
            content.translationY = -to
            onScroll?.invoke(to - origin)
            return
        }
        // Whatever moves along is out of sight as soon as the first row is.
        val follower = onScroll?.takeIf { minOf(from, to) - origin < height }?.let { onScroll ->
            ValueAnimator.AnimatorUpdateListener { onScroll(-content.translationY - origin) }
        }
        scrollTarget = to
        isScrolling = true
        content.animate().translationY(-to).setDuration(SCROLL_MS).setInterpolator(easing).setUpdateListener(follower)
            .withEndAction { isScrolling = false }
    }

    private fun addRow(index: Int) {
        val view = newRow()
        rows.put(index, view)
        view.bind(shelves[index], 0)
        view.place(index)
    }

    private fun removeRowsOutside(range: IntRange) {
        for (i in rows.size - 1 downTo 0) {
            val index = rows.keyAt(i)
            if (index in range || index == row) continue
            val view = rows.valueAt(i)
            rows.removeAt(i)
            release(view)
        }
    }

    private fun scheduleSettle() {
        removeCallbacks(settling)
        postDelayed(settling, SETTLED_MS)
    }

    /** One thing at a time, so that a key pressed meanwhile does not have to wait. */
    private fun settle() {
        val range = rowsIn(scrollOf(row), scrollOf(row))
        if (range.isEmpty()) return
        removeRowsOutside(range.first - 1..range.last + 1)
        val next = range.last + 1
        when {
            rows[row]?.prepareNext() == true -> scheduleSettle()
            next < shelves.size && rows[next] == null -> addRow(next)
        }
    }

    private fun focusCard() {
        val view = rows[row] ?: return
        val shelf = view.shelf ?: return
        wantsFocus = shelf.isLoading
        val target = view.card(view.column) ?: return
        if (shelf.isLoading) return
        if (!target.isFocused) target.requestFocus()
        target.card?.let { onFocused(shelf, it) }
    }

    override fun onRequestFocusInDescendants(direction: Int, previouslyFocusedRect: Rect?): Boolean {
        focusCard()
        return hasFocus()
    }

    /** Focuses the current card, or the first one that arrives. */
    fun takeFocus() {
        wantsFocus = true
        focusCard()
    }

    /** Back to the very beginning. */
    fun rewind() {
        if (shelves.isEmpty()) return
        row = 0
        rebuild(0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isArrow = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
        if (!isArrow || !hasFocus()) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) onArrow(event.keyCode)
        return true
    }

    private fun onArrow(keyCode: Int) {
        val current = rows[row] ?: return
        val shelf = current.shelf ?: return
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (current.column > 0) moveTo(row, current.column - 1)
            // Past the last card the nearest thing to the right is "sign out": stay.
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (current.column < shelf.cards.lastIndex) moveTo(row, current.column + 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveToRow(row + 1, current.column)
            KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) moveToRow(row - 1, current.column) else {
                if (!isGrid) current.scrollTo(0, isAnimated = false)
                onExitUp()
            }
        }
    }

    private fun moveToRow(index: Int, column: Int) {
        val shelf = shelves.getOrNull(index)?.takeIf { !it.isLoading } ?: return
        moveTo(index, if (isGrid) column.coerceAtMost(shelf.cards.lastIndex) else 0)
    }

    /** The wheel of a mouse, which some boxes are used with. */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(event)
        val step = if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0) 1 else -1
        if (row + step >= 0) moveToRow(row + step, 0)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!changed) return
        if (columns != null && rows.size == 0) {
            style.videoWidth = (width - sidePadding * 2 - videoGap * (columns - 1)) / columns
        }
        rebuild()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(settling)
        stopScrolling()
    }

    /**
     * A group whose children are placed by hand: nothing here is measured, and
     * adding a card does not lay out the rest of the window.
     */
    private open inner class Layer(context: Context) : ViewGroup(context) {
        init { clipChildren = false }

        fun attach(child: View) {
            addViewInLayout(child, -1, NO_PARAMS, true)
            invalidate()
        }

        fun detach(child: View) {
            if (child.hasFocus()) child.clearFocus()
            removeViewInLayout(child)
            invalidate()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) = Unit
        override fun hasOverlappingRendering() = false
    }

    private inner class RowView(context: Context) : Layer(context) {
        var shelf: Shelf? = null
            private set
        var column = 0
            private set
        private val strip = Layer(context)
        private val cards = SparseArray<CardView>()
        private val avatar = AvatarImage(this, style, style.px(26f))
        private var title: Line? = null

        init {
            setWillNotDraw(false)
            attach(strip)
        }

        private val step get() = shelf?.let { cardWidth(it) + cardGap(it) } ?: 1

        fun card(index: Int): CardView? = cards[index]

        fun bind(new: Shelf, column: Int) {
            val old = shelf
            if (old == new && column == this.column) return
            shelf = new
            val last = new.cards.lastIndex
            this.column = column.coerceIn(0, last.coerceAtLeast(0))
            if (old == null || old.title != new.title || old.avatar != new.avatar) {
                new.avatar?.let { avatar.show(it.name, it.url) } ?: avatar.clear()
                title = if (new.title.isEmpty()) null else style.heading.line(new.title, this@ShelvesView.width - sidePadding * 2f)
                invalidate()
            }
            // The cards that stay keep their views, with the picture and the focus.
            val byKey = HashMap<String, CardView>()
            cards.forEach { _, view -> view.card?.let { byKey[it.key] = view } }
            cards.clear()
            strip.animate().cancel()
            strip.translationX = -offsetOf(this.column)
            columnsIn(offsetOf(this.column), offsetOf(this.column)).forEach { index ->
                val card = new.cards[index]
                val view = byKey[card.key]?.takeIf { it.javaClass == viewClass(card) }?.also { byKey.remove(card.key) }
                if (view == null) addCard(index) else {
                    if (view.card != card) view.bind(card)
                    cards.put(index, view)
                    view.placeAt(index)
                }
            }
            leaving += byKey.values
        }

        fun place(index: Int) {
            val shelf = shelf ?: return
            val top = tops[index]
            layout(0, top, this@ShelvesView.width, top + heightOf(shelf))
            strip.layout(0, titleSpace(shelf), sidePadding * 2 + step * shelf.cards.size, heightOf(shelf))
        }

        fun recycle() {
            for (i in cards.size - 1 downTo 0) releaseCard(cards.valueAt(i))
            cards.clear()
            avatar.clear()
            strip.animate().cancel()
            shelf = null
        }

        /** The focused card is at the left edge, except near the end of the row. */
        private fun offsetOf(index: Int): Float {
            val shelf = shelf ?: return 0f
            val length = sidePadding * 2 + step * shelf.cards.size - cardGap(shelf)
            return (step * index).coerceAtMost((length - this@ShelvesView.width).coerceAtLeast(0)).toFloat()
        }

        private fun columnsIn(from: Float, to: Float): IntRange {
            val last = shelf?.cards?.lastIndex ?: return IntRange.EMPTY
            val first = ((minOf(from, to) - sidePadding) / step).toInt().coerceIn(0, last.coerceAtLeast(0))
            return first..((maxOf(from, to) + this@ShelvesView.width - sidePadding) / step).toInt().coerceAtMost(last)
        }

        fun scrollTo(index: Int, isAnimated: Boolean) {
            val from = -strip.translationX
            column = index
            val to = offsetOf(index)
            if (from == to && cards[index] != null) return
            val range = if (isAnimated) columnsIn(from, to) else columnsIn(to, to)
            range.forEach { if (cards[it] == null) addCard(it) }
            for (i in cards.size - 1 downTo 0) {
                if (cards.keyAt(i) in range.first - 1..range.last + 2) continue
                val view = cards.valueAt(i)
                // Focus is on its way to another card.
                if (view.isFocused) continue
                cards.removeAt(i)
                releaseCard(view)
            }
            strip.animate().cancel()
            if (isAnimated && !Motion.isReduced) {
                strip.animate().translationX(-to).setDuration(SCROLL_MS).interpolator = easing
            } else strip.translationX = -to
        }

        /** Creates the card that the next press of Right brings into sight. */
        fun prepareNext(): Boolean {
            val offset = offsetOf(column)
            val next = columnsIn(offset, offset).last + 1
            if (next > (shelf?.cards?.lastIndex ?: -1) || cards[next] != null) return false
            addCard(next)
            return true
        }

        private fun addCard(index: Int) {
            val card = shelf?.cards?.get(index) ?: return
            val view = spareCards[viewClass(card)]?.removeLastOrNull() ?: newCard(card)
            cards.put(index, view)
            strip.attach(view)
            view.bind(card)
            view.placeAt(index)
        }

        private fun CardView.placeAt(index: Int) {
            val shelf = shelf ?: return
            val left = sidePadding + step * index
            val height = if (card is ShelfCard.More) style.pictureHeight else cardHeight(shelf)
            layout(left, 0, left + cardWidth(shelf), height)
        }

        override fun onDraw(canvas: Canvas) {
            val title = title ?: return
            var left = sidePadding.toFloat()
            if (shelf?.avatar != null) {
                canvas.save()
                canvas.translate(left, style.dp(1f))
                avatar.draw(canvas)
                canvas.restore()
                left += style.dp(26f + 10f)
            }
            title.draw(canvas, left, (titleHeight - title.height) / 2, style.text)
        }
    }

    private fun releaseCard(view: CardView) {
        (view.parent as Layer).detach(view)
        view.recycle()
        spareCards.getOrPut(view.javaClass) { ArrayList() } += view
    }

    private fun viewClass(card: ShelfCard): Class<out CardView> = when (card) {
        is ShelfCard.Video -> VideoCardView::class.java
        is ShelfCard.Author -> AuthorCardView::class.java
        is ShelfCard.More -> MoreCardView::class.java
        is ShelfCard.Loading -> LoadingCardView::class.java
    }

    private fun newCard(card: ShelfCard): CardView = when (card) {
        is ShelfCard.Video -> VideoCardView(context, style)
        is ShelfCard.Author -> AuthorCardView(context, style)
        is ShelfCard.More -> MoreCardView(context, style)
        is ShelfCard.Loading -> LoadingCardView(context, style)
    }.apply {
        setOnClickListener {
            val shelf = focusedShelf ?: return@setOnClickListener
            this.card?.let { onClick(shelf, it) }
        }
        setOnFocusChangeListener { view, hasFocus -> if (hasFocus) onCardFocused(view as CardView) }
    }

    /** A mouse can focus any card: the page follows it there. */
    private fun onCardFocused(view: CardView) {
        if (rows[row]?.let { it.card(it.column) } === view) return
        rows.forEach { index, rowView ->
            val column = rowView.shelf?.cards?.indexOfFirst { it.key == view.card?.key } ?: -1
            if (column >= 0 && rowView.card(column) === view) {
                post { moveTo(index, column) }
                return
            }
        }
    }

    private companion object { val NO_PARAMS = LayoutParams(0, 0) }
}
