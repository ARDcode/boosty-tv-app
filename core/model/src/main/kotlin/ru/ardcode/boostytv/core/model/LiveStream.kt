package ru.ardcode.boostytv.core.model

/**
 * An author's broadcast. There is at most one per author, and it has no post.
 *
 * Without access Boosty still describes it (title, viewers, picture) but sends
 * no [sources].
 */
data class LiveStream(
    val blogUrl: String,
    val title: String,
    /** False for a broadcast that is only announced. */
    val isOnline: Boolean,
    val hasAccess: Boolean,
    /** Unix epoch seconds, when Boosty knows it. */
    val startedAt: Long?,
    val viewers: Int?,
    val thumbnailUrl: String?,
    /** Live edge first, then variants that can be rewound. */
    val sources: List<VideoSource>,
) {
    companion object {
        /** Stands in for a post id wherever a video is addressed by author and post. */
        const val POST_ID = "live"
    }
}
