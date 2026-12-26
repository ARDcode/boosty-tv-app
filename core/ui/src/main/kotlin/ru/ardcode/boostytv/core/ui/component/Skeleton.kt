package ru.ardcode.boostytv.core.ui.component

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import ru.ardcode.boostytv.core.ui.theme.Overscan

/** The shape of a row that is still loading. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) {
    Pulse(modifier.semantics { contentDescription = "Загружаем видео" }) {
        Column(Modifier.padding(horizontal = Overscan.Horizontal), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Block(Modifier.width(180.dp).height(22.dp))
            SkeletonCards(count = 5, width = VideoCardWidth, spacing = 18.dp)
        }
    }
}

@Composable
fun SkeletonCards(count: Int, width: Dp, spacing: Dp) {
    Row(Modifier.fillMaxWidth().clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true),
        horizontalArrangement = Arrangement.spacedBy(spacing)) {
        repeat(count) {
            Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Block(Modifier.fillMaxWidth().aspectRatio(16f / 9f), 12.dp)
                Block(Modifier.fillMaxWidth(0.9f).height(14.dp))
                Block(Modifier.fillMaxWidth(0.55f).height(12.dp))
            }
        }
    }
}

/** Animates one layer's alpha: no recomposition and no redraw of the blocks. */
@Composable
fun Pulse(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val alpha = rememberInfiniteTransition(label = "pulse").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    Box(modifier.graphicsLayer { this.alpha = alpha.value }) { content() }
}

@Composable
fun Block(modifier: Modifier, radius: Dp = 6.dp) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(radius)))
}
