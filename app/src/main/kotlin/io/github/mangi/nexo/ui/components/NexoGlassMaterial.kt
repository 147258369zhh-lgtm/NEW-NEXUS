package io.github.mangi.nexo.ui.components

import android.app.ActivityManager
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.AppearancePerformanceMode
import io.github.mangi.nexo.data.model.AppearanceSkin
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalBlurEnabled
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.basic.SliderColors
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SwitchColors
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.progressiveTextureBlurEffect
import top.yukonga.miuix.kmp.blur.runtimeShaderEffect
import top.yukonga.miuix.kmp.blur.textureBlurEffect
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The scrolling body is captured once; cards never capture their own descendants. */
internal val LocalNexoBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

internal data class GlassRenderPolicy(val sampleBackdrop: Boolean, val refract: Boolean)

internal fun glassRenderPolicy(
    skin: AppearanceSkin,
    blurEnabled: Boolean,
    shaderSupported: Boolean,
    hardwareAccelerated: Boolean,
    lowRamDevice: Boolean,
    refractionEnabled: Boolean = true,
    performanceMode: AppearancePerformanceMode = AppearancePerformanceMode.BALANCED,
): GlassRenderPolicy {
    if (performanceMode == AppearancePerformanceMode.ULTRA_SMOOTH) {
        return GlassRenderPolicy(sampleBackdrop = false, refract = false)
    }
    val sample = skin.isGlass && blurEnabled && shaderSupported && hardwareAccelerated && !lowRamDevice
    return GlassRenderPolicy(sample, sample && skin == AppearanceSkin.LIQUID_GLASS && refractionEnabled)
}

@Composable
internal fun rememberGlassRenderPolicy(): GlassRenderPolicy {
    val context = LocalContext.current
    val appearance = LocalAppearanceSettings.current
    val lowRam = remember(context.applicationContext) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    return glassRenderPolicy(
        skin = LocalNexoDesignTokens.current.skin,
        blurEnabled = LocalBlurEnabled.current,
        shaderSupported = isRuntimeShaderSupported(),
        hardwareAccelerated = LocalView.current.isHardwareAccelerated,
        lowRamDevice = lowRam,
        refractionEnabled = appearance.glassRefractionEnabled,
        performanceMode = appearance.performanceMode,
    )
}

/**
 * 旗舰级光学实时采样玻璃背景层（单遍矢量双峰微切边，彻底移除高开销 BloomStroke 模糊描边）：
 * - CLEAR（全透晶玻）：高透清亮中心、饱和度提纯、0.65dp 对角双峰锋利水晶唇线与边缘透镜折射；
 * - FROSTED（柔雾毛玻璃）：细腻丝绒乳雾漫反射、温润左上内高光与低对比收边；
 * - 完整响应用户的透度倍率、模糊倍率、高光切边锐度、圆角缩放与性能档位。
 */
@Composable
internal fun NexoGlassBackdrop(
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = LocalNexoBackdrop.current,
    cornerRadius: Dp = 20.dp,
    selected: Boolean = false,
    refract: Boolean = true,
    progressive: Boolean = false,
    intensity: Float = 1f,
) {
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val policy = rememberGlassRenderPolicy()
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val scaledCorner = if (cornerRadius > 0.dp) (cornerRadius.value * tokens.cornerRadiusScale).dp else 0.dp
    val borderScale = tokens.borderIntensity
    val maxBlurCap = if (appearance.performanceMode == AppearancePerformanceMode.MAX_FIDELITY) 32f else 20f
    val effectiveAlpha = when {
        selected -> (tokens.glassAlpha * if (clear) 1.24f else 1.10f).coerceIn(0.03f, 0.92f)
        else -> tokens.glassAlpha.coerceIn(0.02f, 0.92f)
    }
    val shape = remember(scaledCorner) { smoothShape(scaledCorner) }
    val blurColors = remember(clear, dark, effectiveAlpha, selected, intensity) {
        when {
            clear && !dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color.White.copy(alpha = (effectiveAlpha * 0.68f * intensity).coerceIn(0.02f, 0.42f)),
                        BlurBlendMode.Screen,
                    ),
                    BlendColorEntry(
                        Color(0xFFFCFCFE).copy(alpha = (effectiveAlpha * 0.52f * intensity).coerceIn(0.02f, 0.56f)),
                        BlurBlendMode.SrcOver,
                    ),
                ),
                brightness = 0.012f,
                contrast = 1.03f,
                saturation = 1.28f,
            )
            clear && dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color(0xFF101218).copy(alpha = (effectiveAlpha * 0.92f * intensity).coerceIn(0.04f, 0.72f)),
                        BlurBlendMode.SrcOver,
                    ),
                    BlendColorEntry(
                        Color.White.copy(alpha = (if (selected) 0.06f else 0.028f) * intensity.coerceAtMost(1.05f)),
                        BlurBlendMode.Screen,
                    ),
                ),
                brightness = 0.010f,
                contrast = 1.04f,
                saturation = 1.24f,
            )
            !clear && !dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color.White.copy(alpha = (effectiveAlpha * 0.55f * intensity).coerceIn(0.06f, 0.55f)),
                        BlurBlendMode.Screen,
                    ),
                    BlendColorEntry(
                        Color(0xFFF8F9FB).copy(alpha = (effectiveAlpha * 0.78f * intensity).coerceIn(0.08f, 0.82f)),
                        BlurBlendMode.SrcOver,
                    ),
                ),
                brightness = 0.020f,
                contrast = 0.99f,
                saturation = 1.20f,
            )
            else -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color(0xFF14161D).copy(alpha = (effectiveAlpha * 0.90f * intensity).coerceIn(0.10f, 0.86f)),
                        BlurBlendMode.SrcOver,
                    ),
                    BlendColorEntry(
                        Color(0xFF282C36).copy(alpha = 0.11f * intensity.coerceAtMost(1.05f)),
                        BlurBlendMode.Screen,
                    ),
                ),
                brightness = 0.016f,
                contrast = 1.02f,
                saturation = 1.16f,
            )
        }
    }

    val material = remember(
        policy, backdrop, shape, scaledCorner, clear, dark, effectiveAlpha, selected,
        tokens.glassTint, tokens.blurRadius, tokens.glassNoiseCoefficient, borderScale, maxBlurCap,
        colors.primary, blurColors, progressive, refract,
    ) {
        val rimLightTop = Color.White.copy(
            alpha = (when {
                clear && !dark -> 0.82f
                clear && dark -> 0.36f
                !dark -> 0.68f
                else -> 0.22f
            } * borderScale).coerceIn(0f, 1f),
        )
        val rimLightMid = Color.White.copy(
            alpha = ((if (dark) 0.03f else 0.10f) * borderScale).coerceIn(0f, 0.45f),
        )
        val rimLightBottom = Color.White.copy(
            alpha = (when {
                clear && !dark -> 0.36f
                clear && dark -> 0.14f
                !dark -> 0.20f
                else -> 0.07f
            } * borderScale).coerceIn(0f, 0.85f),
        )
        val outerHairline = when {
            selected -> colors.primary.copy(alpha = ((if (dark) 0.42f else 0.28f) * borderScale.coerceAtLeast(0.35f)).coerceIn(0f, 0.85f))
            dark -> Color.White.copy(alpha = ((if (clear) 0.11f else 0.08f) * borderScale).coerceIn(0f, 0.40f))
            else -> Color(0xFF0F172A).copy(alpha = ((if (clear) 0.08f else 0.065f) * borderScale).coerceIn(0f, 0.30f))
        }
        val topSheenAlpha = when {
            dark && clear -> 0.065f
            dark -> 0.038f
            clear -> 0.14f
            else -> 0.11f
        }

        if (policy.sampleBackdrop && backdrop != null && tokens.blurRadius > 0.5.dp) {
            Modifier.drawWithContent {
                if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                    drawContent()
                } else {
                    drawRoundRect(
                        tokens.glassTint.copy(alpha = if (dark) 0.84f else 0.88f),
                        cornerRadius = CornerRadius(scaledCorner.toPx()),
                    )
                }
            }.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    val blur = tokens.blurRadius.value.coerceIn(2f, maxBlurCap)
                    val noise = if (maxBlurCap <= 20f) tokens.glassNoiseCoefficient * 0.65f else tokens.glassNoiseCoefficient
                    if (progressive) {
                        progressiveTextureBlurEffect(
                            blurRadiusX = blur,
                            blurRadiusY = blur,
                            gradient = ProgressiveBlur.Top.copy(curve = 2.0f),
                            noiseCoefficient = noise,
                            colors = blurColors,
                        )
                    } else {
                        textureBlurEffect(
                            blurRadiusX = blur,
                            blurRadiusY = blur,
                            noiseCoefficient = noise,
                            colors = blurColors,
                        )
                    }
                    if (policy.refract && clear && refract && scaledCorner > 0.dp && size.width > 4f && size.height > 4f) {
                        val scaled = computeScaledLensUniforms(
                            widthPx = size.width,
                            heightPx = size.height,
                            paddingPx = padding,
                            radiusPx = scaledCorner.toPx(),
                            rimPx = 10.5.dp.toPx(),
                            bendPx = 3.6.dp.toPx(),
                            downscaleFactor = downscaleFactor,
                        )
                        if (scaled != null) {
                            runtimeShaderEffect("nexo-lens-v2", NexoLensShader, "source") {
                                setFloatUniform("extent", scaled.extentWidth, scaled.extentHeight)
                                setFloatUniform("inset", scaled.inset)
                                setFloatUniform("radius", scaled.radius)
                                setFloatUniform("rim", scaled.rim)
                                setFloatUniform("bend", scaled.bend)
                            }
                        }
                    }
                },
                highlight = null,
                onDrawSurface = {
                    val sheenEnd = (size.height * 0.38f).coerceAtLeast(1f)
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = topSheenAlpha), Color.Transparent),
                            startY = 0f,
                            endY = sheenEnd,
                        ),
                    )
                    if (scaledCorner > 0.dp && borderScale > 0.02f) {
                        val radiusPx = scaledCorner.toPx().coerceAtMost(size.minDimension * 0.5f)
                        val outerW = 0.5.dp.toPx()
                        val innerW = (if (clear) 0.68.dp else 0.62.dp).toPx()
                        val inset = outerW + innerW * 0.5f
                        drawRoundRect(
                            color = outerHairline,
                            topLeft = Offset(outerW * 0.5f, outerW * 0.5f),
                            size = Size((size.width - outerW).coerceAtLeast(0f), (size.height - outerW).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(radiusPx),
                            style = Stroke(width = outerW),
                        )
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                listOf(rimLightTop, rimLightMid, rimLightBottom),
                                start = Offset.Zero,
                                end = Offset(size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f)),
                            ),
                            topLeft = Offset(inset, inset),
                            size = Size((size.width - inset * 2f).coerceAtLeast(0f), (size.height - inset * 2f).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius((radiusPx - inset).coerceAtLeast(0f)),
                            style = Stroke(width = innerW),
                        )
                    }
                },
            )
        } else {
            val fallbackBase = (effectiveAlpha + if (clear) 0.36f else 0.24f).coerceIn(0.16f, 0.95f)
            val staticTop = if (dark) {
                Color(0xFF1D2028).copy(alpha = (fallbackBase + 0.06f).coerceAtMost(0.96f))
            } else {
                Color.White.copy(alpha = (fallbackBase + 0.08f).coerceAtMost(0.97f))
            }
            val staticBot = if (dark) {
                Color(0xFF12141B).copy(alpha = fallbackBase)
            } else {
                Color(0xFFF4F5F8).copy(alpha = fallbackBase)
            }
            Modifier
                .clip(shape)
                .drawWithCache {
                    val safeW = size.width.coerceAtLeast(1f)
                    val safeH = size.height.coerceAtLeast(1f)
                    val fillBrush = Brush.verticalGradient(listOf(staticTop, staticBot))
                    val rimBrush = Brush.linearGradient(
                        listOf(rimLightTop, rimLightMid, rimLightBottom),
                        start = Offset.Zero,
                        end = Offset(safeW, safeH),
                    )
                    val radiusPx = scaledCorner.toPx().coerceAtMost(size.minDimension * 0.5f)
                    val outerW = 0.5.dp.toPx()
                    val innerW = 0.65.dp.toPx()
                    val inset = outerW + innerW * 0.5f
                    onDrawWithContent {
                        drawRoundRect(fillBrush, cornerRadius = CornerRadius(radiusPx))
                        drawContent()
                        if (scaledCorner > 0.dp && borderScale > 0.02f) {
                            drawRoundRect(
                                color = outerHairline,
                                topLeft = Offset(outerW * 0.5f, outerW * 0.5f),
                                size = Size((size.width - outerW).coerceAtLeast(0f), (size.height - outerW).coerceAtLeast(0f)),
                                cornerRadius = CornerRadius(radiusPx),
                                style = Stroke(width = outerW),
                            )
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = Offset(inset, inset),
                                size = Size((size.width - inset * 2f).coerceAtLeast(0f), (size.height - inset * 2f).coerceAtLeast(0f)),
                                cornerRadius = CornerRadius((radiusPx - inset).coerceAtLeast(0f)),
                                style = Stroke(width = innerW),
                            )
                        }
                    }
                }
        }
    }
    Box(modifier.then(material))
}

/**
 * 在独立系统 Dialog 窗口上启用 Android 12+/13+ 原生高斯窗口后景模糊（`FLAG_BLUR_BEHIND`），
 * 为无法采样同窗口 Compose LayerBackdrop 的二级/三级孤立系统弹窗补齐真实后景毛玻璃虚化。
 */
@Composable
internal fun ApplyDialogWindowGlassBlur(blurRadius: Dp = LocalNexoDesignTokens.current.blurRadius) {
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val policy = rememberGlassRenderPolicy()
    val view = LocalView.current
    val density = LocalDensity.current
    val blurPx = with(density) { blurRadius.toPx().toInt() }.coerceIn(12, 84)
    DisposableEffect(view, glass, policy.sampleBackdrop, blurPx) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val applied = if (window != null && glass && policy.sampleBackdrop) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = blurPx
                }
                true
            }.getOrDefault(false)
        } else {
            false
        }
        onDispose {
            if (applied && window != null) {
                runCatching {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = window.attributes.apply {
                        blurBehindRadius = 0
                    }
                }
            }
        }
    }
}

internal fun Dp.scaledNexoCorner(scale: Float): Dp = (this * scale).coerceAtLeast(4.dp)

/**
 * 全软件统一的光学表面修饰器：自动区分「经典微雕」与「清透液晶（全透晶玻 / 柔雾毛玻璃）」。
 * 1. 支持 20%~180% 宽幅表面遮罩透度、0%~160% 边缘高光锐度、70%~135% 全局圆角曲率与立体投影开关；
 * 2. 经典皮肤采用温润白瓷 / 曜石石墨微斜切顶光，支持半透明自定义；
 * 3. 玻璃皮肤移除过厚的粉笔感白框与遮罩下限钳位，改为 0.62dp 钻石级微斜切双峰边缘。
 */
@Composable
internal fun Modifier.nexoGlassSurface(
    cornerRadius: Dp = 18.dp,
    accent: Color = MiuixTheme.colorScheme.primary,
    elevated: Boolean = false,
    selected: Boolean = false,
    shadowElevation: Dp = 3.dp,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current.normalized()
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val opacityMul = appearance.glassOpacityMultiplier
    val borderMul = tokens.borderIntensity
    val scaledRadius = cornerRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val shape = remember(scaledRadius) { smoothShape(scaledRadius) }
    val shadowMul = appearance.shadowIntensity.coerceIn(0f, 1.8f)
    val allowShadow = tokens.surfaceShadowEnabled &&
        shadowMul > 0.02f &&
        appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH &&
        shadowElevation > 0.dp

    if (!glass) {
        val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.20f, 1f)
        val topFill = when {
            selected -> accent.copy(alpha = if (dark) 0.16f else 0.10f)
            dark && appearance.pureBlackEnabled -> if (elevated) Color(0xFF14161D).copy(alpha = classicAlpha) else Color(0xFF0E1016).copy(alpha = classicAlpha)
            dark -> if (elevated) Color(0xFF20232D).copy(alpha = classicAlpha) else Color(0xFF1A1D26).copy(alpha = classicAlpha)
            else -> Color.White.copy(alpha = classicAlpha)
        }
        val botFill = when {
            selected -> accent.copy(alpha = if (dark) 0.10f else 0.06f)
            dark && appearance.pureBlackEnabled -> if (elevated) Color(0xFF101218).copy(alpha = classicAlpha) else Color(0xFF0A0C11).copy(alpha = classicAlpha)
            dark -> if (elevated) Color(0xFF1A1D26).copy(alpha = classicAlpha) else Color(0xFF151820).copy(alpha = classicAlpha)
            elevated -> Color(0xFFFCFDFF).copy(alpha = classicAlpha)
            else -> Color(0xFFF9FAFC).copy(alpha = classicAlpha)
        }
        val outerColor = if (selected) {
            accent.copy(alpha = (if (dark) 0.45f else 0.34f) * borderMul.coerceAtLeast(0.35f))
        } else {
            colors.outline.copy(alpha = ((if (dark) 0.34f else 0.52f) * borderMul).coerceIn(0f, 0.95f))
        }
        val innerLipTop = Color.White.copy(
            alpha = ((if (dark) 0.08f else 0.86f) * borderMul).coerceIn(0f, 1f),
        )
        return this
            .then(
                if (allowShadow) {
                    Modifier.shadow(
                        elevation = (shadowElevation.value * shadowMul).dp.coerceAtMost(8.dp),
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = (if (dark) 0.22f else 0.036f) * shadowMul.coerceAtMost(1.4f)),
                        spotColor = Color.Black.copy(alpha = (if (dark) 0.28f else 0.052f) * shadowMul.coerceAtMost(1.4f)),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .drawWithCache {
                val safeH = size.height.coerceAtLeast(1f)
                val faceBrush = Brush.verticalGradient(listOf(topFill, botFill))
                val radiusPx = scaledRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
                val cr = CornerRadius(radiusPx)
                val strokeScale = borderMul.coerceIn(0.35f, 1.85f)
                val outerPx = (0.5f * strokeScale).dp.toPx()
                val innerPx = (0.55f * strokeScale).dp.toPx()
                val insetPx = outerPx + innerPx * 0.5f
                val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
                val topBevelBrush = Brush.verticalGradient(
                    listOf(innerLipTop, Color.Transparent),
                    startY = 0f,
                    endY = (safeH * 0.52f).coerceAtLeast(1f),
                )
                onDrawWithContent {
                    drawRoundRect(faceBrush, cornerRadius = cr)
                    drawContent()
                    if (outerColor.alpha > 0.005f) {
                        drawRoundRect(
                            color = outerColor,
                            topLeft = Offset(outerPx * 0.5f, outerPx * 0.5f),
                            size = Size(
                                (size.width - outerPx).coerceAtLeast(0f),
                                (size.height - outerPx).coerceAtLeast(0f),
                            ),
                            cornerRadius = cr,
                            style = Stroke(width = outerPx),
                        )
                    }
                    if (innerLipTop.alpha > 0.01f) {
                        drawRoundRect(
                            brush = topBevelBrush,
                            topLeft = Offset(insetPx, insetPx),
                            size = Size(
                                (size.width - insetPx * 2f).coerceAtLeast(0f),
                                (size.height - insetPx * 2f).coerceAtLeast(0f),
                            ),
                            cornerRadius = innerCr,
                            style = Stroke(width = innerPx),
                        )
                    }
                }
            }
    }

    val baseAlpha = when {
        selected && clear -> if (dark) 0.28f else 0.38f
        selected -> if (dark) 0.52f else 0.66f
        clear && elevated -> if (dark) 0.32f else 0.44f
        clear -> if (dark) 0.22f else 0.32f
        elevated -> if (dark) 0.62f else 0.72f
        else -> if (dark) 0.52f else 0.62f
    } * opacityMul

    val clampedAlpha = baseAlpha.coerceIn(0.04f, 0.95f)
    val topAlpha = (clampedAlpha + (if (clear) 0.06f else 0.09f) * opacityMul.coerceAtMost(1.2f)).coerceIn(0.06f, 0.96f)
    val botAlpha = (clampedAlpha * 0.90f).coerceIn(0.03f, 0.93f)
    val baseFill = if (selected) {
        accent.copy(alpha = if (dark) 0.22f else 0.11f)
    } else {
        Color.Transparent
    }
    val topFill = when {
        dark && clear -> Color(0xFF1D202A).copy(alpha = topAlpha)
        dark -> Color(0xFF21242E).copy(alpha = topAlpha)
        clear -> Color.White.copy(alpha = topAlpha)
        else -> Color.White.copy(alpha = topAlpha)
    }
    val botFill = when {
        dark && clear -> Color(0xFF12141C).copy(alpha = botAlpha)
        dark -> Color(0xFF15171F).copy(alpha = botAlpha)
        clear -> Color(0xFFF9FAFC).copy(alpha = botAlpha)
        else -> Color(0xFFF5F6F9).copy(alpha = botAlpha)
    }

    val outerHairline = if (selected) {
        accent.copy(alpha = ((if (dark) 0.56f else 0.42f) * borderMul.coerceAtLeast(0.4f)).coerceIn(0f, 1f))
    } else if (dark) {
        Color.White.copy(alpha = ((if (clear) 0.13f else 0.10f) * borderMul).coerceIn(0f, 0.65f))
    } else {
        Color(0xFF475569).copy(alpha = ((if (clear) 0.12f else 0.09f) * borderMul).coerceIn(0f, 0.55f))
    }

    val rimTop = if (selected) {
        accent.copy(alpha = ((if (dark) 0.68f else 0.52f) * borderMul.coerceAtLeast(0.4f)).coerceIn(0f, 1f))
    } else {
        Color.White.copy(
            alpha = ((if (dark) (if (clear) 0.30f else 0.22f) else (if (clear) 0.78f else 0.68f)) * borderMul).coerceIn(0f, 1f),
        )
    }
    val rimMid = Color.White.copy(
        alpha = ((if (dark) 0.04f else (if (clear) 0.10f else 0.14f)) * borderMul).coerceIn(0f, 0.75f),
    )
    val rimBot = Color.White.copy(
        alpha = ((if (dark) (if (clear) 0.12f else 0.06f) else (if (clear) 0.32f else 0.20f)) * borderMul).coerceIn(0f, 0.85f),
    )

    return this
        .then(
            if (allowShadow) {
                Modifier.shadow(
                    elevation = (shadowElevation.value * shadowMul).dp.coerceAtMost(10.dp),
                    shape = shape,
                    clip = false,
                    ambientColor = if (selected) accent.copy(alpha = 0.12f) else Color.Black.copy(alpha = (if (dark) 0.24f else if (clear) 0.036f else 0.048f) * shadowMul.coerceAtMost(1.4f)),
                    spotColor = if (selected) accent.copy(alpha = 0.18f) else Color.Black.copy(alpha = (if (dark) 0.30f else if (clear) 0.048f else 0.064f) * shadowMul.coerceAtMost(1.4f)),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .drawWithCache {
            val safeW = size.width.coerceAtLeast(1f)
            val safeH = size.height.coerceAtLeast(1f)
            val diagonalGlass = Brush.linearGradient(
                listOf(topFill, botFill),
                start = Offset.Zero,
                end = Offset(safeW * 0.85f, safeH),
            )
            val sheenAlphaScale = (opacityMul.coerceIn(0.35f, 1.35f) * borderMul.coerceIn(0.3f, 1.5f))
            val cornerBloom = if (clear) {
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = ((if (dark) 0.07f else 0.18f) * sheenAlphaScale).coerceIn(0f, 0.42f)),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = (safeH * 0.42f).coerceAtLeast(1f),
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = ((if (dark) 0.05f else 0.20f) * sheenAlphaScale).coerceIn(0f, 0.42f)),
                        Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(safeW * 0.58f, safeH * 0.58f),
                )
            }
            val specularStroke = Brush.linearGradient(
                listOf(rimTop, rimMid, rimBot),
                start = Offset.Zero,
                end = Offset(safeW, safeH),
            )
            val radiusPx = scaledRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val strokeScale = borderMul.coerceIn(0.35f, 1.90f)
            val outerPx = (0.48f * strokeScale).dp.toPx()
            val innerPx = (0.68f * strokeScale).dp.toPx()
            val insetPx = outerPx + innerPx * 0.5f
            val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
            onDrawWithContent {
                drawRoundRect(diagonalGlass, cornerRadius = cr)
                drawRoundRect(cornerBloom, cornerRadius = cr)
                if (selected) {
                    drawRoundRect(baseFill, cornerRadius = cr)
                }
                drawContent()
                if (borderMul > 0.02f) {
                    drawRoundRect(
                        color = outerHairline,
                        topLeft = Offset(outerPx * 0.5f, outerPx * 0.5f),
                        size = Size(
                            (size.width - outerPx).coerceAtLeast(0f),
                            (size.height - outerPx).coerceAtLeast(0f),
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = outerPx),
                    )
                    drawRoundRect(
                        brush = specularStroke,
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(
                            (size.width - insetPx * 2f).coerceAtLeast(0f),
                            (size.height - insetPx * 2f).coerceAtLeast(0f),
                        ),
                        cornerRadius = innerCr,
                        style = Stroke(width = innerPx),
                    )
                }
            }
        }
}

/**
 * 交互控件专用光学胶囊层（晶玻锐利边缘透镜 / 柔雾浮起毛玻璃 / 经典微雕瓷键）：
 * 采用 0.60dp 精密切边替代过粗白环，同时联动全局透度、高光锐度与圆角曲率。
 */
@Composable
internal fun Modifier.nexoControlSurface(
    cornerRadius: Dp = 19.dp,
    accent: Color = MiuixTheme.colorScheme.primary,
    elevated: Boolean = true,
    selected: Boolean = false,
    pressed: Boolean = false,
    shadowElevation: Dp = if (elevated) 1.5.dp else 0.dp,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current.normalized()
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val opacityMul = appearance.glassOpacityMultiplier
    val borderMul = tokens.borderIntensity
    val scaledRadius = cornerRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val shape = remember(scaledRadius) { smoothShape(scaledRadius) }
    val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.28f, 1f)

    val topFill = when {
        selected && glass -> if (dark) accent.copy(alpha = 0.28f) else accent.copy(alpha = 0.15f)
        selected -> colors.primary.copy(alpha = if (dark) 0.20f else 0.12f)
        !glass && elevated -> (if (dark) Color(0xFF282B36) else Color.White).copy(alpha = classicAlpha)
        !glass -> (if (dark) Color(0xFF21242E) else Color(0xFFF5F6FA)).copy(alpha = classicAlpha)
        elevated -> if (dark) {
            Color(0xFF252833).copy(alpha = ((if (clear) 0.38f else 0.66f) * opacityMul).coerceIn(0.08f, 0.95f))
        } else {
            Color.White.copy(alpha = ((if (clear) 0.52f else 0.80f) * opacityMul).coerceIn(0.10f, 0.96f))
        }
        else -> if (dark) {
            Color(0xFF1F222C).copy(alpha = ((if (clear) 0.32f else 0.58f) * opacityMul).coerceIn(0.08f, 0.92f))
        } else {
            Color(0xFFF9FAFC).copy(alpha = ((if (clear) 0.44f else 0.70f) * opacityMul).coerceIn(0.10f, 0.94f))
        }
    }
    val midFill = when {
        selected || !glass -> topFill
        elevated -> if (dark) {
            Color(0xFF1E212B).copy(alpha = ((if (clear) 0.30f else 0.58f) * opacityMul).coerceIn(0.06f, 0.93f))
        } else {
            Color(0xFFFAFAFC).copy(alpha = ((if (clear) 0.42f else 0.72f) * opacityMul).coerceIn(0.08f, 0.94f))
        }
        else -> if (dark) {
            Color(0xFF1A1D26).copy(alpha = ((if (clear) 0.26f else 0.54f) * opacityMul).coerceIn(0.06f, 0.91f))
        } else {
            Color(0xFFF4F5F8).copy(alpha = ((if (clear) 0.36f else 0.64f) * opacityMul).coerceIn(0.08f, 0.92f))
        }
    }
    val botFill = when {
        selected && glass -> if (dark) accent.copy(alpha = 0.18f) else accent.copy(alpha = 0.09f)
        selected -> colors.primary.copy(alpha = if (dark) 0.14f else 0.08f)
        !glass && elevated -> (if (dark) Color(0xFF21242D) else Color(0xFFF6F7FB)).copy(alpha = classicAlpha)
        !glass -> (if (dark) Color(0xFF1C1E27) else Color(0xFFECEFF4)).copy(alpha = classicAlpha)
        elevated -> if (dark) {
            Color(0xFF181B24).copy(alpha = ((if (clear) 0.32f else 0.60f) * opacityMul).coerceIn(0.06f, 0.93f))
        } else {
            Color(0xFFF4F5F8).copy(alpha = ((if (clear) 0.44f else 0.72f) * opacityMul).coerceIn(0.08f, 0.94f))
        }
        else -> if (dark) {
            Color(0xFF161922).copy(alpha = ((if (clear) 0.28f else 0.56f) * opacityMul).coerceIn(0.06f, 0.91f))
        } else {
            Color(0xFFEEEFF3).copy(alpha = ((if (clear) 0.38f else 0.66f) * opacityMul).coerceIn(0.08f, 0.92f))
        }
    }
    val pressWash = if (pressed) {
        if (dark) Color.White.copy(alpha = 0.12f) else accent.copy(alpha = 0.09f)
    } else {
        Color.Transparent
    }
    val outerHairline = when {
        selected -> accent.copy(alpha = ((if (dark) 0.54f else 0.40f) * borderMul.coerceAtLeast(0.35f)).coerceIn(0f, 1f))
        dark -> Color.White.copy(alpha = ((if (elevated) 0.15f else 0.11f) * borderMul).coerceIn(0f, 0.75f))
        elevated -> Color(0xFF475569).copy(alpha = ((if (clear) 0.14f else 0.11f) * borderMul).coerceIn(0f, 0.65f))
        else -> Color(0xFF64748B).copy(alpha = (0.10f * borderMul).coerceIn(0f, 0.55f))
    }
    val innerRimTop = when {
        selected -> Color.White.copy(alpha = ((if (dark) 0.40f else 0.88f) * borderMul.coerceAtLeast(0.35f)).coerceIn(0f, 1f))
        dark -> Color.White.copy(alpha = ((if (pressed) 0.34f else if (elevated) 0.26f else 0.14f) * borderMul).coerceIn(0f, 0.9f))
        else -> Color.White.copy(alpha = ((if (pressed) 0.96f else 0.82f) * borderMul).coerceIn(0f, 1f))
    }
    val innerRimMid = Color.White.copy(alpha = ((if (dark) 0.04f else (if (clear) 0.14f else 0.18f)) * borderMul).coerceIn(0f, 0.7f))
    val innerRimBot = when {
        selected -> accent.copy(alpha = ((if (dark) 0.24f else 0.18f) * borderMul).coerceIn(0f, 0.8f))
        dark -> Color.White.copy(alpha = ((if (clear) 0.11f else 0.05f) * borderMul).coerceIn(0f, 0.6f))
        else -> Color.White.copy(alpha = ((if (clear) 0.36f else 0.22f) * borderMul).coerceIn(0f, 0.8f))
    }

    val effectiveElevation = when {
        !tokens.surfaceShadowEnabled -> 0.dp
        appearance.performanceMode == AppearancePerformanceMode.ULTRA_SMOOTH -> 0.dp
        pressed -> 0.dp
        !elevated -> 0.dp
        else -> shadowElevation.coerceAtMost(2.5.dp)
    }

    return this
        .then(
            if (effectiveElevation > 0.dp) {
                Modifier.shadow(
                    elevation = effectiveElevation,
                    shape = shape,
                    clip = false,
                    ambientColor = if (selected) accent.copy(alpha = 0.10f) else Color.Black.copy(alpha = if (dark) 0.20f else 0.032f),
                    spotColor = if (selected) accent.copy(alpha = 0.14f) else Color.Black.copy(alpha = if (dark) 0.24f else 0.046f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .drawWithCache {
            val safeW = size.width.coerceAtLeast(1f)
            val safeH = size.height.coerceAtLeast(1f)
            val face = Brush.linearGradient(
                listOf(topFill, midFill, botFill),
                start = Offset.Zero,
                end = Offset(safeW * 0.85f, safeH),
            )
            val rim = Brush.linearGradient(
                listOf(innerRimTop, innerRimMid, innerRimBot),
                start = Offset.Zero,
                end = Offset(safeW, safeH),
            )
            val radiusPx = scaledRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val outerPx = 0.45.dp.toPx()
            val innerPx = (if (elevated) 0.62.dp else 0.50.dp).toPx()
            val insetPx = outerPx + innerPx * 0.5f
            val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
            onDrawWithContent {
                drawRoundRect(face, cornerRadius = cr)
                if (pressWash != Color.Transparent) {
                    drawRoundRect(pressWash, cornerRadius = cr)
                }
                drawContent()
                if (borderMul > 0.02f || selected) {
                    drawRoundRect(
                        color = outerHairline,
                        topLeft = Offset(outerPx * 0.5f, outerPx * 0.5f),
                        size = Size(
                            (size.width - outerPx).coerceAtLeast(0f),
                            (size.height - outerPx).coerceAtLeast(0f),
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = outerPx),
                    )
                    drawRoundRect(
                        brush = rim,
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(
                            (size.width - insetPx * 2f).coerceAtLeast(0f),
                            (size.height - insetPx * 2f).coerceAtLeast(0f),
                        ),
                        cornerRadius = innerCr,
                        style = Stroke(width = innerPx),
                    )
                }
            }
        }
}

/**
 * 内嵌小图标按钮的轻盈光晕表面：
 * 常态下完全通透无框（杜绝在卡片和输入栏上打出一排灰色镂空洞），
 * 仅在选中（selected）或手指按下（pressed）瞬间浮现柔和液态圆晕。
 */
@Composable
internal fun Modifier.nexoEmbeddedIconSurface(
    cornerRadius: Dp,
    accent: Color = MiuixTheme.colorScheme.primary,
    selected: Boolean = false,
    pressed: Boolean = false,
): Modifier {
    if (!selected && !pressed) return this
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val fill = when {
        selected && pressed -> accent.copy(alpha = if (dark) 0.30f else 0.18f)
        selected -> accent.copy(alpha = if (dark) 0.22f else 0.12f)
        dark -> Color.White.copy(alpha = 0.11f)
        else -> accent.copy(alpha = 0.09f)
    }
    val border = when {
        selected -> accent.copy(alpha = if (dark) 0.42f else 0.28f)
        dark -> Color.White.copy(alpha = 0.14f)
        else -> accent.copy(alpha = 0.16f)
    }
    return this
        .clip(shape)
        .background(fill, shape)
        .border(width = 0.5.dp, color = border, shape = shape)
}

/**
 * 全软件统一的光学立体图标按钮：
 * - [elevated] = true：悬浮晶透镜胶囊（在拥有实时采样源时自动激活折射毛玻璃，否则自动退化为高光立体胶囊）；
 * - [elevated] = false：内嵌轻盈图标钮（常态无框通透，按下/选中泛起液态圆晕）。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun NexoGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 38.dp,
    cornerRadius: Dp = size / 2,
    selected: Boolean = false,
    elevated: Boolean = true,
    accent: Color = MiuixTheme.colorScheme.primary,
    shadowElevation: Dp = if (elevated) 1.5.dp else 0.dp,
    sampleLiveBackdrop: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 顶栏/底栏本身已通过实时采样或大气渲染提供透底，小圆形图标按钮直接采用光学透镜表层即可，
    // 既能避免在 38dp 小尺寸下触发多重 GPU 模糊 FBO 与降采样错位，又与记事本按钮视觉完全一致。
    val surfaceMod = if (elevated) {
        Modifier.nexoControlSurface(
            cornerRadius = cornerRadius,
            accent = accent,
            elevated = true,
            selected = selected,
            pressed = pressed && enabled,
            shadowElevation = if (enabled) shadowElevation else 0.dp,
        )
    } else {
        Modifier.nexoEmbeddedIconSurface(
            cornerRadius = cornerRadius,
            accent = accent,
            selected = selected,
            pressed = pressed && enabled,
        )
    }
    Box(
        modifier = modifier
            .size(size)
            .nexoPressScale(
                interactionSource = interaction,
                enabled = enabled,
                pressedScale = 0.90f,
                label = "glass-icon-btn",
            )
            .then(surfaceMod)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * 全软件统一的输入域内凹材质（SearchBar、单行/多行文本域、下拉槽、密码框等）：
 * 与浮起卡片形成清晰「外凸 / 内凹」正负空间对比：顶缘带细微内暗影线，底缘带清晰镜面高光唇线。
 */
@Composable
internal fun Modifier.nexoFieldSurface(
    cornerRadius: Dp = 14.dp,
    focused: Boolean = false,
    accent: Color = MiuixTheme.colorScheme.primary,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current.normalized()
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val opacityMul = appearance.glassOpacityMultiplier
    val borderMul = tokens.borderIntensity
    val scaledRadius = cornerRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val shape = remember(scaledRadius) { smoothShape(scaledRadius) }
    val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.28f, 1f)
    val fill = when {
        !glass -> (if (dark) Color(0xFF12141B) else Color(0xFFF6F7FA)).copy(alpha = classicAlpha)
        clear -> if (dark) {
            Color(0xFF0E1016).copy(alpha = (0.38f * opacityMul).coerceIn(0.10f, 0.84f))
        } else {
            Color.White.copy(alpha = (0.48f * opacityMul).coerceIn(0.12f, 0.90f))
        }
        else -> if (dark) {
            Color(0xFF0C0E14).copy(alpha = (0.50f * opacityMul).coerceIn(0.14f, 0.88f))
        } else {
            Color(0xFFEDF0F5).copy(alpha = (0.52f * opacityMul).coerceIn(0.14f, 0.90f))
        }
    }
    val topBorder = when {
        focused -> accent.copy(alpha = 0.88f)
        !glass -> if (dark) Color.Black.copy(alpha = 0.36f) else Color(0xFF0F172A).copy(alpha = (0.09f * borderMul.coerceAtLeast(0.4f)).coerceIn(0f, 0.35f))
        clear -> if (dark) Color.Black.copy(alpha = 0.32f) else Color(0xFF334155).copy(alpha = (0.14f * borderMul.coerceAtLeast(0.35f)).coerceIn(0f, 0.45f))
        else -> if (dark) Color.Black.copy(alpha = 0.38f) else Color(0xFF334155).copy(alpha = (0.12f * borderMul.coerceAtLeast(0.35f)).coerceIn(0f, 0.42f))
    }
    val botBorder = when {
        focused -> accent.copy(alpha = 0.88f)
        !glass -> if (dark) Color.White.copy(alpha = (0.11f * borderMul).coerceIn(0f, 0.4f)) else Color.White.copy(alpha = (0.90f * borderMul).coerceIn(0f, 1f))
        clear -> if (dark) Color.White.copy(alpha = (0.18f * borderMul).coerceIn(0f, 0.6f)) else Color.White.copy(alpha = (0.76f * borderMul).coerceIn(0f, 1f))
        else -> if (dark) Color.White.copy(alpha = (0.13f * borderMul).coerceIn(0f, 0.5f)) else Color.White.copy(alpha = (0.68f * borderMul).coerceIn(0f, 1f))
    }
    val strokeW = ((if (focused) 1.35f else 0.75f) * appearance.inputBorderScale.coerceIn(0.45f, 1.75f)).dp
    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = scaledRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val sw = strokeW.toPx()
            val inset = sw * 0.5f
            val innerCr = CornerRadius((radiusPx - inset).coerceAtLeast(0f))
            val rimBrush = Brush.verticalGradient(listOf(topBorder, botBorder))
            onDrawWithContent {
                drawRoundRect(fill, cornerRadius = cr)
                drawContent()
                if (focused || borderMul > 0.02f) {
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(inset, inset),
                        size = Size(
                            (size.width - sw).coerceAtLeast(0f),
                            (size.height - sw).coerceAtLeast(0f),
                        ),
                        cornerRadius = innerCr,
                        style = Stroke(width = sw),
                    )
                }
            }
        }
}

/**
 * 缩放后传递至 AGSL Shader 的透镜几何参数。
 */
internal data class ScaledLensUniforms(
    val extentWidth: Float,
    val extentHeight: Float,
    val inset: Float,
    val radius: Float,
    val rim: Float,
    val bend: Float,
)

/**
 * 将未缩放组件尺寸与 Miuix `BackdropEffectScope.downscaleFactor` 同步换算为纹理空间坐标，
 * 避免真机开启高半径高斯模糊降采样后 Shader 越界采样产生黑块与白角。
 */
internal fun computeScaledLensUniforms(
    widthPx: Float,
    heightPx: Float,
    paddingPx: Float,
    radiusPx: Float,
    rimPx: Float,
    bendPx: Float,
    downscaleFactor: Int,
): ScaledLensUniforms? {
    val scale = downscaleFactor.coerceAtLeast(1).toFloat()
    val w = widthPx / scale
    val h = heightPx / scale
    if (w <= 2f || h <= 2f) return null
    val inset = if (scale > 1f) (paddingPx / scale).toInt().toFloat().coerceAtLeast(0f) else paddingPx.coerceAtLeast(0f)
    val minHalf = minOf(w, h) * 0.5f
    val safeRadius = (radiusPx / scale).coerceIn(0.5f, minHalf)
    val safeRim = (rimPx / scale).coerceIn(0.8f, minHalf)
    val maxBendFromInset = if (inset >= 1f) inset * 0.85f else minHalf * 0.24f
    val safeBend = (bendPx / scale).coerceIn(0f, minOf(maxBendFromInset, minHalf * 0.45f))
    return ScaledLensUniforms(
        extentWidth = w,
        extentHeight = h,
        inset = inset,
        radius = safeRadius,
        rim = safeRim,
        bend = safeBend,
    )
}

/**
 * 全软件统一的玻璃 Switch 质感配置（内凹半透明滑槽 + 晶莹浮起白球）。
 */
@Composable
internal fun nexoGlassSwitchColors(
    accent: Color = MiuixTheme.colorScheme.primary,
): SwitchColors {
    val tokens = LocalNexoDesignTokens.current
    if (!tokens.skin.isGlass) return SwitchDefaults.switchColors()
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    return SwitchDefaults.switchColors(
        checkedThumbColor = Color.White,
        uncheckedThumbColor = Color.White.copy(alpha = if (dark) 0.90f else 0.98f),
        disabledCheckedThumbColor = Color.White.copy(alpha = 0.65f),
        disabledUncheckedThumbColor = Color.White.copy(alpha = 0.45f),
        checkedTrackColor = accent.copy(
            alpha = when {
                clear && dark -> 0.68f
                clear -> 0.72f
                dark -> 0.76f
                else -> 0.80f
            },
        ),
        uncheckedTrackColor = when {
            clear && dark -> Color.White.copy(alpha = 0.16f)
            clear -> Color(0xFF64748B).copy(alpha = 0.22f)
            dark -> Color.White.copy(alpha = 0.18f)
            else -> Color(0xFF64748B).copy(alpha = 0.24f)
        },
    )
}

/**
 * 全软件统一的玻璃 Slider 质感配置（半透明凹槽 + 高亮填充轨 + 浮起白球滑块）。
 */
@Composable
internal fun nexoGlassSliderColors(
    accent: Color = MiuixTheme.colorScheme.primary,
): SliderColors {
    val tokens = LocalNexoDesignTokens.current
    if (!tokens.skin.isGlass) return SliderDefaults.sliderColors()
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    return SliderDefaults.sliderColors(
        foregroundColor = accent.copy(alpha = if (clear) 0.82f else 0.86f),
        disabledForegroundColor = accent.copy(alpha = 0.36f),
        backgroundColor = when {
            clear && dark -> Color.White.copy(alpha = 0.16f)
            clear -> Color(0xFF64748B).copy(alpha = 0.18f)
            dark -> Color.White.copy(alpha = 0.18f)
            else -> Color(0xFF64748B).copy(alpha = 0.20f)
        },
        disabledBackgroundColor = Color(0xFF64748B).copy(alpha = 0.10f),
        thumbColor = Color.White,
        disabledThumbColor = Color.White.copy(alpha = 0.56f),
    )
}

/**
 * 物理光学曲面透镜 Shader（iOS 26 边缘液态折射 + 色散 + 对角双峰高光）：
 * 1. 中心平直区（`sd < -rim`）走 1-tap 极速直采通路，保证大面积容器高帧率与文字清晰；
 * 2. 所有采样点严格钳位到 `[texMin, texMax]` 并输出合法预乘透明通道，彻底根除越界黑块；
 * 3. 保持 `(extent, inset, radius, rim, bend)` 契约不变以兼容既有单测。
 */
internal const val NexoLensShader = """
uniform shader source;
uniform float2 extent;
uniform float inset;
uniform float radius;
uniform float rim;
uniform float bend;
half4 main(float2 p) {
    float2 uv = p - float2(inset);
    float2 texMin = float2(inset) + float2(0.5);
    float2 texMax = max(float2(inset) + extent - float2(0.5), texMin);
    float2 halfSize = extent * 0.5;
    float2 centered = uv - halfSize;
    float2 q = abs(centered) - (halfSize - float2(radius));
    float2 outside = max(q, float2(0.0));
    float sd = length(outside) + min(max(q.x, q.y), 0.0) - radius;
    if (sd < -rim) {
        return source.eval(clamp(p, texMin, texMax));
    }
    float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 normal = length(outside) > 0.001 ? normalize(outside) : axis;
    normal *= sign(centered);
    float dist = clamp(abs(sd) / max(rim, 0.001), 0.0, 1.0);
    float curve = 1.0 - dist;
    float lens = curve * curve * (3.0 - 2.0 * curve);
    float2 baseSample = uv - normal * lens * bend;
    float2 chroma = normal * (lens * bend * 0.14);
    float2 sampleR = clamp(baseSample + float2(inset) + chroma, texMin, texMax);
    float2 sampleG = clamp(baseSample + float2(inset), texMin, texMax);
    float2 sampleB = clamp(baseSample + float2(inset) - chroma, texMin, texMax);
    half r = source.eval(sampleR).r;
    half4 g4 = source.eval(sampleG);
    half b = source.eval(sampleB).b;
    half4 color = half4(r, g4.g, b, g4.a);
    float2 lightVec = normalize(float2(-0.55, -0.83));
    float lightDir = dot(normal, lightVec);
    float primarySpec = pow(max(lightDir, 0.0), 1.8) * lens * 0.145;
    float secondarySpec = pow(max(-lightDir, 0.0), 2.4) * lens * 0.065;
    color.rgb = clamp(color.rgb + half3(primarySpec + secondarySpec) * g4.a, half3(0.0), half3(g4.a));
    return color;
}
"""
