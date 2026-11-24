package io.github.mangi.nexo.ui.voice

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val RingColors = listOf(Color(0xFF70C0FF), Color(0xFF5EF1BC), Color(0xFF82DFEF))

/** The same hollow light ring is used for dictation, the drop target, and notebook recording. */
@Composable
internal fun ComposerVoiceOrb(
    active: Boolean,
    level: () -> Float,
    modifier: Modifier = Modifier,
    emphasis: () -> Float = { 0f },
) {
    val phase = remember { mutableFloatStateOf(0f) }
    val path = remember { Path() }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { phase.floatValue = ((it - start) % 12_000_000_000L) / 12_000_000_000f * (2 * PI).toFloat() }
    }
    Canvas(modifier) {
        val unit = size.minDimension / 112f
        val time = phase.floatValue
        val energy = level().coerceIn(0f, 1f)
        val bright = emphasis().coerceIn(0f, 1f)
        val radius = (33f + energy * 4f + bright * 2f) * unit
        val origin = Offset(size.width / 2, size.height / 2)
        for ((track, color) in RingColors.withIndex()) {
            path.rewind()
            for (step in 0 until 72) {
                val angle = step * (2 * PI / 72).toFloat()
                val offset = track * 2.09f
                val wave = sin(angle * 3 + offset + time) * (3.7f + 2f * energy) +
                    cos(angle * 2 - offset - time) * 4.8f + sin(angle * 5 + offset - time * 2) * 1.2f
                val x = origin.x + cos(angle) * (radius + wave * unit)
                val y = origin.y + sin(angle) * (radius + wave * unit)
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color.copy(alpha = .045f + bright * .035f), style = Stroke(22 * unit))
            drawPath(path, color.copy(alpha = .095f + bright * .06f), style = Stroke(14 * unit))
            drawPath(path, color.copy(alpha = .18f + bright * .08f), style = Stroke(8.5f * unit))
            drawPath(path, color.copy(alpha = .34f + bright * .12f), style = Stroke(4.7f * unit))
            drawPath(path, color.copy(alpha = .66f + bright * .15f), style = Stroke(2.5f * unit))
            drawPath(path, Color.White.copy(alpha = .23f + bright * .09f), style = Stroke(1.15f * unit))
        }
    }
}
