package ru.ardcode.boostytv.feature.home

import android.content.Context
import android.widget.FrameLayout
import ru.ardcode.boostytv.core.ui.component.FocusMemory
import ru.ardcode.boostytv.core.ui.shelf.HeroView
import ru.ardcode.boostytv.core.ui.shelf.Shelf
import ru.ardcode.boostytv.core.ui.shelf.ShelfCard
import ru.ardcode.boostytv.core.ui.shelf.ShelvesView
import ru.ardcode.boostytv.core.ui.shelf.loadingShelf
import kotlin.math.roundToInt

/** The focused video at the top and the rows below it. */
internal class HomePageView(context: Context) : FrameLayout(context) {
    private val hero = HeroView(context)
    val shelves = ShelvesView(context)
    var onFocused: (Shelf, ShelfCard) -> Unit = { _, _ -> }
    private var hadLive: Boolean? = null

    init {
        val density = resources.displayMetrics.density
        addView(hero, LayoutParams(LayoutParams.MATCH_PARENT, (HERO_PICTURE_DP * density).roundToInt()))
        addView(shelves, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = (HERO_DP * density).roundToInt()
        })
        shelves.onFocused = { shelf, card ->
            if (card is ShelfCard.Video) hero.show(card.item)
            onFocused(shelf, card)
        }
    }

    fun show(new: List<Shelf>, memory: FocusMemory) {
        val isLoading = new.firstOrNull()?.isLoading == true
        val hasLive = new.firstOrNull()?.id == LIVE_SECTION
        val isFirst = hadLive == null
        val startAt = when {
            isLoading -> null
            // Coming back: to the card that was opened.
            isFirst -> memory.pending?.let { it.group to it.item }
            // Broadcasts are found a moment after the page opens and go on top of it.
            // Show them, unless the viewer is already on the way somewhere.
            hasLive && hadLive == false && !memory.hasMoved -> new.first().let { it.id to it.cards.first().key }
            else -> null
        }
        shelves.submit(new, startAt)
        if (isLoading) return
        if (isFirst) shelves.takeFocus()
        // Coming back to an author: the header is about the first video until one is chosen.
        if (hero.item == null) hero.show(new.firstNotNullOfOrNull { (it.cards.firstOrNull() as? ShelfCard.Video)?.item })
        hadLive = hasLive
    }

    private companion object {
        const val HERO_DP = 236
        /** The picture goes on behind the title of the first row. */
        const val HERO_PICTURE_DP = 276
    }
}

internal val LoadingShelves = listOf(loadingShelf("loading:0"), loadingShelf("loading:1"))

internal fun HomeUiState.Content.shelves(): List<Shelf> = sections.map { section ->
    when (section) {
        is HomeSection.Videos -> {
            val author = section.author
            val videos = section.items.map { ShelfCard.Video(it, showAuthor = author == null) }
            Shelf(section.id, if (author != null) videos + ShelfCard.More("Все видео") else videos, section.title,
                author?.let { Shelf.Avatar(it.name, it.avatarUrl) })
        }
        is HomeSection.Authors -> Shelf(section.id,
            section.items.map { ShelfCard.Author(it.blogUrl, it.name, it.avatarUrl, it.isLive) }, "Авторы")
    }
} + if (isComplete) emptyList() else listOf(loadingShelf("loading:0"))
