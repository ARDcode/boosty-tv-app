package ru.ardcode.boostytv.feature.blog

import android.app.AlertDialog
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.ui.component.TvActionButton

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
    var tagError by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvActionButton("Поиск", onClick = { searching = true })
            TvActionButton("Теги", onClick = { tagError = false; choosingTag = true })
            if (filters != BlogFilters()) TvActionButton("Сбросить", onClick = { apply(BlogFilters()) })
        }
        if (filters.query.isNotEmpty()) Text("Название содержит «${filters.query}»")
        filters.tag?.let { Text("Тег · ${it.title}") }
        if (choosingTag && tags == null) Text("Загрузка тегов…")
        if (tagError) Text("Не удалось загрузить теги. Нажмите «Теги», чтобы повторить.",
            color = MaterialTheme.colorScheme.error)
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
        LaunchedEffect(Unit) {
            if (tags == null) try {
                tags = loadTags()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tagError = true
                choosingTag = false
            }
        }
        tags?.let { available ->
            DisposableEffect(available) {
                val labels = listOf("Все теги") + available.map { it.title }
                val dialog = AlertDialog.Builder(context)
                    .setTitle(if (available.isEmpty()) "У канала пока нет тегов" else "Теги канала")
                    .setSingleChoiceItems(labels.toTypedArray(), available.indexOf(filters.tag) + 1) { d, index ->
                        apply(filters.copy(tag = available.getOrNull(index - 1)))
                        d.dismiss()
                    }
                    .setNegativeButton("Отмена", null)
                    .setOnDismissListener { choosingTag = false }
                    .show()
                onDispose { dialog.dismiss() }
            }
        }
    }
}
