package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToLong

/** Same material and curvature as Nexo's tabs, with a shorter visual pill and a full touch target. */
@Composable
internal fun NexoMediaPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconOnly: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val colors = MiuixTheme.colorScheme
    val tint = if (selected) colors.primary else colors.onSurface
    Box(
        modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .alpha(if (enabled) 1f else .46f)
            .semantics {
                if (iconOnly) contentDescription = label
                if (selected) this.selected = true
            }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.nexoPressScale(interaction, enabled, .96f, "media:$label")
                .defaultMinSize(minWidth = 38.dp, minHeight = 30.dp)
                .nexoControlSurface(cornerRadius = 15.dp, elevated = false, selected = selected, pressed = pressed)
                .padding(horizontal = if (iconOnly) 9.dp else 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = tint)
            if (!iconOnly) Text(label, style = MiuixTheme.textStyles.footnote1, color = tint,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun NexoPlaybackControls(
    playback: NexoMediaPlayback,
    checking: Boolean,
    onPlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    onFullscreen: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    saving: Boolean = false,
    playEnabled: Boolean = true,
) {
    var speedMenu by remember { mutableStateOf(false) }
    var previewPosition by remember(playback) { mutableStateOf<Long?>(null) }
    Column(modifier.fillMaxWidth()) {
        val capableOfSeeking = playback.ready && playback.seekable && playback.duration > 0
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val style = MiuixTheme.textStyles.footnote2
            val color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            Text(mediaTime(previewPosition ?: playback.position), modifier = Modifier.widthIn(min = 28.dp),
                style = style, color = color, maxLines = 1)
            NexoMediaSeekbar(
                position = playback.position, buffered = playback.buffered, duration = playback.duration,
                enabled = capableOfSeeking, onPreview = { previewPosition = it }, onSeek = playback::seek,
                modifier = Modifier.weight(1f),
            )
            Text(when {
                playback.duration > 0 -> mediaTime(playback.duration)
                playback.loading || checking -> "加载中"
                else -> "–:––"
            }, style = style, color = color, maxLines = 1)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)) {
                NexoMediaPill("后退 10 秒", { playback.skip(-10_000) }, icon = Icons.Rounded.Replay10, iconOnly = true, enabled = capableOfSeeking)
                NexoMediaPill(
                    if (playback.playing) "暂停" else "播放", onPlayPause,
                    icon = if (playback.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    iconOnly = true, selected = true, enabled = playEnabled && !checking && (!playback.loading || playback.playRequested),
                )
                NexoMediaPill("快进 10 秒", { playback.skip(10_000) }, icon = Icons.Rounded.Forward10, iconOnly = true, enabled = capableOfSeeking)
                NexoMediaPill(speedLabel(playback.speed), { speedMenu = true }, modifier = Modifier.semantics { contentDescription = "播放速度 ${speedLabel(playback.speed)}" })
                NexoMediaPill(if (playback.muted) "取消静音" else "静音", playback::toggleMute,
                    icon = if (playback.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, iconOnly = true)
                onFullscreen?.let { NexoMediaPill("全屏", it, icon = Icons.Rounded.Fullscreen, iconOnly = true) }
                onSave?.let { NexoMediaPill(if (saving) "保存中" else "保存", it, icon = Icons.Rounded.Download, iconOnly = true, enabled = !saving) }
                onShare?.let { NexoMediaPill("分享", it, icon = Icons.Rounded.Share, iconOnly = true) }
        }
    }
    NexoWindowDialog(show = speedMenu, title = "播放速度", onDismissRequest = { speedMenu = false }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NEXO_PLAYBACK_SPEEDS.forEach { speed ->
                NexoMediaPill(speedLabel(speed), { playback.selectSpeed(speed); speedMenu = false }, selected = playback.speed == speed)
            }
        }
    }
}

/** Drag only previews the target; seek once on release rather than continually resetting the decoder. */
@Composable
private fun NexoMediaSeekbar(
    position: Long, buffered: Long, duration: Long, enabled: Boolean,
    onPreview: (Long?) -> Unit, onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val preview by rememberUpdatedState(onPreview)
    val seek by rememberUpdatedState(onSeek)
    val latestDuration by rememberUpdatedState(duration)
    val colors = MiuixTheme.colorScheme
    val fraction = mediaFraction(position, duration)
    val trackPad = 6.dp
    Canvas(
        modifier.height(44.dp)
            .semantics {
                contentDescription = "播放进度"
                stateDescription = mediaTime(drag?.let { mediaPosition(it, duration) } ?: position)
                progressBarRangeInfo = ProgressBarRangeInfo(drag ?: fraction, 0f..1f)
                if (enabled) setProgress { value -> seek(mediaPosition(value, latestDuration)); true } else disabled()
            }
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) false
                else when (event.key) {
                    Key.DirectionLeft -> { seek((position - 5_000).coerceAtLeast(0)); true }
                    Key.DirectionRight -> { seek((position + 5_000).coerceAtMost(duration)); true }
                    else -> false
                }
            }
            .focusable(enabled)
            .pointerInput(enabled) {
                if (enabled) detectTapGestures { tap ->
                    seek(mediaPosition(seekFraction(tap.x, size.width.toFloat(), trackPad.toPx()), latestDuration))
                }
            }
            .pointerInput(enabled) {
                if (enabled) detectHorizontalDragGestures(
                    onDragStart = { point ->
                        drag = seekFraction(point.x, size.width.toFloat(), trackPad.toPx())
                        preview(mediaPosition(drag ?: 0f, latestDuration))
                    },
                    onDragEnd = { drag?.let { seek(mediaPosition(it, latestDuration)) }; drag = null; preview(null) },
                    onDragCancel = { drag = null; preview(null) },
                ) { change, _ ->
                    change.consume()
                    drag = seekFraction(change.position.x, size.width.toFloat(), trackPad.toPx())
                    preview(mediaPosition(drag ?: 0f, latestDuration))
                }
            },
    ) {
        val start = trackPad.toPx().coerceAtMost(size.width / 2)
        val width = (size.width - start * 2).coerceAtLeast(0f)
        val played = drag ?: fraction
        fun stroke(value: Float, color: androidx.compose.ui.graphics.Color) = drawLine(color,
            Offset(start, center.y), Offset(start + width * value, center.y), 2.dp.toPx(), StrokeCap.Round)
        stroke(1f, colors.onSurface.copy(alpha = .13f))
        if (buffered > position) stroke(mediaFraction(buffered, duration), colors.onSurface.copy(alpha = .25f))
        if (played > 0f) stroke(played, colors.primary)
        if (enabled) drawCircle(colors.primary, if (drag == null) 4.dp.toPx() else 5.dp.toPx(), Offset(start + width * played, center.y))
    }
}

internal fun mediaFraction(position: Long, duration: Long): Float = if (duration <= 0) 0f else
    (position.coerceIn(0, duration).toDouble() / duration).toFloat()

internal fun mediaPosition(fraction: Float, duration: Long): Long =
    if (!fraction.isFinite() || duration <= 0) 0L else (fraction.coerceIn(0f, 1f) * duration.toDouble()).roundToLong().coerceIn(0, duration)

internal fun seekFraction(x: Float, width: Float, inset: Float): Float =
    ((x - inset) / (width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)

internal fun mediaTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1000
    fun digits(value: Long) = value.toString().padStart(2, '0')
    return if (seconds >= 3600) "${seconds / 3600}:${digits(seconds / 60 % 60)}:${digits(seconds % 60)}"
    else "${seconds / 60}:${digits(seconds % 60)}"
}

internal val NEXO_PLAYBACK_SPEEDS = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"
