package ru.ardcode.boostytv.core.network.mapper

import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.Page
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.Subscription
import ru.ardcode.boostytv.core.network.dto.BlogDto
import ru.ardcode.boostytv.core.network.dto.FeedResponse
import ru.ardcode.boostytv.core.network.dto.PagedResponse
import ru.ardcode.boostytv.core.network.dto.PostDto
import ru.ardcode.boostytv.core.network.dto.UserSubscriptionDto
import kotlinx.serialization.json.Json

fun BlogDto.toDomain(): Blog = Blog(
    url = blogUrl,
    title = title.ifBlank { owner?.name.orEmpty() },
    ownerName = owner?.name.orEmpty(),
    avatarUrl = owner?.avatarUrl?.takeIf { owner.hasAvatar && it.isNotBlank() },
    coverUrl = coverUrl?.takeIf { it.isNotBlank() },
    subscriberCount = count?.subscribers ?: 0,
    postCount = count?.posts ?: 0,
    isSubscribed = isSubscribed,
    hasAdultContent = hasAdultContent,
    signedQuery = signedQuery?.takeIf { it.isNotBlank() },
)

fun UserSubscriptionDto.toDomainOrNull(): Subscription? {
    val blogDto = blog ?: return null
    if (blogDto.blogUrl.isBlank()) return null
    return Subscription(
        blog = blogDto.toDomain(),
        levelName = level?.name?.takeIf { it.isNotBlank() },
        expiresAt = nextPayTime,
    )
}

/**
 * @param fallbackBlogUrl per-blog post endpoints omit the blog object, so the
 *   caller supplies the slug it already knows.
 */
fun PostDto.toDomain(json: Json, fallbackBlogUrl: String = ""): Post = Post(
    id = id,
    intId = intId,
    title = title,
    blogUrl = blog?.blogUrl?.takeIf { it.isNotBlank() }
        ?: user?.blogUrl?.takeIf { it.isNotBlank() }
        ?: fallbackBlogUrl,
    blogTitle = blog?.title?.takeIf { it.isNotBlank() }
        ?: blog?.owner?.name
        ?: user?.name.orEmpty(),
    publishedAt = if (publishTime > 0) publishTime else createdAt,
    hasAccess = hasAccess,
    hasAdultContent = hasAdultContent,
    isWaitingVideo = isWaitingVideo,
    isPinned = isPinned,
    signedQuery = signedQuery?.takeIf { it.isNotBlank() },
    blocks = data.toDomain(json),
    teaser = teaser.toDomain(json),
)

/** Posts that should never reach the UI at all. */
fun PostDto.isRenderable(): Boolean = isPublished && !isDeleted && !isBlocked

fun PagedResponse<PostDto>.toPostPage(json: Json, fallbackBlogUrl: String = ""): Page<Post> =
    Page(
        items = data.filter { it.isRenderable() }.map { it.toDomain(json, fallbackBlogUrl) },
        nextCursor = extra.offset?.takeIf { !extra.isLast && it.isNotBlank() },
        isLast = extra.isLast,
    )

fun FeedResponse.toPostPage(json: Json): Page<Post> =
    PagedResponse(data.posts, extra).toPostPage(json)

fun PagedResponse<UserSubscriptionDto>.toSubscriptionPage(): Page<Subscription> =
    Page(
        items = data.mapNotNull { it.toDomainOrNull() },
        nextCursor = extra.offset?.takeIf { !extra.isLast && it.isNotBlank() },
        isLast = extra.isLast,
    )
