package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.ui.theme.Overscan

/** Height of a row's title, which [PinFocusToStart] keeps above the focused card. */
val RowTitleHeight = 28.dp
private val RowTitleGap = 12.dp
val FocusedCardTop = RowTitleHeight + RowTitleGap

/**
 * A titled horizontal row. Moving into it with Up or Down starts at the first
 * card; coming back from another screen restores the card that was opened.
 *
 * @param takesInitialFocus true for the row that owns focus on a fresh screen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> FocusRow(
    key: String,
    title: String,
    items: List<T>,
    itemKey: (T) -> String,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
    takesInitialFocus: Boolean = false,
    spacing: Dp = 18.dp,
    onFocused: (T) -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    val state = rememberLazyListState()
    var hadFocus by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val restored = remember { FocusRequester() }
    val restoredKey = remember { memory.pendingIn(key) }

    LaunchedEffect(Unit) {
        val index = restoredKey?.let { id -> items.indexOfFirst { itemKey(it) == id } } ?: -1
        when {
            index >= 0 -> {
                state.scrollToItem(index)
                withFrameNanos { }
                runCatching { (if (index == 0) first else restored).requestFocus() }
            }
            takesInitialFocus && memory.pending == null && memory.current == null -> {
                withFrameNanos { }
                runCatching { first.requestFocus() }
            }
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RowTitleGap)) {
        Row(
            Modifier.height(RowTitleHeight).padding(horizontal = Overscan.Horizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            leading?.invoke()
            Text(title, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        }
        PinFocusToStart(Overscan.Horizontal) {
            LazyRow(
                state = state,
                horizontalArrangement = Arrangement.spacedBy(spacing),
                contentPadding = PaddingValues(horizontal = Overscan.Horizontal),
                modifier = Modifier
                    .onFocusChanged {
                        // Rewind as soon as focus leaves. Doing it on the way back is too
                        // late: by then the row may exist only for the focus search.
                        if (hadFocus && !it.hasFocus) state.requestScrollToItem(0)
                        hadFocus = it.hasFocus
                    }
                    .focusProperties {
                        enter = { direction ->
                            val vertical = direction == FocusDirection.Down || direction == FocusDirection.Up
                            val firstIsThere = state.layoutInfo.visibleItemsInfo.firstOrNull()?.index == 0
                            if (vertical && firstIsThere) first else FocusRequester.Default
                        }
                        // Past the last card the nearest thing to the right is "sign out".
                        exit = { direction ->
                            if (direction == FocusDirection.Left || direction == FocusDirection.Right) FocusRequester.Cancel
                            else FocusRequester.Default
                        }
                    }
                    .focusGroup(),
            ) {
                itemsIndexed(items, key = { _, item -> itemKey(item) }) { index, item ->
                    val id = itemKey(item)
                    card(
                        item,
                        Modifier
                            .then(when {
                                index == 0 -> Modifier.focusRequester(first)
                                id == restoredKey -> Modifier.focusRequester(restored)
                                else -> Modifier
                            })
                            .onFocusChanged {
                                if (it.isFocused) {
                                    memory.onFocused(key, id)
                                    onFocused(item)
                                }
                            },
                    )
                }
            }
        }
    }
}
