package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.ui.component.EmptyState
import ru.ardcode.boostytv.core.ui.component.ErrorState
import ru.ardcode.boostytv.core.ui.component.LoadingState
import ru.ardcode.boostytv.core.ui.component.ScreenBackdrop
import ru.ardcode.boostytv.core.ui.component.ScreenHeading
import ru.ardcode.boostytv.core.ui.component.PostCard
import ru.ardcode.boostytv.core.ui.theme.Overscan

@Composable
fun BlogScreen(
    blogUrl: String,
    onPostClick: (Post) -> Unit,
    onBack: () -> Unit,
    viewModel: BlogViewModel = hiltViewModel(),
) {
    LaunchedEffect(blogUrl) { viewModel.load(blogUrl) }

    val blog by viewModel.blog.collectAsStateWithLifecycle()
    val headerError by viewModel.error.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val gridState = rememberLazyGridState()

    val refreshState = posts.loadState.refresh

    val message = headerError
    if (message != null && posts.itemCount == 0) {
        ErrorState(detail = message, onRetry = viewModel::retryBlog)
        return
    }

    if (refreshState is LoadState.Loading && posts.itemCount == 0 && blog == null) {
        LoadingState()
        return
    }

    ScreenBackdrop {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 260.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(
                start = Overscan.Horizontal,
                end = Overscan.Horizontal,
                top = Overscan.Vertical,
                bottom = Overscan.Vertical,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            // The header scrolls with the posts, leaving the entire TV viewport
            // available to the grid when navigating down with the remote.
            item(key = "blog_header", span = { GridItemSpan(maxLineSpan) }) {
                BlogHeader(blog = blog, blogUrl = blogUrl, onBack = onBack)
            }
            item(key = "videos_heading", span = { GridItemSpan(maxLineSpan) }) {
                ScreenHeading("Видео автора")
            }
            item(key = "blog_filters_$blogUrl", span = { GridItemSpan(maxLineSpan) }) {
                BlogFilterBar(filters, viewModel::filter) { viewModel.tags(blogUrl) }
            }
            if (refreshState is LoadState.Error) {
                item(key = "blog_refresh_error", span = { GridItemSpan(maxLineSpan) }) {
                    ErrorState(title = "Не удалось загрузить видео", detail = refreshState.error.message,
                        onRetry = { posts.retry() }, modifier = Modifier.height(180.dp))
                }
            } else if (posts.itemCount == 0) {
                item(key = "blog_empty", span = { GridItemSpan(maxLineSpan) }) {
                    if (refreshState is LoadState.Loading) {
                        LoadingState(modifier = Modifier.height(180.dp))
                    } else {
                        EmptyState(
                            title = if (filters == BlogFilters()) "Пока нет видео" else "Видео не найдены",
                            detail = if (filters == BlogFilters()) "Здесь появятся видеопубликации автора."
                                else "Измените запрос или выберите другой тег.",
                            modifier = Modifier.height(180.dp),
                        )
                    }
                }
            }
            items(
                count = posts.itemCount,
                key = { index -> posts.peek(index)?.id ?: "placeholder_$index" },
            ) { index ->
                val post = posts[index]
                if (post != null) {
                    PostCard(post = post, onClick = { onPostClick(post) })
                }
            }
            if (posts.loadState.append is LoadState.Error) {
                item(key = "blog_append_error", span = { GridItemSpan(maxLineSpan) }) {
                    ErrorState(
                        detail = "Не удалось загрузить следующие публикации.",
                        onRetry = { posts.retry() },
                        modifier = Modifier.height(180.dp),
                    )
                }
            }
        }
    }
}
