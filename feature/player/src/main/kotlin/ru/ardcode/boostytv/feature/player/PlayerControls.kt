package ru.ardcode.boostytv.feature.player

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import ru.ardcode.boostytv.core.ui.component.BusyIndicator
import ru.ardcode.boostytv.core.ui.component.LiveBadge
import ru.ardcode.boostytv.core.ui.component.PanelOptions
import ru.ardcode.boostytv.core.ui.component.PillButton
import ru.ardcode.boostytv.core.ui.component.ReturnFocusAfterPanel
import ru.ardcode.boostytv.core.ui.component.SidePanel
import ru.ardcode.boostytv.core.ui.theme.Overscan

private const val HIDE_AFTER_MS = 4_000L

/** Presses are collected for this long, then the player seeks once. */
private const val SEEK_SETTLE_MS = 450L

/** Dark enough under the title to read it over a white frame. */
private val ControlsShade = Brush.verticalGradient(
    0f to Color.Transparent, 0.38f to Color.Black.copy(alpha = 0.62f), 1f to Color.Black.copy(alpha = 0.92f))

private enum class Overlay { None, Seek, Full }
private enum class Panel { Quality, Speed, Audio, Subtitles }

/**
 * Remote control of the video. With the overlay hidden: OK pauses and shows it,
 * Left and Right seek, Up and Down only show it. Back closes one layer at a
 * time: panel, controls, video.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun PlayerControls(
    player: Player,
    playback: PlaybackState,
    quality: VideoQuality,
    title: String,
    author: String,
) {
    var overlay by remember(player) { mutableStateOf(Overlay.None) }
    var panel by remember(player) { mutableStateOf<Panel?>(null) }
    var seekTarget by remember(player) { mutableStateOf<Long?>(null) }
    var activity by remember(player) { mutableIntStateOf(0) }
    val surface = remember { FocusRequester() }
    val openers = remember { Panel.entries.associateWith { FocusRequester() } }

    fun hide() {
        overlay = Overlay.None
        runCatching { surface.requestFocus() }
    }
    fun playPause() { Util.handlePlayPauseButtonAction(player) }
    fun seekBy(deltaMs: Long) {
        val duration = playback.durationMs
        if (!playback.canSeek || duration <= 0) {
            overlay = Overlay.Full
            return
        }
        val from = seekTarget ?: player.currentPosition
        val end = if (playback.isLive) playback.endMs else duration - 1_000
        seekTarget = (from + deltaMs).coerceIn(0, end.coerceAtLeast(0))
        if (overlay == Overlay.None) overlay = Overlay.Seek
    }
    fun closePanel() { panel = null }
    ReturnFocusAfterPanel(panel?.let(openers::getValue))

    LaunchedEffect(player) { withFrameNanos { }; runCatching { surface.requestFocus() } }

    LaunchedEffect(seekTarget) {
        val target = seekTarget ?: return@LaunchedEffect
        delay(SEEK_SETTLE_MS)
        player.seekTo(target)
        playback.updatePosition()
        seekTarget = null
    }

    LaunchedEffect(playback.hasEnded) { if (playback.hasEnded) overlay = Overlay.Full }

    // Paused, finished or choosing something: leave the controls on screen.
    LaunchedEffect(overlay, activity, panel, playback.wantsToPlay, playback.hasEnded, seekTarget) {
        if (overlay == Overlay.None || panel != null || seekTarget != null) return@LaunchedEffect
        if (overlay == Overlay.Seek) {
            delay(1_200)
            overlay = Overlay.None
        } else if (playback.wantsToPlay && !playback.hasEnded) {
            delay(HIDE_AFTER_MS)
            hide()
        }
    }

    LaunchedEffect(overlay) {
        while (overlay != Overlay.None) {
            playback.updatePosition()
            delay(250)
        }
    }

    BackHandler(enabled = overlay == Overlay.Full && !playback.hasEnded) { hide() }

    Box(
        Modifier.fillMaxSize().testTag("player")
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == KeyEvent.ACTION_DOWN) activity++
                handleMediaKey(native, player, ::seekBy)
            }
            .onKeyEvent { event ->
                if (overlay == Overlay.Full) false
                else handleHiddenKey(event.nativeKeyEvent, ::seekBy, show = { overlay = Overlay.Full },
                    confirm = { playPause(); overlay = Overlay.Full })
            },
    ) {
        // Next to the controls, not around them: Compose spends a Back press on
        // moving focus to a focusable parent before anyone else sees it.
        Box(Modifier.fillMaxSize().focusRequester(surface).focusable())
        Buffering(playback)
        AnimatedVisibility(overlay != Overlay.None, enter = fadeIn(tween(140)), exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(
                Modifier.fillMaxWidth()
                    .background(ControlsShade)
                    .padding(horizontal = Overscan.Horizontal).padding(top = 96.dp, bottom = Overscan.Vertical),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val full = overlay == Overlay.Full
                if (full) Titles(title, author)
                if (playback.isLive) LiveLine(playback, { seekTarget }, focusable = full, onSeek = ::seekBy)
                else Timeline(playback, { seekTarget }, focusable = full, onSeek = ::seekBy)
                if (full) Buttons(
                    playback, quality, openers,
                    onPlayPause = ::playPause, onSeek = ::seekBy,
                    onRestart = { seekTarget = null; player.seekTo(0); player.play() },
                    onGoLive = { seekTarget = null; player.seekToDefaultPosition(); player.play() },
                    onOpen = { panel = it },
                )
            }
        }
        panel?.let { PanelContent(it, player, playback, quality, ::closePanel) }
    }
}

private fun handleMediaKey(event: KeyEvent, player: Player, seekBy: (Long) -> Unit): Boolean {
    val action: () -> Unit = when (event.keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { { Util.handlePlayPauseButtonAction(player) } }
        KeyEvent.KEYCODE_MEDIA_PLAY -> { { Util.handlePlayButtonAction(player) } }
        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { { player.pause() } }
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> { { seekBy(SEEK_FORWARD_MS) } }
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> { { seekBy(-SEEK_BACK_MS) } }
        else -> return false
    }
    val repeats = event.keyCode in setOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND)
    if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || repeats)) action()
    return true
}

private fun handleHiddenKey(event: KeyEvent, seekBy: (Long) -> Unit, show: () -> Unit, confirm: () -> Unit): Boolean {
    val down = event.action == KeyEvent.ACTION_DOWN
    when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> if (down) seekBy(-seekStepMs(event.repeatCount))
        KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) seekBy(seekStepMs(event.repeatCount))
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU ->
            if (down && event.repeatCount == 0) show()
        // On release: the button that takes focus must not receive the same press.
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
            if (!down && !event.isCanceled) confirm()
        else -> return false
    }
    return true
}

@Composable
private fun BoxScope.Buffering(playback: PlaybackState) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(playback.isBuffering) {
        // A seek inside the buffer is quicker than this and needs no spinner.
        if (playback.isBuffering) delay(350)
        visible = playback.isBuffering
    }
    if (visible) BusyIndicator(Modifier.align(Alignment.Center))
}

@Composable
private fun Titles(title: String, author: String) {
    Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (author.isNotBlank()) Text(author, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(title.ifBlank { "Без названия" }, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold,
            color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A broadcast has no total time: the mark says whether this is it or how far behind. */
@Composable
private fun LiveLine(playback: PlaybackState, seekTarget: () -> Long?, focusable: Boolean, onSeek: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LiveBadge(active = playback.isAtLiveEdge && seekTarget() == null)
        if (playback.canSeek) {
            Bar(playback, seekTarget, focusable, onSeek, Modifier.weight(1f))
            val behind = playback.endMs - (seekTarget() ?: playback.positionMs)
            Text(if (behind < 15_000) "Сейчас" else "−" + formatClock(behind), color = Color.White, style = ClockStyle)
        }
    }
}

@Composable
private fun Timeline(playback: PlaybackState, seekTarget: () -> Long?, focusable: Boolean, onSeek: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Clock { seekTarget() ?: playback.positionMs }
        Bar(playback, seekTarget, focusable, onSeek, Modifier.weight(1f))
        Clock { playback.durationMs }
    }
}

@Composable
private fun Bar(
    playback: PlaybackState,
    seekTarget: () -> Long?,
    focusable: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    val active = focused || !focusable
    Canvas(
        modifier.height(24.dp).testTag("timeline")
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent {
                val event = it.nativeKeyEvent
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> -1
                    KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                    else -> return@onKeyEvent false
                }
                if (event.action == KeyEvent.ACTION_DOWN) onSeek(direction * seekStepMs(event.repeatCount))
                true
            }
            .semantics {
                contentDescription = "Перемотка"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    fraction(playback.positionMs, playback.endMs), 0f..1f)
            }
            .then(if (focusable) Modifier.focusable() else Modifier),
    ) {
        val thickness = if (active) 6.dp.toPx() else 4.dp.toPx()
        val top = (size.height - thickness) / 2
        val corner = CornerRadius(thickness / 2)
        fun bar(color: Color, part: Float) =
            drawRoundRect(color, Offset(0f, top), Size(size.width * part, thickness), corner)
        val played = fraction(seekTarget() ?: playback.positionMs, playback.endMs)
        bar(Color.White.copy(alpha = 0.24f), 1f)
        bar(Color.White.copy(alpha = 0.34f), fraction(playback.bufferedMs, playback.endMs))
        bar(accent, played)
        if (active) drawCircle(Color.White, 9.dp.toPx(), Offset(size.width * played, size.height / 2))
    }
}

private fun fraction(value: Long, total: Long) = if (total > 0) (value.toFloat() / total).coerceIn(0f, 1f) else 0f

/** Recomposes alone when its second changes; digits keep their width. */
@Composable
private fun Clock(value: () -> Long) {
    Text(formatClock(value()), color = Color.White, style = ClockStyle)
}

private val ClockStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")

@Composable
private fun Buttons(
    playback: PlaybackState,
    quality: VideoQuality,
    openers: Map<Panel, FocusRequester>,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onRestart: () -> Unit,
    onGoLive: () -> Unit,
    onOpen: (Panel) -> Unit,
) {
    val play = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { play.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // One button that changes its face: replacing it would drop focus on every press.
        val (label, icon) = when {
            playback.hasEnded -> "Смотреть сначала" to R.drawable.player_back
            playback.wantsToPlay -> "Пауза" to R.drawable.player_pause
            else -> "Смотреть" to R.drawable.player_play
        }
        RoundButton(label, icon, if (playback.hasEnded) onRestart else onPlayPause, Modifier.focusRequester(play))
        if (playback.canSeek) {
            RoundButton("Назад на 10 секунд", R.drawable.player_back, { onSeek(-SEEK_BACK_MS) }, amount = "10")
            RoundButton("Вперёд на 30 секунд", R.drawable.player_forward, { onSeek(SEEK_FORWARD_MS) }, amount = "30")
        }
        if (!playback.hasEnded && !playback.isLive) RoundButton("С начала", R.drawable.player_restart, onRestart)
        if (playback.isLive && !playback.isAtLiveEdge) PillButton("К прямому эфиру", {
            onGoLive()
            // The button is about to disappear and would take focus with it.
            runCatching { play.requestFocus() }
        })
        Spacer(Modifier.weight(1f))
        if (playback.tracks.choices(C.TRACK_TYPE_TEXT).isNotEmpty())
            PillButton("Субтитры", { onOpen(Panel.Subtitles) }, Modifier.focusRequester(openers.getValue(Panel.Subtitles)))
        if (playback.tracks.choices(C.TRACK_TYPE_AUDIO).size > 1)
            PillButton("Звук", { onOpen(Panel.Audio) }, Modifier.focusRequester(openers.getValue(Panel.Audio)))
        // Faster than live is impossible, and slower only falls behind.
        if (!playback.isLive) PillButton("Скорость: ${speedLabel(playback.speed).lowercase()}", { onOpen(Panel.Speed) },
            Modifier.focusRequester(openers.getValue(Panel.Speed)))
        PillButton("Качество: ${quality.selected?.let { "${it}p" } ?: "авто"}", { onOpen(Panel.Quality) },
            Modifier.focusRequester(openers.getValue(Panel.Quality)))
    }
}

@Composable
private fun RoundButton(
    description: String,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    amount: String? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(48.dp).semantics { contentDescription = description },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
            pressedContainerColor = Color.White, pressedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f, pressedScale = 1f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(if (amount != null) 32.dp else 26.dp))
            // The circle inside the arrow sits one unit of 24 below the icon's centre.
            if (amount != null) Text(amount, Modifier.padding(top = 3.dp),
                style = TextStyle(fontSize = 9.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun PanelContent(
    panel: Panel,
    player: Player,
    playback: PlaybackState,
    quality: VideoQuality,
    onClose: () -> Unit,
) {
    when (panel) {
        Panel.Quality -> {
            val heights = remember { quality.available() }
            SidePanel("Качество", onClose) {
                PanelOptions(listOf("Авто") + heights.map { "${it}p" }, heights.indexOf(quality.selected) + 1) {
                    quality.select(heights.getOrNull(it - 1))
                    onClose()
                }
            }
        }
        Panel.Speed -> SidePanel("Скорость", onClose) {
            PanelOptions(SPEEDS.map(::speedLabel), SPEEDS.indexOf(playback.speed)) {
                player.setPlaybackSpeed(SPEEDS[it])
                onClose()
            }
        }
        Panel.Audio -> {
            val groups = remember { playback.tracks.choices(C.TRACK_TYPE_AUDIO) }
            SidePanel("Звук", onClose) {
                PanelOptions(groups.mapIndexed { index, group -> group.label(index) }, groups.indexOfFirst { it.isSelected }) {
                    player.chooseTrack(C.TRACK_TYPE_AUDIO, groups[it])
                    onClose()
                }
            }
        }
        Panel.Subtitles -> {
            val groups = remember { playback.tracks.choices(C.TRACK_TYPE_TEXT) }
            SidePanel("Субтитры", onClose) {
                PanelOptions(listOf("Выключены") + groups.mapIndexed { index, group -> group.label(index) },
                    groups.indexOfFirst { it.isSelected } + 1) {
                    player.chooseTrack(C.TRACK_TYPE_TEXT, groups.getOrNull(it - 1))
                    onClose()
                }
            }
        }
    }
}
