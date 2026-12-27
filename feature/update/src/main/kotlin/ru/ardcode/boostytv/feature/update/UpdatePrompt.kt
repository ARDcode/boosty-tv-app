package ru.ardcode.boostytv.feature.update

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import ru.ardcode.boostytv.core.ui.component.PillButton
import java.util.Locale

/**
 * Offers a newer version over whatever page is open.
 *
 * @param enabled false where a window would be in the way, above all over a video.
 */
@Composable
fun UpdatePrompt(enabled: Boolean, viewModel: UpdateViewModel = hiltViewModel()) {
    LifecycleStartEffect(viewModel) {
        viewModel.check()
        onStopOrDispose { }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (enabled && state != UpdateUiState.None) {
        UpdateDialog(state, viewModel::install, viewModel::postpone, viewModel::cancel)
    }
}

/** A window of its own: the page behind it keeps its place and focus. */
@Composable
fun UpdateDialog(state: UpdateUiState, onInstall: () -> Unit, onPostpone: () -> Unit, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val close = if (state is UpdateUiState.Offer) onPostpone else onCancel
    Dialog(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(
            Modifier.width(620.dp).background(colors.surface, RoundedCornerShape(24.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            when (state) {
                is UpdateUiState.Offer -> Offer(state)
                is UpdateUiState.Downloading -> Downloading(state)
                is UpdateUiState.Confirming -> Title("Подтвердите установку",
                    "Телевизор покажет своё окно. После установки откройте Boosty TV снова — вход и места просмотра сохранятся.")
                UpdateUiState.None -> Unit
            }
            // One row for every step: the first button stays the same node, so
            // focus cannot get lost when the step changes under it.
            when (state) {
                is UpdateUiState.Offer -> if (state.problem == null) "Обновить" else "Повторить"
                is UpdateUiState.Downloading -> "Отмена"
                is UpdateUiState.Confirming -> "Назад"
                UpdateUiState.None -> null
            }?.let { label ->
                val offered = state is UpdateUiState.Offer
                Buttons(label, if (offered) onInstall else onCancel, onPostpone.takeIf { offered })
            }
        }
    }
}

@Composable
private fun Offer(state: UpdateUiState.Offer) {
    val colors = MaterialTheme.colorScheme
    Title("Доступна версия ${state.update.version}",
        "Сейчас установлена ${state.installedVersion} · ${formatSize(state.update.sizeBytes)}")
    Changes(state.update.changes)
    state.problem?.let { Text(it, fontSize = 14.sp, lineHeight = 19.sp, color = colors.error) }
    if (state.problem == null && state.needsPermission) Text(
        "Телевизор попросит разрешить Boosty TV устанавливать приложения. Это нужно сделать один раз.",
        fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant)
}

@Composable
private fun Downloading(state: UpdateUiState.Downloading) {
    val colors = MaterialTheme.colorScheme
    Title("Загружаем версию ${state.update.version}", "${(state.progress * 100).toInt()} %")
    val accent = colors.primary
    Box(Modifier.fillMaxWidth().height(6.dp).drawBehind {
        val corner = CornerRadius(size.height / 2)
        drawRoundRect(Color.White.copy(alpha = 0.18f), cornerRadius = corner)
        drawRoundRect(accent, size = Size(size.width * state.progress, size.height), cornerRadius = corner)
    })
}

@Composable
private fun Title(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() })
        Text(detail, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Up from the buttons reaches the list; Up and Down then scroll it, and Down at its end returns. */
@Composable
private fun Changes(changes: List<VersionChanges>) {
    if (changes.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 110.dp.toPx() }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val scrollable = scroll.maxValue > 0
    Box(
        Modifier.fillMaxWidth().heightIn(max = 250.dp).testTag("changes")
            .background(colors.background, shape)
            .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionDown -> if (scroll.canScrollForward) step else return@onKeyEvent false
                    Key.DirectionUp -> if (scroll.canScrollBackward) -step else return@onKeyEvent false
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(delta) }
                true
            }
            .then(if (scrollable) Modifier.focusable() else Modifier),
    ) {
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            changes.forEachIndexed { index, version ->
                // One version needs no name of its own: it is in the title.
                if (changes.size > 1) Text("Версия ${version.version}", fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold, color = colors.primary,
                    modifier = Modifier.padding(top = if (index > 0) 10.dp else 0.dp))
                version.lines.forEach { Line(it) }
            }
        }
    }
}

@Composable
private fun Line(line: NoteLine) {
    when (line) {
        is NoteLine.Heading -> Text(line.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp))
        is NoteLine.Paragraph -> Text(line.text, fontSize = 14.sp, lineHeight = 20.sp)
        is NoteLine.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("•", fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.primary)
            Text(line.text, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun Buttons(label: String, onClick: () -> Unit, onPostpone: (() -> Unit)?) {
    val first = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        PillButton(label, onClick, fillWidth = true, modifier = Modifier.weight(1f).focusRequester(first))
        if (onPostpone != null) PillButton("Позже", onPostpone, fillWidth = true, modifier = Modifier.weight(1f))
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

internal fun formatSize(bytes: Long): String =
    String.format(Locale.forLanguageTag("ru"), "%.1f МБ", bytes / 1_048_576.0)
