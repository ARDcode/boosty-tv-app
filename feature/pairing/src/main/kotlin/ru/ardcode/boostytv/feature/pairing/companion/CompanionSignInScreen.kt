package ru.ardcode.boostytv.feature.pairing.companion

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.WaitingTv
import ru.ardcode.boostytv.core.ui.component.BoostyBrand
import ru.ardcode.boostytv.core.ui.component.BusyIndicator
import ru.ardcode.boostytv.core.ui.component.ScreenBackdrop
import ru.ardcode.boostytv.feature.pairing.PhoneLoginState
import ru.ardcode.boostytv.feature.pairing.companion.CompanionState.Step

/** What the same APK shows on a phone: sign in here, watch on the TV. */
@Composable
fun CompanionSignInScreen(
    viewModel: CompanionSignInViewModel,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val phone by viewModel.phone.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.searchWhileVisible() }
    }
    CompanionSignInContent(
        state = state,
        phone = phone,
        onChoose = viewModel::choose,
        onSignIn = viewModel::signIn,
        onPhoneNumber = viewModel::openPhoneNumber,
        onPhoneChange = viewModel::changePhone,
        onCodeChange = viewModel::changeCode,
        onPhoneSubmit = viewModel::submitPhone,
        onPhoneBack = viewModel::closePhoneNumber,
        onResend = viewModel::resend,
        onBrowserAgain = viewModel::openBrowserAgain,
        onReset = viewModel::reset,
        onClose = onClose,
    )
}

@Composable
internal fun CompanionSignInContent(
    state: CompanionState,
    phone: PhoneLoginState = PhoneLoginState(),
    onChoose: (WaitingTv) -> Unit = {},
    onSignIn: (SocialProvider) -> Unit = {},
    onPhoneNumber: () -> Unit = {},
    onPhoneChange: (String) -> Unit = {},
    onCodeChange: (String) -> Unit = {},
    onPhoneSubmit: () -> Unit = {},
    onPhoneBack: () -> Unit = {},
    onResend: () -> Unit = {},
    onBrowserAgain: () -> Unit = {},
    onReset: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    BackHandler(enabled = state.step == Step.PhoneNumber, onBack = onPhoneBack)
    ScreenBackdrop {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize()
                .verticalScroll(rememberScrollState()).safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            BoostyBrand()
            when (val step = state.step) {
                Step.Choosing, is Step.Failed -> {
                    Choosing(state, step, onChoose)
                    val ready = state.chosen != null
                    if (step is Step.Failed && step.canResend) {
                        TouchButton("Передать на телевизор ещё раз", onResend, primary = true, enabled = ready)
                        TouchButton("Войти заново", onReset)
                    } else {
                        TouchButton("Войти через Google", { onSignIn(SocialProvider.GOOGLE) }, primary = true, enabled = ready)
                        TouchButton("Войти через Twitch", { onSignIn(SocialProvider.TWITCH) }, enabled = ready)
                        TouchButton("По номеру телефона", onPhoneNumber, enabled = ready)
                    }
                }
                Step.PhoneNumber -> PhoneNumber(phone, onPhoneChange, onCodeChange, onPhoneSubmit, onPhoneBack)
                Step.Starting -> Progress("Открываем браузер…", "Войдите в свой аккаунт.")
                is Step.InBrowser -> {
                    Progress("Ждём вход в браузере",
                        "Войдите через ${step.provider.title}. Когда закончите, приложение откроется само.")
                    TouchButton("Открыть браузер ещё раз", onBrowserAgain, primary = true)
                    TouchButton("Отмена", onReset)
                }
                Step.Sending -> Progress("Телевизор завершает вход…", "Это занимает несколько секунд.")
                Step.Done -> {
                    Spacer(Modifier.height(32.dp))
                    Badge(Icons.Default.Check, Modifier.align(Alignment.CenterHorizontally))
                    Heading("Готово, можно смотреть", "Телевизор уже открывает ваши подписки.", centered = true)
                    TouchButton("Закрыть", onClose, primary = true)
                    TouchButton("Войти на другом телевизоре", onReset)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Choosing(
    state: CompanionState,
    step: Step,
    onChoose: (WaitingTv) -> Unit,
) {
    Heading("Вход на телевизоре", "Войдите здесь, и телевизор откроет ваши подписки.")

    if (step is Step.Failed) {
        Panel(border = MaterialTheme.colorScheme.error, announce = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                Text(step.message, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }

    when {
        state.tvs.size > 1 -> Panel {
            Text("Нашлось несколько телевизоров", style = MaterialTheme.typography.titleMedium)
            Secondary("Выберите тот, на котором показан такой же адрес.")
            state.tvs.forEach { tv -> TvRow(tv, tv == state.chosen) { onChoose(tv) } }
        }
        state.chosen != null -> Panel(border = MaterialTheme.colorScheme.primary, announce = true) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                Column {
                    Text("Телевизор найден", style = MaterialTheme.typography.titleMedium)
                    Secondary(state.chosen.address)
                }
            }
        }
        state.noNetwork -> Panel {
            Text("Телефон не в домашней сети", style = MaterialTheme.typography.titleMedium)
            Secondary("Включите Wi-Fi и подключитесь к той же сети, что и телевизор.")
        }
        else -> Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BusyIndicator(Modifier.size(24.dp))
                Text("Ищем телевизор…", style = MaterialTheme.typography.titleMedium)
            }
            if (state.unreachable != null) {
                Text("Телевизор ${state.unreachable} не отвечает. Проверьте, что телефон в той же сети Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Secondary("1. Откройте Boosty TV на телевизоре.")
            Secondary("2. Выберите «С телефона или компьютера». Появится QR-код.")
            Secondary("3. Не нашёлся? Выключите VPN на телефоне или наведите камеру на QR-код и на открывшейся странице нажмите «Войти в приложении».")
        }
    }
}

@Composable
private fun PhoneNumber(
    state: PhoneLoginState,
    onPhoneChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val phoneFocus = remember { FocusRequester() }
    val codeFocus = remember { FocusRequester() }
    LaunchedEffect(state.codeRequested) { (if (state.codeRequested) codeFocus else phoneFocus).requestFocus() }
    val submit = { if (state.canSubmit) { keyboard?.hide(); onSubmit() } }

    Heading("Вход по номеру", "Код придёт, только если номер уже привязан к вашему аккаунту Boosty.")
    TouchField("Номер телефона", state.phone, onPhoneChange, KeyboardType.Phone, enabled = !state.busy,
        modifier = Modifier.focusRequester(phoneFocus), onDone = submit)
    if (state.codeRequested) {
        TouchField("Код подтверждения", state.code, onCodeChange, KeyboardType.Number, enabled = !state.busy,
            modifier = Modifier.focusRequester(codeFocus), onDone = submit)
        Secondary(listOfNotNull(state.notice, "Повторный код — через ${state.resendIn} с.".takeIf { state.resendIn > 0 })
            .joinToString(" "))
    }
    state.error?.let {
        Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    TouchButton(state.button, submit, primary = true, enabled = state.canSubmit)
    TouchButton("Назад", onBack, enabled = !state.busy)
}

@Composable
private fun TouchField(
    label: String, value: String, onValueChange: (String) -> Unit, type: KeyboardType,
    enabled: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    // The cursor starts after what is already there, "+7" above all.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = if (focused) colors.primary else colors.onSurfaceVariant)
        BasicTextField(
            value = field, enabled = enabled, singleLine = true,
            onValueChange = { typed ->
                // Letters and brackets are dropped upstream; the field then shows what was kept.
                field = typed
                if (typed.text != value) onValueChange(typed.text)
            },
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            textStyle = MaterialTheme.typography.titleLarge.copy(
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant),
            cursorBrush = SolidColor(colors.primary),
            modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label }
                .heightIn(min = 56.dp).background(colors.surface, shape)
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.border, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun ColumnScope.Progress(title: String, detail: String) {
    Spacer(Modifier.height(32.dp))
    BusyIndicator(Modifier.align(Alignment.CenterHorizontally))
    Heading(title, detail, centered = true)
}

@Composable
private fun Heading(title: String, detail: String, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = align,
            modifier = Modifier.fillMaxWidth().semantics { heading() })
        Text(detail, style = MaterialTheme.typography.bodyLarge, textAlign = align,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Secondary(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Panel(border: Color? = null, announce: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().background(colors.surface, shape)
            .border(1.dp, (border ?: colors.border).copy(alpha = 0.6f), shape).padding(18.dp)
            .semantics { if (announce) liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

@Composable
private fun TvRow(tv: WaitingTv, chosen: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceVariant)
            .border(BorderStroke(2.dp, if (chosen) colors.primary else Color.Transparent), shape)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(tv.address, style = MaterialTheme.typography.titleMedium)
        if (chosen) Icon(Icons.Default.Check, null, tint = colors.primary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Badge(icon: ImageVector, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(72.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = colors.onPrimary, modifier = Modifier.size(40.dp))
    }
}

/** The TV library's buttons are made for a remote; this one is for a finger. */
@Composable
private fun TouchButton(text: String, onClick: () -> Unit, primary: Boolean = false, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).clip(shape)
            .background(if (primary) colors.primary else colors.surfaceVariant)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, color = if (primary) colors.onPrimary else colors.onSurface)
    }
}
