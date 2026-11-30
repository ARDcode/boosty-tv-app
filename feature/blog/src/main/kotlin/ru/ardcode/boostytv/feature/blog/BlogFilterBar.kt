package ru.ardcode.boostytv.feature.blog

import android.app.AlertDialog
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import ru.ardcode.boostytv.core.domain.repository.BlogTag

@Composable
internal fun BlogFilterBar(
    filters: BlogFilters,
    apply: (BlogFilters) -> Unit,
    loadTags: suspend () -> List<BlogTag>,
) {
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var choosingTag by rememberSaveable { mutableStateOf(false) }
    var tags by remember { mutableStateOf<List<BlogTag>?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var tagError by remember { mutableStateOf(false) }

    val selectedLabel = filters.tag?.title ?: "Все теги"
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterButton(filters.query.ifEmpty { "Поиск" }, Icons.Default.Search, { searching = true },
            modifier = Modifier.widthIn(max = 230.dp))
        Box {
            FilterButton(selectedLabel,
                if (choosingTag) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                { tagError = false; choosingTag = true }, Modifier.width(224.dp), trailingIcon = true)
            DropdownMenu(
                expanded = choosingTag,
                onDismissRequest = { choosingTag = false },
                modifier = Modifier.width(224.dp).heightIn(max = 256.dp),
                shape = RoundedCornerShape(8.dp),
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                val available = tags
                when {
                    tagError -> FilterButton("Повторить загрузку", null, { tagError = false; attempt++ })
                    available == null -> Text("Загрузка тегов…", Modifier.padding(16.dp))
                    else -> {
                        val initialFocus = remember { FocusRequester() }
                        val options = listOf(null) + available
                        val checked = options.indexOfFirst { it?.id == filters.tag?.id }.coerceAtLeast(0)
                        options.forEachIndexed { index, tag ->
                            val active = index == checked
                            TagOption(tag?.title ?: "Все теги", active,
                                if (active) Modifier.focusRequester(initialFocus) else Modifier) {
                                apply(filters.copy(tag = tag))
                                choosingTag = false
                            }
                        }
                        if (available.isEmpty()) Text("У канала пока нет тегов", Modifier.padding(12.dp))
                        LaunchedEffect(available) { initialFocus.requestFocus() }
                    }
                }
            }
        }
        if (filters != BlogFilters()) FilterButton("Сбросить", null, { apply(BlogFilters()) })
    }

    if (searching) DisposableEffect(Unit) {
        val input = EditText(context).apply {
            setSingleLine()
            hint = "Название видео"
            setText(filters.query)
            setSelection(text.length)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        fun submit() = apply(filters.copy(query = input.text.toString().trim()))
        val dialog = AlertDialog.Builder(context)
            .setTitle("Поиск по каналу")
            .setView(input)
            .setPositiveButton("Найти") { _, _ -> submit() }
            .setNegativeButton("Отмена", null)
            .create()
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                submit()
                dialog.dismiss()
                true
            } else false
        }
        dialog.setOnDismissListener { searching = false }
        input.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        onDispose { dialog.dismiss() }
    }

    if (choosingTag) {
        LaunchedEffect(attempt) {
            if (tags == null) try {
                tags = loadTags()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tagError = true
            }
        }
    }
}

@Composable
private fun FilterButton(
    text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier,
    trailingIcon: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp),
        shape = ButtonDefaults.shape(shape),
        scale = ButtonDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ButtonDefaults.colors(containerColor = colors.surface, contentColor = colors.onSurface,
            focusedContainerColor = colors.surface, focusedContentColor = colors.onSurface),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, colors.border), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, colors.onSurface), shape = shape),
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        if (icon != null && !trailingIcon) Icon(icon, null, Modifier.padding(end = 10.dp).size(20.dp))
        Text(text, modifier = if (trailingIcon) Modifier.weight(1f) else Modifier,
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (icon != null && trailingIcon) Icon(icon, null, Modifier.padding(start = 10.dp).size(20.dp))
    }
}

@Composable
private fun TagOption(text: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Box(Modifier.size(18.dp).border(1.dp, colors.onSurfaceVariant, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center) {
                if (active) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = colors.primary)
            }
        },
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.semantics { selected = active }
            .background(if (focused) colors.surfaceVariant else colors.surface),
        colors = MenuDefaults.itemColors(textColor = colors.onSurface),
        contentPadding = PaddingValues(horizontal = 14.dp),
    )
}
