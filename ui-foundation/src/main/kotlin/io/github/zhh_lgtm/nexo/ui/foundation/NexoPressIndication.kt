package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Calibration parameters for Nexo's unified press highlight & radial ripple indication.
 * Faster attack and clearer contrast than Miuix's default flat 0.10f wash, while staying
 * balanced across Light/Dark and Classic/Liquid Glass surfaces.
 */
@Immutable
data class NexoPressIndicationSpec(
    val color: Color,
    val washAlpha: Float,
    val rippleAlpha: Float,
    val cornerRadiusDp: Float = 0f,
    val rowInsetHorizontalDp: Float = 0f,
    val rowInsetVerticalDp: Float = 0f,
    val attackDurationMs: Int = 48,
    val expandDurationMs: Int = 175,
    val releaseDurationMs: Int = 170,
)

fun resolveNexoPressIndicationSpec(
    isDark: Boolean,
    isGlass: Boolean,
    onSurface: Color,
): NexoPressIndicationSpec {
    val baseColor = if (isDark) Color.White else onSurface
    val washAlpha = when {
        isDark && isGlass -> 0.15f
        isDark -> 0.13f
        isGlass -> 0.11f
        else -> 0.10f
    }
    val rippleAlpha = when {
        isDark && isGlass -> 0.21f
        isDark -> 0.18f
        isGlass -> 0.16f
        else -> 0.14f
    }
    return NexoPressIndicationSpec(
        color = baseColor,
        washAlpha = washAlpha,
        rippleAlpha = rippleAlpha,
    )
}

@Composable
fun rememberNexoPressIndication(
    colorOverride: Color = Color.Unspecified,
    cornerRadiusDp: Float = 0f,
    rowInsetHorizontalDp: Float = 0f,
    rowInsetVerticalDp: Float = 0f,
): IndicationNodeFactory {
    val tokens = LocalNexoThemeTokens.current
    val onSurface = MiuixTheme.colorScheme.onSurface
    val resolved = remember(
        tokens.isDark,
        tokens.isGlass,
        onSurface,
        colorOverride,
        cornerRadiusDp,
        rowInsetHorizontalDp,
        rowInsetVerticalDp,
    ) {
        val base = resolveNexoPressIndicationSpec(
            isDark = tokens.isDark,
            isGlass = tokens.isGlass,
            onSurface = onSurface,
        ).copy(
            cornerRadiusDp = cornerRadiusDp.coerceAtLeast(0f),
            rowInsetHorizontalDp = rowInsetHorizontalDp.coerceAtLeast(0f),
            rowInsetVerticalDp = rowInsetVerticalDp.coerceAtLeast(0f),
        )
        if (colorOverride != Color.Unspecified) base.copy(color = colorOverride) else base
    }
    return remember(resolved) { NexoPressIndication(resolved) }
}

private class NexoPressIndication(
    private val spec: NexoPressIndicationSpec,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        NexoPressIndicationNode(interactionSource, spec)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is NexoPressIndication && other.spec == spec
    }

    override fun hashCode(): Int = spec.hashCode()
}

private class NexoPressIndicationNode(
    private val interactionSource: InteractionSource,
    private val spec: NexoPressIndicationSpec,
) : Modifier.Node(), DrawModifierNode {
    // Lazily allocated on first press so untouched items carry ZERO Animatable / SnapshotState overhead.
    private var washProgress: Animatable<Float, AnimationVector1D>? = null
    private var rippleAlphaProgress: Animatable<Float, AnimationVector1D>? = null
    private var rippleRadiusProgress: Animatable<Float, AnimationVector1D>? = null
    private var isAnimating: Boolean = false
    private var pressCenter: Offset? = null
    private var activeAnimJob: Job? = null

    private var cachedBrush: Brush? = null
    private var cachedBrushOrigin: Offset = Offset.Unspecified
    private var cachedBrushRadius: Float = -1f
    private var cachedBrushAlpha: Float = -1f
    private var cachedClipPath: Path? = null
    private var cachedClipSize: Size = Size.Unspecified

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> onPress(interaction.pressPosition)
                    is PressInteraction.Release -> onRelease()
                    is PressInteraction.Cancel -> onCancel()
                }
            }
        }
    }

    override fun onDetach() {
        activeAnimJob?.cancel()
        activeAnimJob = null
        isAnimating = false
        pressCenter = null
        cachedBrush = null
    }

    private fun ensureWash(): Animatable<Float, AnimationVector1D> =
        washProgress ?: Animatable(0f).also { washProgress = it }

    private fun ensureRippleAlpha(): Animatable<Float, AnimationVector1D> =
        rippleAlphaProgress ?: Animatable(0f).also { rippleAlphaProgress = it }

    private fun ensureRippleRadius(): Animatable<Float, AnimationVector1D> =
        rippleRadiusProgress ?: Animatable(0f).also { rippleRadiusProgress = it }

    private fun finishAnimation() {
        isAnimating = false
        pressCenter = null
        cachedBrush = null
        if (isAttached) invalidateDraw()
    }

    private fun onPress(position: Offset) {
        pressCenter = position
        val wash = ensureWash()
        val rippleAlpha = ensureRippleAlpha()
        val rippleRadius = ensureRippleRadius()
        if (!isAnimating) {
            isAnimating = true
            invalidateDraw()
        }
        activeAnimJob?.cancel()
        activeAnimJob = coroutineScope.launch {
            rippleRadius.snapTo(0.18f)
            launch {
                wash.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = spec.attackDurationMs, easing = FastOutSlowInEasing),
                )
            }
            launch {
                rippleAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = spec.attackDurationMs, easing = FastOutSlowInEasing),
                )
            }
            launch {
                rippleRadius.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = spec.expandDurationMs, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    private fun onRelease() {
        val wash = washProgress
        val rippleAlpha = rippleAlphaProgress
        val rippleRadius = rippleRadiusProgress
        if (!isAnimating && wash == null && rippleAlpha == null) return
        val activeWash = wash ?: ensureWash()
        val activeAlpha = rippleAlpha ?: ensureRippleAlpha()
        val activeRadius = rippleRadius ?: ensureRippleRadius()
        activeAnimJob?.cancel()
        activeAnimJob = coroutineScope.launch {
            // Fast taps inside LazyColumn emit Press + Release back-to-back; ensure a crisp visible peak first.
            if (activeWash.value < 0.72f) {
                val boostWash = launch {
                    activeWash.animateTo(
                        targetValue = 0.90f,
                        animationSpec = tween(durationMillis = 40, easing = FastOutSlowInEasing),
                    )
                }
                val boostAlpha = launch {
                    activeAlpha.animateTo(
                        targetValue = 0.92f,
                        animationSpec = tween(durationMillis = 40, easing = FastOutSlowInEasing),
                    )
                }
                val boostRadius = launch {
                    activeRadius.animateTo(
                        targetValue = 0.78f,
                        animationSpec = tween(durationMillis = 56, easing = FastOutSlowInEasing),
                    )
                }
                boostWash.join()
                boostAlpha.join()
                boostRadius.join()
            }
            val endRadius = launch {
                activeRadius.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = spec.releaseDurationMs, easing = FastOutSlowInEasing),
                )
            }
            val endWash = launch {
                activeWash.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = spec.releaseDurationMs, easing = FastOutSlowInEasing),
                )
            }
            val endAlpha = launch {
                activeAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = spec.releaseDurationMs, easing = FastOutSlowInEasing),
                )
            }
            endRadius.join()
            endWash.join()
            endAlpha.join()
            finishAnimation()
        }
    }

    private fun onCancel() {
        val wash = washProgress
        val rippleAlpha = rippleAlphaProgress
        if (!isAnimating && wash == null && rippleAlpha == null) return
        activeAnimJob?.cancel()
        activeAnimJob = coroutineScope.launch {
            val endWash = wash?.let {
                launch {
                    it.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 105, easing = FastOutSlowInEasing),
                    )
                }
            }
            val endAlpha = rippleAlpha?.let {
                launch {
                    it.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 105, easing = FastOutSlowInEasing),
                    )
                }
            }
            endWash?.join()
            endAlpha?.join()
            finishAnimation()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // Idle fast-path: skip ALL snapshot reads and allocations when not actively animating.
        if (!isAnimating) return
        val wash = washProgress?.value ?: 0f
        val rippleAlpha = rippleAlphaProgress?.value ?: 0f
        if (wash <= 0.002f && rippleAlpha <= 0.002f) return
        val drawOverlay: DrawScope.() -> Unit = {
            if (wash > 0.002f) {
                drawRect(color = spec.color.copy(alpha = (spec.washAlpha * wash).coerceIn(0f, 0.36f)))
            }
            if (rippleAlpha > 0.002f) {
                val origin = pressCenter ?: center
                val maxRadius = (hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 0.76f).coerceAtLeast(1f)
                val radiusProgress = rippleRadiusProgress?.value ?: 1f
                val radius = (maxRadius * radiusProgress.coerceIn(0.12f, 1f)).coerceAtLeast(1f)
                val alpha = (spec.rippleAlpha * rippleAlpha).coerceIn(0f, 0.40f)
                val brush = if (
                    cachedBrush != null &&
                    cachedBrushOrigin == origin &&
                    abs(cachedBrushRadius - radius) < 0.75f &&
                    abs(cachedBrushAlpha - alpha) < 0.004f
                ) {
                    cachedBrush!!
                } else {
                    Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to spec.color.copy(alpha = alpha),
                            0.68f to spec.color.copy(alpha = alpha * 0.45f),
                            1.0f to Color.Transparent,
                        ),
                        center = origin,
                        radius = radius,
                    ).also {
                        cachedBrush = it
                        cachedBrushOrigin = origin
                        cachedBrushRadius = radius
                        cachedBrushAlpha = alpha
                    }
                }
                drawCircle(brush = brush, radius = radius, center = origin)
            }
        }
        val radiusPx = (spec.cornerRadiusDp * density).coerceAtMost(minOf(size.width, size.height) * 0.48f)
        if (radiusPx > 0.5f) {
            val isWideRow = size.width > 120f * density && size.height >= 36f * density
            val insetH = if (isWideRow) (spec.rowInsetHorizontalDp * density).coerceAtMost(size.width * 0.08f) else 0f
            val insetV = if (isWideRow) (spec.rowInsetVerticalDp * density).coerceAtMost(size.height * 0.14f) else 0f
            val path = if (cachedClipPath != null && cachedClipSize == size) {
                cachedClipPath!!
            } else {
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = insetH,
                            top = insetV,
                            right = (size.width - insetH).coerceAtLeast(insetH + 1f),
                            bottom = (size.height - insetV).coerceAtLeast(insetV + 1f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        ),
                    )
                }.also {
                    cachedClipPath = it
                    cachedClipSize = size
                }
            }
            clipPath(path) { drawOverlay() }
        } else {
            clipRect { drawOverlay() }
        }
    }
}
