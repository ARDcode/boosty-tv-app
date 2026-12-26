package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

@Composable
fun SignOutDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    inProgress: Boolean = false,
    error: String? = null,
) {
    val cancelFocus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    Dialog(onDismissRequest = { if (!inProgress) onDismiss() }) {
        Column(
            modifier = Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState())
                .background(colors.surface, shape).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Выйти из аккаунта?", fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Text("Ваши подписки останутся в Boosty. Для просмотра на ТВ потребуется войти снова.",
                fontSize = 15.sp, lineHeight = 21.sp, color = colors.onSurfaceVariant)
            if (error != null) Text(error, color = colors.error)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PillButton("Остаться", onDismiss,
                    modifier = Modifier.weight(1f).focusRequester(cancelFocus), enabled = !inProgress, fillWidth = true)
                PillButton(if (inProgress) "Выходим…" else "Выйти", onConfirm,
                    modifier = Modifier.weight(1f), enabled = !inProgress, fillWidth = true)
            }
        }
        LaunchedEffect(Unit) { cancelFocus.requestFocus() }
    }
}
