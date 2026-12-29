package ru.ardcode.boostytv.core.model

/** What this TV remembers of a post's video. */
data class ViewedHere(
    /** 0..1, or null once the video was seen to the end. */
    val progress: Float?,
    /** The site's own position when the video was last opened here; null in records of earlier versions. */
    val siteSeconds: Int?,
    /** Unix epoch milliseconds. */
    val at: Long,
) {
    /**
     * The video was watched on the site after this TV. Boosty does not tell
     * when it stored a position, but this app never changes it, so a different
     * one can only come from the site. [loadedAt] is when [siteNow] was
     * received: a page loaded before the video was opened here proves nothing.
     */
    fun isOutdated(siteNow: Int, loadedAt: Long): Boolean =
        siteSeconds != null && siteNow > 0 && siteNow != siteSeconds && loadedAt > at
}
