package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/** Secondary action: quiet until focused, then solid white like every focused control. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    /** Set when the button is stretched by its parent, to keep the label centred. */
    fillWidth: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) colors.primary.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.1f),
            contentColor = if (active) colors.primary else colors.onSurface,
            focusedContainerColor = Color.White, focusedContentColor = colors.background,
            pressedContainerColor = Color.White, pressedContentColor = colors.background,
            disabledContainerColor = Color.White.copy(alpha = 0.06f), disabledContentColor = colors.onSurfaceVariant,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f, pressedScale = 1f),
    ) {
        Row((if (fillWidth) Modifier.fillMaxWidth() else Modifier).heightIn(min = 38.dp).padding(padding), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp))
            Text(text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (trailingIcon != null) Icon(trailingIcon, null, Modifier.padding(start = 8.dp).size(18.dp))
        }
    }
}
