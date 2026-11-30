package ru.ardcode.boostytv.core.domain.repository

import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.Page
import ru.ardcode.boostytv.core.model.Post

data class BlogTag(val id: Long, val title: String)

interface BlogRepository {
    suspend fun blog(blogUrl: String): Blog
    suspend fun post(blogUrl: String, postId: String): Post
    suspend fun tags(blogUrl: String): List<BlogTag>
    suspend fun postsPage(blogUrl: String, cursor: String?, query: String = "", tagId: Long? = null): Page<Post>
    suspend fun recentPosts(blogUrl: String, limit: Int = 12): List<Post>
}
