package ru.ardcode.boostytv.feature.update

import androidx.compose.runtime.Immutable

/** A newer version, with the changes of every release the viewer has skipped. */
@Immutable
data class AppUpdate(
    val version: String,
    val apkUrl: String,
    val sizeBytes: Long,
    /** Lower-case hex, or null when GitHub did not publish one. */
    val sha256: String?,
    /** Newest first. */
    val changes: List<VersionChanges>,
)

@Immutable
data class VersionChanges(val version: String, val lines: List<NoteLine>)

@Immutable
sealed interface NoteLine {
    val text: String

    data class Heading(override val text: String) : NoteLine
    data class Bullet(override val text: String) : NoteLine
    data class Paragraph(override val text: String) : NoteLine
}

/**
 * Numeric comparison by parts, so that 0.7.10 follows 0.7.9. Early versions
 * were numbered 0.01 to 0.07, which reads as 0.1 to 0.7 and sorts correctly.
 */
internal fun compareVersions(left: String, right: String): Int {
    fun parts(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(left)
    val b = parts(right)
    for (index in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
        if (difference != 0) return difference
    }
    return 0
}

// Every bracket is escaped: Android's regular expressions are stricter than the JVM's.
private val IMAGE = Regex("""!\[[^\]]*\]\([^)]*\)""")
private val LINK = Regex("""\[([^\]]*)\]\([^)]*\)""")
private val BARE_LINK_LINE = Regex("""^(\*\*Full Changelog\*\*:.*|https?://\S+)$""")

/** The small part of Markdown that release notes use. Pictures and link-only lines are dropped. */
internal fun parseNotes(markdown: String): List<NoteLine> = markdown.lines().mapNotNull { raw ->
    val line = raw.trim()
    if (line.isEmpty() || BARE_LINK_LINE.matches(line)) return@mapNotNull null
    val withoutLinks = line.replace(IMAGE, "").replace(LINK, "")
    // "[All changes](...) · [History](...)" leads out of the TV and says nothing here.
    if (withoutLinks.none { it.isLetterOrDigit() }) return@mapNotNull null
    val text = line.replace(IMAGE, "").replace(LINK, "$1")
    fun String.plain() = replace("**", "").replace("__", "").replace("`", "").trim()
    when {
        text.startsWith("#") -> NoteLine.Heading(text.trimStart('#').plain())
        text.startsWith("**") && text.endsWith("**") && text.count { it == '*' } == 4 -> NoteLine.Heading(text.plain())
        text.startsWith("- ") || text.startsWith("* ") -> NoteLine.Bullet(text.drop(2).plain())
        else -> NoteLine.Paragraph(text.plain())
    }
}
