package ru.ardcode.boostytv.core.ui.image

private const val RESIZING_HOST = "images.boosty.to"
private val WIDTHS = intArrayOf(160, 320, 480, 640, 960, 1280, 1920, 2560)

/**
 * Asks Boosty's image host for a picture no larger than it is drawn.
 *
 * Without `mw` it returns the author's original: 855 KB for a typical cover
 * that a card shows 400 px wide, against 51 KB with `mw=480`. Widths are
 * rounded up to a few steps so that nearby sizes share one cached file. Other
 * hosts (video previews from the CDN) have a signed address and stay as is.
 */
fun sizedImageUrl(url: String, widthPx: Int): String {
    val host = url.substringAfter("://", "").substringBefore('/')
    if (host != RESIZING_HOST || widthPx <= 0) return url
    if (url.contains("?mw=") || url.contains("&mw=")) return url
    val width = WIDTHS.firstOrNull { it >= widthPx } ?: WIDTHS.last()
    return url + (if ('?' in url) "&" else "?") + "mw=$width"
}
