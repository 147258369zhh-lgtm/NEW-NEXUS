package io.github.mangi.nexo.ui.voice.assistant

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.isActive

private const val VOICE_RING_BARS = 96
private val VoiceRingBarCos = FloatArray(VOICE_RING_BARS) { index ->
    cos((index.toFloat() / VOICE_RING_BARS) * (PI * 2.0) - PI / 2.0).toFloat()
}
private val VoiceRingBarSin = FloatArray(VOICE_RING_BARS) { index ->
    sin((index.toFloat() / VOICE_RING_BARS) * (PI * 2.0) - PI / 2.0).toFloat()
}
private val RingBodyColors = listOf(
    Color.White.copy(alpha = 0.18f),
    Color(0xFFB6ECFF).copy(alpha = 0.075f),
    Color(0xFF6A7DFF).copy(alpha = 0.055f),
    Color.Transparent,
)
private val RingSweepColors = listOf(
    Color.Transparent,
    Color(0xFF75E4FF).copy(alpha = 0.78f),
    Color(0xFFFF78C9).copy(alpha = 0.34f),
    Color.Transparent,
)
private val OrbHaloBaseColors = listOf(
    Color(0xFF78F6FF).copy(alpha = 0.44f),
    Color(0xFF4D75FF).copy(alpha = 0.14f),
    Color.Transparent,
)
private val RingHaloBaseColors = listOf(
    Color(0xFF8FD9FF).copy(alpha = 0.46f),
    Color(0xFF4F8DFF).copy(alpha = 0.13f),
    Color.Transparent,
)
private val OrbCoreColors = listOf(
    Color(0xFFA8FFFF),
    Color(0xFF52D9FF).copy(alpha = 0.94f),
    Color(0xFF526DFF).copy(alpha = 0.92f),
    Color(0xFF7B4DFF).copy(alpha = 0.72f),
)
private val OrbSpecHighlightColors = listOf(Color.White.copy(alpha = 0.62f), Color.Transparent)

private class VoiceOrbDrawCache(
    val ringHaloBrush: Brush,
    val ringBodyBrush: Brush,
    val ringSweepBrush: Brush,
    val ringStroke: Stroke,
    val ringArcStroke: Stroke,
    val orbHaloBrush: Brush,
    val orbCoreBrush: Brush,
    val orbHighlightBrush: Brush,
    val orbOutlineStroke: Stroke,
    val orbSpeakStroke: Stroke,
    val orbWaveStrokes: Array<Stroke>,
    val finishShadowBrush: Brush,
    val finishHighlightBrush: Brush,
    val finishArcStroke: Stroke,
    val spherePath: Path = Path(),
    val wavePath: Path = Path(),
    val finishPath: Path = Path(),
)

/**
 * Nexo voice presence. The classic skin uses a Plasma Orb; liquid glass uses a
 * Waveform Ring driven by the most recent PCM window supplied by speech capture.
 */
@Composable
internal fun NexoVoiceOrb(
    active: Boolean,
    speaking: Boolean,
    level: () -> Float,
    waveform: () -> FloatArray,
    modifier: Modifier = Modifier,
    animate: Boolean = active,
    polished: Boolean = false,
) {
    val tokens = LocalNexoDesignTokens.current
    val liquid = tokens.skin.isGlass
    val elapsed = remember { mutableFloatStateOf(0f) }
    val clock = remember { longArrayOf(0L) }
    val levelProvider = rememberUpdatedState(level)
    val waveformProvider = rememberUpdatedState(waveform)
    LaunchedEffect(active, animate) {
        if (!active || !animate) return@LaunchedEffect
        clock[0] = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (clock[0] == 0L) clock[0] = now
                elapsed.floatValue = (now - clock[0]) / 1_000_000_000f
            }
        }
    }

    val drawMod = remember(active, speaking, liquid, polished, elapsed, levelProvider, waveformProvider) {
        Modifier.drawWithCache {
            val minDim = size.minDimension.coerceAtLeast(1f)
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val ringR = minDim * 0.26f
            val orbBaseR = minDim * 0.285f
            val finishBaseR = if (liquid) ringR else orbBaseR
            val cache = VoiceOrbDrawCache(
                ringHaloBrush = Brush.radialGradient(RingHaloBaseColors, center = c, radius = minDim * 0.50f),
                ringBodyBrush = Brush.radialGradient(
                    colors = RingBodyColors,
                    center = c - Offset(ringR * 0.22f, ringR * 0.25f),
                    radius = ringR * 1.12f,
                ),
                ringSweepBrush = Brush.sweepGradient(RingSweepColors, center = c),
                ringStroke = Stroke(width = minDim * 0.005f),
                ringArcStroke = Stroke(width = minDim * 0.009f, cap = StrokeCap.Round),
                orbHaloBrush = Brush.radialGradient(OrbHaloBaseColors, center = c, radius = orbBaseR * 1.75f),
                orbCoreBrush = Brush.radialGradient(
                    colors = OrbCoreColors,
                    center = c - Offset(orbBaseR * 0.30f, orbBaseR * 0.33f),
                    radius = orbBaseR * 1.20f,
                ),
                orbHighlightBrush = Brush.radialGradient(
                    colors = OrbSpecHighlightColors,
                    center = c - Offset(orbBaseR * 0.34f, orbBaseR * 0.38f),
                    radius = orbBaseR * 0.52f,
                ),
                orbOutlineStroke = Stroke(width = minDim * 0.006f),
                orbSpeakStroke = Stroke(width = minDim * 0.005f),
                orbWaveStrokes = Array(3) { layer -> Stroke(width = minDim * (0.006f + layer * 0.002f), cap = StrokeCap.Round) },
                finishShadowBrush = Brush.radialGradient(
                    listOf(Color(0xFF3746AD).copy(alpha = if (liquid) 0.10f else 0.35f), Color.Transparent),
                    center = c + Offset(finishBaseR * 0.48f, finishBaseR * 0.66f),
                    radius = finishBaseR * 1.35f,
                ),
                finishHighlightBrush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (liquid) 0.38f else 0.62f), Color.Transparent),
                    center = c - Offset(finishBaseR * 0.38f, finishBaseR * 0.49f),
                    radius = finishBaseR * 0.76f,
                ),
                finishArcStroke = Stroke(width = minDim * 0.008f, cap = StrokeCap.Round),
            )
            onDrawBehind {
                if (!active) return@onDrawBehind
                val t = elapsed.floatValue
                val liveLevel = levelProvider.value().coerceIn(0f, 1f)
                val samples = waveformProvider.value()
                if (liquid) {
                    drawWaveformRing(cache, t, liveLevel, samples, speaking)
                } else {
                    drawPlasmaOrb(cache, t, liveLevel, samples, speaking)
                }
                if (polished) drawOrbFinish(cache, t, liveLevel, liquid)
            }
        }
    }
    Spacer(modifier.then(drawMod))
}

/** Bounded lighting over the existing sphere/ring; no blur or full-window effect. */
private fun DrawScope.drawOrbFinish(cache: VoiceOrbDrawCache, time: Float, level: Float, liquid: Boolean) {
    val pulse = if (liquid) 1f else (1f + 0.035f * sin(time * 3.1f) + level * 0.075f)
    val baseRadius = size.minDimension * if (liquid) 0.26f else 0.285f
    withTransform({ if (pulse != 1f) scale(pulse, pulse, pivot = center) }) {
        val sphere = cache.finishPath
        sphere.rewind()
        sphere.addOval(Rect(center - Offset(baseRadius, baseRadius), Size(baseRadius * 2f, baseRadius * 2f)))
        clipPath(sphere) {
            drawCircle(cache.finishShadowBrush, radius = baseRadius)
            drawCircle(cache.finishHighlightBrush, radius = baseRadius)
            drawArc(
                Color.White.copy(alpha = if (liquid) 0.44f else 0.34f), 207f, 87f, false,
                topLeft = center - Offset(baseRadius * 0.92f, baseRadius * 0.92f),
                size = Size(baseRadius * 1.84f, baseRadius * 1.84f),
                style = cache.finishArcStroke,
            )
        }
    }
}

private fun DrawScope.drawWaveformRing(
    cache: VoiceOrbDrawCache,
    time: Float,
    level: Float,
    samples: FloatArray,
    speaking: Boolean,
) {
    val radius = size.minDimension * 0.26f
    val ringRadius = radius * 1.16f
    var maxSample = 0f
    for (s in samples) {
        val a = abs(s)
        if (a > maxSample) maxSample = a
    }
    val energy = maxSample.coerceIn(0f, 1f)
    val motion = if (speaking) 1f else 0.62f
    drawCircle(
        brush = cache.ringHaloBrush,
        radius = size.minDimension * 0.50f,
        alpha = ((0.28f + 0.18f * level) / 0.46f).coerceIn(0f, 1f),
    )

    val count = samples.size
    val inner = ringRadius * 1.015f
    val minDim = size.minDimension
    val cx = center.x
    val cy = center.y
    repeat(VOICE_RING_BARS) { index ->
        val phase = index.toFloat() / VOICE_RING_BARS
        val signal = if (count == 0) {
            0f
        } else {
            val sampleIndex = ((phase + time * 0.055f) % 1f * (count - 1)).toInt().coerceIn(0, count - 1)
            val previousIndex = (sampleIndex - 2).coerceAtLeast(0)
            val nextIndex = (sampleIndex + 2).coerceAtMost(count - 1)
            ((samples[sampleIndex] + samples[previousIndex] + samples[nextIndex]) / 3f).coerceIn(-1f, 1f)
        }
        val shaped = (abs(signal) * 0.70f + energy * 0.30f + level * 0.18f).coerceIn(0f, 1f)
        val outer = inner + radius * (0.045f + shaped * 0.40f * motion)
        val dx = VoiceRingBarCos[index]
        val dy = VoiceRingBarSin[index]
        val hue = 0.18f + shaped * 0.80f
        val color = blendVoiceColor(hue, speaking)
        drawLine(
            color = color.copy(alpha = 0.48f + shaped * 0.48f),
            start = Offset(cx + dx * inner, cy + dy * inner),
            end = Offset(cx + dx * outer, cy + dy * outer),
            strokeWidth = minDim * (0.0065f + shaped * 0.004f),
            cap = StrokeCap.Round,
        )
    }

    drawCircle(brush = cache.ringBodyBrush, radius = radius, center = center)
    drawCircle(color = Color.White.copy(alpha = 0.24f), radius = radius, center = center, style = cache.ringStroke)
    rotate(degrees = time * 28f, pivot = center) {
        drawArc(
            brush = cache.ringSweepBrush,
            startAngle = 188f,
            sweepAngle = 122f,
            useCenter = false,
            topLeft = Offset(cx - radius, cy - radius),
            size = Size(radius * 2f, radius * 2f),
            style = cache.ringArcStroke,
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.15f + level * 0.16f),
        radius = radius * (0.070f + level * 0.055f),
        center = Offset(cx - radius * 0.32f, cy - radius * 0.36f),
    )
}

private fun DrawScope.drawPlasmaOrb(
    cache: VoiceOrbDrawCache,
    time: Float,
    level: Float,
    samples: FloatArray,
    speaking: Boolean,
) {
    val radius = size.minDimension * 0.285f
    var maxSample = 0f
    for (s in samples) {
        val a = abs(s)
        if (a > maxSample) maxSample = a
    }
    val energy = maxSample.coerceIn(0f, 1f)
    val pulse = 1f + 0.035f * sin(time * 3.1f) + level * 0.075f
    val orbRadius = radius * pulse
    withTransform({ scale(pulse, pulse, pivot = center) }) {
        drawCircle(
            brush = cache.orbHaloBrush,
            radius = radius * 1.75f,
            center = center,
            alpha = ((0.24f + level * 0.20f) / 0.44f).coerceIn(0f, 1f),
        )
        drawCircle(brush = cache.orbCoreBrush, radius = radius, center = center)
    }

    val sphere = cache.spherePath
    sphere.rewind()
    sphere.addOval(Rect(center.x - orbRadius, center.y - orbRadius, center.x + orbRadius, center.y + orbRadius))
    clipPath(sphere) {
        val path = cache.wavePath
        repeat(3) { layer ->
            val phase = time * (0.78f + layer * 0.15f) + layer * 1.9f
            path.rewind()
            val yOffset = (layer - 1) * orbRadius * 0.28f
            val waveAmp = orbRadius * (0.17f + energy * 0.08f)
            val freq = PI * (2.2 + layer * 0.35)
            for (point in 0..72) {
                val p = point / 72f
                val x = center.x - orbRadius + p * orbRadius * 2f
                val y = center.y + yOffset + sin(p * freq + phase).toFloat() * waveAmp
                if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = if (layer == 1) {
                    Color(0xFFFF8DDE).copy(alpha = 0.42f + level * 0.18f)
                } else {
                    Color.White.copy(alpha = 0.30f)
                },
                style = cache.orbWaveStrokes[layer],
            )
        }
    }
    withTransform({ scale(pulse, pulse, pivot = center) }) {
        drawCircle(
            brush = cache.orbHighlightBrush,
            center = center - Offset(radius * 0.34f, radius * 0.38f),
            radius = radius * 0.52f,
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.24f),
        radius = orbRadius,
        center = center,
        style = cache.orbOutlineStroke,
    )
    if (speaking) {
        drawCircle(
            color = Color(0xFFFF7DD6).copy(alpha = 0.18f + level * 0.18f),
            radius = orbRadius * (1.08f + level * 0.10f),
            center = center,
            style = cache.orbSpeakStroke,
        )
    }
}

private fun blendVoiceColor(value: Float, speaking: Boolean): Color {
    val start = if (speaking) Color(0xFFFF67C7) else Color(0xFF45D8FF)
    val middle = Color(0xFF548CFF)
    val end = Color(0xFFA66CFF)
    return if (value < 0.5f) lerpColor(start, middle, value * 2f) else lerpColor(middle, end, (value - 0.5f) * 2f)
}

private fun lerpColor(from: Color, to: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = from.alpha + (to.alpha - from.alpha) * t,
    )
}
