package ru.ardcode.boostytv.core.ui.shelf

import androidx.compose.runtime.Immutable
import ru.ardcode.boostytv.core.ui.component.VideoItem

/** One row of cards. All cards of a row have the same size. */
@Immutable
data class Shelf(
    val id: String,
    val cards: List<ShelfCard>,
    /** Rows of a grid have neither a title nor a picture in front of it. */
    val title: String = "",
    val avatar: Avatar? = null,
) {
    data class Avatar(val name: String, val url: String?)

    val isLoading: Boolean get() = cards.firstOrNull() is ShelfCard.Loading
}

@Immutable
sealed interface ShelfCard {
    /** Unique in its row. */
    val key: String

    /** @property showAuthor whether a broadcast says whose it is. */
    data class Video(val item: VideoItem, val showAuthor: Boolean = true) : ShelfCard {
        override val key get() = item.key
    }

    data class Author(val blogUrl: String, val name: String, val avatarUrl: String?, val isLive: Boolean) : ShelfCard {
        override val key get() = blogUrl
    }

    /** The last card of an author's row. */
    data class More(val text: String) : ShelfCard {
        override val key get() = "more"
    }

    /** The place of a video that has not arrived yet. */
    data class Loading(val index: Int) : ShelfCard {
        override val key get() = "loading:$index"
    }
}

/** Fills the page while its first videos are loading. */
fun loadingShelf(id: String, count: Int = 5) = Shelf(id, List(count) { ShelfCard.Loading(it) })
