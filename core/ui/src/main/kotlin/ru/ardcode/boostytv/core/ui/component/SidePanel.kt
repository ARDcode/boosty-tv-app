package ru.ardcode.boostytv.core.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.ui.theme.Overscan

/**
 * A sheet on the right edge of the current screen. It holds focus until
 * [onDismiss]; the caller returns focus to the control that opened it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SidePanel(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(340.dp)
                .background(colors.surface)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .padding(top = 36.dp, start = 20.dp, end = Overscan.Horizontal - 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 14.dp).semantics { heading() })
            content()
        }
    }
}

/**
 * Gives focus back to the control that opened a panel. The panel keeps focus
 * inside for as long as it exists, so this waits until it has left the screen.
 *
 * @param opener the control of the open panel, or null when none is open.
 */
@Composable
fun ReturnFocusAfterPanel(opener: FocusRequester?) {
    var last by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(opener) {
        if (opener == null) {
            withFrameNanos { }
            runCatching { last?.requestFocus() }
        }
        last = opener
    }
}

/** Single choice; opens on the selected option. */
@Composable
fun PanelOptions(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val start = selected.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
    LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = Overscan.Vertical)) {
        itemsIndexed(options) { index, label ->
            PanelOption(label, checked = index == selected, onClick = { onSelect(index) },
                modifier = if (index == start) Modifier.focusRequester(focus) else Modifier)
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
}

@Composable
fun PanelOption(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, checked: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { selected = checked },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (checked) colors.primary else colors.onSurface,
            focusedContainerColor = Color.White, focusedContentColor = colors.background,
            pressedContainerColor = Color.White, pressedContentColor = colors.background,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (checked) Icon(Icons.Default.Check, null, Modifier.size(20.dp))
        }
    }
}
