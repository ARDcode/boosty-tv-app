package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.ui.R

/** Red "on air" mark. [compact] fits under an avatar; not [active] means behind the broadcast. */
@Composable
fun LiveBadge(modifier: Modifier = Modifier, compact: Boolean = false, active: Boolean = true) {
    val color = if (active) colorResource(R.color.boosty_live) else Color.White.copy(alpha = 0.22f)
    Row(
        modifier.background(color, RoundedCornerShape(if (compact) 50 else 20))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = if (compact) 1.dp else 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (compact) 5.dp else 6.dp).background(Color.White, CircleShape))
        Text(if (compact) "LIVE" else "В ЭФИРЕ", fontSize = if (compact) 9.sp else 11.sp,
            lineHeight = if (compact) 12.sp else 15.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}
