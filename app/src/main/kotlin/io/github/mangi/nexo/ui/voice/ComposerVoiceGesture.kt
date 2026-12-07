package io.github.mangi.nexo.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import io.github.mangi.nexo.agent.voice.ComposerVoiceCapture
import io.github.mangi.nexo.ui.components.LocalNexoBackdrop
import io.github.mangi.nexo.ui.components.LocalNexoRootBackdrop
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import kotlinx.coroutines.flow.MutableStateFlow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal enum class ComposerVoiceDestination { CONVERSATION, NOTEBOOK }

internal data class ComposerVoiceDropTarget(val rise: Float, val radius: Float, val flickSpeed: Float) {
    fun contains(point: Offset): Boolean = (point - Offset(0f, -rise)).getDistanceSquared() <= radius * radius

    fun destination(point: Offset, velocity: Offset): ComposerVoiceDestination {
        val thrown = velocity.y < -flickSpeed && point.y <= -rise * .48f &&
            contains(point + velocity * .065f)
        return if (contains(point) || thrown) ComposerVoiceDestination.NOTEBOOK else ComposerVoiceDestination.CONVERSATION
    }
}

internal class ComposerVoiceGestureState {
    var capture by mutableStateOf<ComposerVoiceCapture?>(null)
    var throwFrom by mutableStateOf<Offset?>(null)
    var transcribing by mutableStateOf(false)
    val pointer = MutableStateFlow(Offset.Zero)
}

@Composable
internal fun Modifier.composerVoiceGesture(
    target: ComposerVoiceDropTarget,
    onTap: () -> Unit,
    onPressed: (Boolean) -> Unit,
    onStart: () -> Boolean,
    onMove: (Offset) -> Unit,
    onRelease: (ComposerVoiceDestination, Offset) -> Unit,
    onCancel: () -> Unit,
): Modifier {
    val context = LocalContext.current
    val permission = rememberSpeechPermission {
        Toast.makeText(context, "再按住新建会话开始录音", Toast.LENGTH_SHORT).show()
    }
    val currentTarget by rememberUpdatedState(target)
    val tap by rememberUpdatedState(onTap)
    val pressed by rememberUpdatedState(onPressed)
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val release by rememberUpdatedState(onRelease)
    val cancel by rememberUpdatedState(onCancel)
    val requestPermission by rememberUpdatedState(permission)
    return pointerInput(context) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            pressed(true)
            var holding = false
            try {
                // Dragging away before the long-press never starts the microphone.
                val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (event.changes.any { it.id != down.id && it.pressed } || change.isConsumed ||
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        if (!change.pressed) {
                            change.consume()
                            tap()
                            break
                        }
                    }
                    true
                }
                if (endedEarly != null) return@awaitEachGesture
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermission()
                    return@awaitEachGesture
                }
                holding = start()
                if (!holding) return@awaitEachGesture
                val origin = Offset(size.width / 2f, size.height / 2f)
                val tracker = VelocityTracker()
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.any { it.id != down.id && it.pressed } || change.isConsumed) break
                    val point = change.position - origin
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, point)
                    move(point)
                    if (!change.pressed) {
                        val velocity = tracker.calculateVelocity()
                        holding = false
                        release(currentTarget.destination(point, Offset(velocity.x, velocity.y)), point)
                        break
                    }
                }
            } finally {
                pressed(false)
                if (holding) cancel()
            }
        }
    }
}

@Composable
internal fun ComposerVoiceDropOverlay(
    state: ComposerVoiceGestureState,
    target: ComposerVoiceDropTarget,
    onAnimationFinished: () -> Unit,
) {
    val capture = state.capture
    val thrown = state.throwFrom
    val transcribing = state.transcribing
    if (capture == null && thrown == null && !transcribing) return
    val density = LocalDensity.current
    val pointer = state.pointer.collectAsStateWithLifecycle()
    val level = capture?.level?.collectAsStateWithLifecycle()
    val highlighted = target.contains(pointer.value)
    val flight = remember { Animatable(0f) }
    LaunchedEffect(thrown) {
        flight.snapTo(0f)
        if (thrown != null) {
            flight.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
            onAnimationFinished()
        }
    }
    val topInset = 72.dp
    val rise = with(density) { target.rise.toDp() }
    val colors = MiuixTheme.colorScheme
    val accent = colors.primary
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, with(density) { (17.5.dp - rise - topInset).roundToPx() }),
        properties = PopupProperties(
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            dismissOnBackPress = false, dismissOnClickOutside = false,
        ),
    ) {
        // Popup runs in an isolated PopupWindow: do not sample MainActivity's LayerBackdrop across windows.
        CompositionLocalProvider(
            LocalNexoRootBackdrop provides null,
            LocalNexoBackdrop provides null,
        ) {
        Box(Modifier.size(width = 232.dp, height = topInset + rise + 28.dp)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = topInset - 50.dp)
                    .nexoGlassSurface(
                        cornerRadius = 26.dp,
                        accent = accent,
                        elevated = true,
                        selected = false,
                        shadowElevation = 6.dp,
                        backdrop = null,
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerVoiceOrb(
                        active = true,
                        level = { level?.value ?: 0f },
                        emphasis = { if (thrown != null) (1f - flight.value * .5f) else if (highlighted) 1f else 0.25f },
                        modifier = Modifier.size(64.dp),
                    )
                }
                NexoFluidSpectrumWave(
                    active = !transcribing,
                    level = { level?.value ?: 0f },
                    modifier = Modifier.size(width = 116.dp, height = 16.dp),
                    barCount = 15,
                    primaryColor = accent,
                    secondaryColor = Color(0xFFA855F7),
                )
                Text(
                    text = when {
                        transcribing -> "正在转写语音…"
                        highlighted || thrown != null -> "松开记入独立笔记"
                        else -> "正在录音 · 上滑记入笔记"
                    },
                    style = MiuixTheme.textStyles.footnote1.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    ),
                    color = if (highlighted || thrown != null) accent else colors.onSurface,
                )
            }
            Canvas(Modifier.matchParentSize()) {
                if (transcribing) return@Canvas
                val center = Offset(size.width / 2, topInset.toPx() + 8.dp.toPx())
                val p = thrown ?: pointer.value
                val progress = if (thrown != null) flight.value else 0f
                if (thrown == null && p.y > -14.dp.toPx()) return@Canvas
                val from = (center + Offset(p.x, target.rise + p.y)).let {
                    Offset(it.x.coerceIn(12.dp.toPx(), size.width - 12.dp.toPx()), it.y.coerceIn(0f, size.height))
                }
                val pull = if (thrown != null) (progress * 1.3f).coerceAtMost(1f) else 0f
                val distance = (from - center).getDistance()
                val arc = if (thrown != null) 4f * pull * (1f - pull) * minOf(14.dp.toPx(), distance * .25f) else 0f
                val spot = from + (center - from) * pull - Offset(0f, arc)
                val alpha = (1f - progress).coerceIn(0f, 1f)
                val color = lerp(Color(0xFF38BDF8), Color(0xFFA855F7), if (highlighted) .85f else pull)
                // 磁吸能量轨迹虚线微粒
                for (step in 1..3) {
                    val f = step / 4f
                    val trailPt = spot + (center - spot) * f
                    drawCircle(
                        color = color.copy(alpha = (0.28f * (1f - f) * alpha)),
                        radius = (3.2f - step * 0.6f).dp.toPx(),
                        center = trailPt,
                    )
                }
                drawCircle(color.copy(alpha = .20f * alpha), 15.dp.toPx() * alpha, spot)
                drawCircle(color.copy(alpha = .85f * alpha), 6.2.dp.toPx() * alpha, spot)
                drawCircle(Color.White.copy(alpha = .85f * alpha), 2.5.dp.toPx() * alpha, spot)
            }
        }
        }
    }
}
