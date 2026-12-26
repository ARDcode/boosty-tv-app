package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.ui.component.BusyIndicator
import ru.ardcode.boostytv.core.ui.component.PanelOption
import ru.ardcode.boostytv.core.ui.component.PanelOptions
import ru.ardcode.boostytv.core.ui.component.PillButton
import ru.ardcode.boostytv.core.ui.component.SidePanel

internal val FilterBarHeight = 38.dp

internal enum class FilterPanel { Search, Tags }

@Composable
internal fun BlogFilterBar(
    filters: BlogFilters,
    isLoading: Boolean,
    onOpen: (FilterPanel) -> Unit,
    onReset: () -> Unit,
    searchFocus: FocusRequester,
    tagsFocus: FocusRequester,
) {
    Row(Modifier.height(FilterBarHeight), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PillButton(filters.query.ifEmpty { "Поиск" }, { onOpen(FilterPanel.Search) },
            Modifier.widthIn(max = 260.dp).focusRequester(searchFocus),
            icon = Icons.Default.Search, active = filters.query.isNotEmpty())
        PillButton(filters.tag?.title ?: "Все теги", { onOpen(FilterPanel.Tags) },
            Modifier.widthIn(max = 260.dp).focusRequester(tagsFocus),
            trailingIcon = Icons.Default.KeyboardArrowDown, active = filters.tag != null)
        if (filters != BlogFilters()) PillButton("Сбросить", onReset, icon = Icons.Default.Close)
        // The previous videos stay on screen until the new ones arrive.
        if (isLoading) BusyIndicator(Modifier.padding(start = 4.dp).size(20.dp))
    }
}

@Composable
internal fun TagsPanel(
    selected: BlogTag?,
    loadTags: suspend () -> List<BlogTag>,
    onSelect: (BlogTag?) -> Unit,
    onDismiss: () -> Unit,
) {
    var tags by remember { mutableStateOf<List<BlogTag>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            tags = loadTags()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    SidePanel("Теги", onDismiss) {
        val available = tags
        when {
            failed -> FocusedOption("Не загрузились. Повторить") { attempt++ }
            available == null -> FocusedOption("Загружаем…") { }
            else -> {
                val options = remember(available) { listOf<BlogTag?>(null) + available }
                PanelOptions(
                    options = remember(options) { options.map { it?.title ?: "Все теги" } },
                    selected = options.indexOfFirst { it?.id == selected?.id }.coerceAtLeast(0),
                    onSelect = { onSelect(options[it]) },
                )
                if (available.isEmpty()) Text("У канала пока нет тегов", fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp))
            }
        }
    }
}

/** Keeps focus inside the panel while there is nothing to choose yet. */
@Composable
private fun FocusedOption(label: String, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    PanelOption(label, onClick, Modifier.focusRequester(focus))
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
}

@Composable
internal fun SearchPanel(query: String, onSearch: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }
    val submit = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    fun search() {
        keyboard?.hide()
        onSearch(text.text.trim())
    }
    SidePanel("Поиск по каналу", { keyboard?.hide(); onDismiss() }) {
        BasicTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, fontSize = 18.sp),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { inner ->
                if (text.text.isEmpty()) Text("Название видео", fontSize = 18.sp,
                    color = colors.onSurfaceVariant.copy(alpha = 0.7f))
                inner()
            },
            modifier = Modifier.fillMaxWidth().testTag("search_field").focusRequester(field)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                        // The field would otherwise keep Down for its own cursor.
                        Key.DirectionDown -> { submit.requestFocus(); true }
                        Key.DirectionCenter -> { keyboard?.show(); true }
                        else -> false
                    }
                }
                .background(colors.background, RoundedCornerShape(12.dp))
                .border(2.dp, if (focused) colors.onSurface else colors.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 14.dp),
        )
        PanelOption("Найти", ::search, Modifier.focusRequester(submit))
        if (query.isNotEmpty()) PanelOption("Очистить поиск", { keyboard?.hide(); onSearch("") })
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { field.requestFocus() }
        // The text input connection exists one frame after focus.
        withFrameNanos { }
        keyboard?.show()
    }
}
