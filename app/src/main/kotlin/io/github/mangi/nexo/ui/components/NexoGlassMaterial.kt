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
import androidx.compose.ui.graphics.BlendMode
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
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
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
): GlassRenderPolicy {
    val sample = skin.isGlass && blurEnabled && shaderSupported && hardwareAccelerated && !lowRamDevice
    return GlassRenderPolicy(sample, sample && skin == AppearanceSkin.LIQUID_GLASS && refractionEnabled)
}

@Composable
internal fun rememberGlassRenderPolicy(): GlassRenderPolicy {
    val context = LocalContext.current
    val lowRam = remember(context.applicationContext) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    return glassRenderPolicy(
        LocalNexoDesignTokens.current.skin, LocalBlurEnabled.current,
        isRuntimeShaderSupported(), LocalView.current.isHardwareAccelerated, lowRam,
        refractionEnabled = LocalAppearanceSettings.current.glassRefractionEnabled,
    )
}

/**
 * 旗舰级光学实时采样玻璃背景层（仅作背景层，文字与图标置于独立清晰层上方）：
 * - CLEAR（全透晶玻 / Apple Liquid Glass）：低遮罩高透、饱和度增艳、双峰镜面扫光与边缘色散折射；
 * - FROSTED（柔雾毛玻璃 / ColorOS · HyperOS · OriginOS）：深层乳雾漫反射、微粒蚀刻噪点与柔润高光描边；
 * - 自动通过 `isHardwareAccelerated` 拦截软渲染，彻底杜绝 ColorOS 截图与 Robolectric 软件画布崩溃。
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
    val policy = rememberGlassRenderPolicy()
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val effectiveAlpha = when {
        selected -> (tokens.glassAlpha * if (clear) 1.30f else 1.12f).coerceAtMost(0.84f)
        else -> tokens.glassAlpha
    }
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val blurColors = remember(clear, dark, effectiveAlpha, selected, intensity) {
        when {
            clear && !dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color.White.copy(alpha = (effectiveAlpha * 0.65f * intensity).coerceIn(0.05f, 0.16f)),
                        BlurBlendMode.Screen,
                    ),
                    BlendColorEntry(
                        Color(0xFFFCFCFE).copy(alpha = (if (selected) 0.12f else 0.055f) * intensity.coerceAtMost(1.05f)),
                        BlurBlendMode.SrcOver,
                    ),
                ),
                brightness = 0.015f,
                contrast = 1.03f,
                saturation = 1.32f,
            )
            clear && dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color(0xFF101218).copy(alpha = (effectiveAlpha * 0.85f * intensity).coerceIn(0.10f, 0.30f)),
                        BlurBlendMode.SrcOver,
                    ),
                    // 使用标准混合模式 Screen（<= 28），避免 PlusLighter (>= 100) 触发扩展 Lab Shader 拖慢 GPU
                    BlendColorEntry(
                        Color.White.copy(alpha = (if (selected) 0.08f else 0.035f) * intensity.coerceAtMost(1.05f)),
                        BlurBlendMode.Screen,
                    ),
                ),
                brightness = 0.012f,
                contrast = 1.05f,
                saturation = 1.28f,
            )
            !clear && !dark -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color.White.copy(alpha = (effectiveAlpha * 0.56f * intensity).coerceIn(0.18f, 0.42f)),
                        BlurBlendMode.Screen,
                    ),
                    BlendColorEntry(
                        Color(0xFFF9F9FB).copy(alpha = (effectiveAlpha * 0.62f * intensity).coerceIn(0.22f, 0.48f)),
                        BlurBlendMode.SrcOver,
                    ),
                ),
                brightness = 0.024f,
                contrast = 0.99f,
                saturation = 1.24f,
            )
            else -> BlurColors(
                blendColors = listOf(
                    BlendColorEntry(
                        Color(0xFF14161D).copy(alpha = (effectiveAlpha * 0.80f * intensity).coerceIn(0.32f, 0.60f)),
                        BlurBlendMode.SrcOver,
                    ),
                    BlendColorEntry(
                        Color(0xFF282C36).copy(alpha = 0.14f * intensity.coerceAtMost(1.05f)),
                        BlurBlendMode.Screen,
                    ),
                ),
                brightness = 0.020f,
                contrast = 1.02f,
                saturation = 1.18f,
            )
        }
    }

    val specularHighlight = remember(clear, dark, cornerRadius, selected) {
        if (cornerRadius <= 0.dp) {
            null
        } else if (clear) {
            Highlight(
                width = 1.1.dp,
                alpha = if (dark) (if (selected) 0.88f else 0.76f) else (if (selected) 1f else 0.95f),
                style = BloomStroke(
                    color = Color.White.copy(alpha = if (dark) 0.18f else 0.30f),
                    blendMode = BlendMode.Plus,
                    innerBlurRadius = 2.0.dp,
                    primaryLight = LightSource(
                        position = LightPosition(-0.28f, -0.38f, -0.45f),
                        intensity = if (dark) 0.70f else 0.94f,
                    ),
                    secondaryLight = LightSource(
                        position = LightPosition(0.32f, 0.42f, -0.45f),
                        intensity = if (dark) 0.32f else 0.52f,
                    ),
                    dualPeak = true,
                ),
            )
        } else {
            Highlight(
                width = 0.95.dp,
                alpha = if (dark) 0.46f else 0.78f,
                style = if (dark) BloomStroke.GlassStrokeMiddleDark else BloomStroke.GlassStrokeMiddleLight,
            )
        }
    }

    // Miuix rebuilds the cached render effects when the modifier is updated. Reuse the
    // node inputs across unrelated recompositions, without freezing live backdrop pixels.
    val material = remember(
        policy, backdrop, shape, cornerRadius, clear, dark, effectiveAlpha, selected,
        tokens.glassTint, tokens.blurRadius, tokens.glassNoiseCoefficient, tokens.specularRimAlpha,
        colors.primary, blurColors, specularHighlight, progressive, refract,
    ) {
        val rimLightTop = Color.White.copy(
            alpha = when {
                clear && !dark -> tokens.specularRimAlpha
                clear && dark -> 0.46f
                !dark -> 0.72f
                else -> 0.26f
            },
        )
        val rimLightBottom = Color.White.copy(
            alpha = when {
                clear && !dark -> 0.40f
                clear && dark -> 0.16f
                !dark -> 0.28f
                else -> 0.10f
            },
        )
        val outerHairline = when {
            selected -> colors.primary.copy(alpha = if (dark) 0.44f else 0.30f)
            dark -> Color.White.copy(alpha = if (clear) 0.12f else 0.08f)
            else -> Color(0xFF94A3B8).copy(alpha = if (clear) 0.18f else 0.14f)
        }
        val surfaceSheen = Brush.verticalGradient(
            listOf(
                Color.White.copy(
                    alpha = when {
                        dark && clear -> 0.085f
                        dark -> 0.045f
                        clear -> 0.16f
                        else -> 0.14f
                    },
                ),
                Color.Transparent,
                if (dark) Color.White.copy(alpha = 0.015f) else Color.White.copy(alpha = if (clear) 0.05f else 0.04f),
            ),
        )

        if (policy.sampleBackdrop && backdrop != null) {
            Modifier.drawWithContent {
                if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                    drawContent()
                } else {
                    drawRoundRect(
                        tokens.glassTint.copy(alpha = if (dark) 0.84f else 0.88f),
                        cornerRadius = CornerRadius(cornerRadius.toPx()),
                    )
                }
            }.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    val blur = tokens.blurRadius.value.coerceIn(6f, 28f)
                    val noise = tokens.glassNoiseCoefficient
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
                    // 仅全透晶玻（CLEAR）叠加边缘液态透镜 Shader，柔雾毛玻璃直接使用硬件高斯模糊以节省 GPU 开销并保留漫射柔感
                    if (policy.refract && clear && refract && cornerRadius > 0.dp && size.width > 4f && size.height > 4f) {
                        val scaled = computeScaledLensUniforms(
                            widthPx = size.width,
                            heightPx = size.height,
                            paddingPx = padding,
                            radiusPx = cornerRadius.toPx(),
                            rimPx = 11.5.dp.toPx(),
                            bendPx = 4.0.dp.toPx(),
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
                highlight = { specularHighlight },
                onDrawSurface = {
                    drawRect(surfaceSheen)
                },
            ).then(
                if (cornerRadius > 0.dp) {
                    Modifier
                        .border(width = 0.5.dp, color = outerHairline, shape = shape)
                        .border(
                            width = if (clear) 0.95.dp else 0.85.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    rimLightTop,
                                    Color.White.copy(alpha = if (dark) 0.05f else 0.22f),
                                    rimLightBottom,
                                ),
                            ),
                            shape = shape,
                        )
                } else {
                    Modifier
                },
            )
        } else {
            val staticTop = if (dark) {
                Color(0xFF1D2029).copy(alpha = (effectiveAlpha + if (clear) 0.48f else 0.24f).coerceIn(0.68f, 0.90f))
            } else {
                Color.White.copy(alpha = (effectiveAlpha + if (clear) 0.52f else 0.24f).coerceIn(0.72f, 0.92f))
            }
            val staticMid = if (dark) {
                Color(0xFF151820).copy(alpha = (effectiveAlpha + if (clear) 0.42f else 0.20f).coerceIn(0.60f, 0.86f))
            } else {
                Color(0xFFF9F9FB).copy(alpha = (effectiveAlpha + if (clear) 0.46f else 0.20f).coerceIn(0.64f, 0.88f))
            }
            val staticBot = if (dark) {
                Color(0xFF11131A).copy(alpha = (effectiveAlpha + if (clear) 0.44f else 0.22f).coerceIn(0.64f, 0.88f))
            } else {
                Color(0xFFF2F3F7).copy(alpha = (effectiveAlpha + if (clear) 0.48f else 0.22f).coerceIn(0.68f, 0.90f))
            }
            Modifier
                .clip(shape)
                .background(Brush.verticalGradient(listOf(staticTop, staticMid, staticBot)), shape)
                .then(
                    if (cornerRadius > 0.dp) {
                        Modifier
                            .border(width = 0.5.dp, color = outerHairline, shape = shape)
                            .border(
                                width = 0.8.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        rimLightTop,
                                        Color.White.copy(alpha = if (dark) 0.06f else 0.16f),
                                        rimLightBottom,
                                    ),
                                ),
                                shape = shape,
                            )
                    } else {
                        Modifier
                    },
                )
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

/**
 * 全软件统一的光学表面修饰器：自动区分「经典」与「清透液晶（全透 / 毛玻璃）」。
 * 用于二级卡片、列表组、悬浮按钮、底部栏、侧边栏条目等静态光学容器，无重度 GPU 采样开销。
 */
@Composable
internal fun Modifier.nexoGlassSurface(
    cornerRadius: Dp = 18.dp,
    accent: Color = MiuixTheme.colorScheme.primary,
    elevated: Boolean = false,
    selected: Boolean = false,
    shadowElevation: Dp = 4.dp,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }

    if (!glass) {
        val fillColor = when {
            selected -> colors.primary.copy(alpha = 0.10f)
            elevated -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        }
        return this
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.16f else 0.03f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.18f else 0.04f),
            )
            .clip(shape)
            .background(fillColor, shape)
            .border(
                width = 0.5.dp,
                color = if (selected) accent.copy(alpha = 0.35f) else colors.outline.copy(alpha = if (dark) 0.28f else 0.45f),
                shape = shape,
            )
    }

    val baseAlpha = when {
        selected && clear -> if (dark) 0.28f else 0.42f
        selected -> if (dark) 0.50f else 0.66f
        clear && elevated -> if (dark) 0.34f else 0.48f
        clear -> if (dark) 0.24f else 0.38f
        elevated -> if (dark) 0.62f else 0.68f
        else -> if (dark) 0.52f else 0.58f
    } * LocalAppearanceSettings.current.normalized().glassOpacityMultiplier

    val clampedAlpha = baseAlpha.coerceIn(0.20f, 0.88f)
    val baseFill = if (selected) {
        accent.copy(alpha = if (dark) 0.24f else 0.12f)
    } else {
        Color.Transparent
    }
    val topFill = when {
        dark && clear -> Color(0xFF1E212B).copy(alpha = (clampedAlpha + 0.08f).coerceAtMost(0.90f))
        dark -> Color(0xFF21242E).copy(alpha = (clampedAlpha + 0.08f).coerceAtMost(0.90f))
        clear -> Color.White.copy(alpha = (clampedAlpha + 0.10f).coerceAtMost(0.90f))
        else -> Color.White.copy(alpha = (clampedAlpha + 0.12f).coerceAtMost(0.90f))
    }
    val botFill = when {
        dark && clear -> Color(0xFF13151D).copy(alpha = clampedAlpha.coerceAtLeast(0.22f))
        dark -> Color(0xFF15171F).copy(alpha = clampedAlpha.coerceAtLeast(0.32f))
        clear -> Color(0xFFF8F9FB).copy(alpha = clampedAlpha.coerceAtLeast(0.32f))
        else -> Color(0xFFF4F4F7).copy(alpha = clampedAlpha.coerceAtLeast(0.42f))
    }

    val outerHairline = if (selected) {
        accent.copy(alpha = if (dark) 0.62f else 0.46f)
    } else if (dark) {
        Color.White.copy(alpha = if (clear) 0.15f else 0.12f)
    } else {
        Color(0xFF64748B).copy(alpha = if (clear) 0.16f else 0.12f)
    }

    val rimTop = if (selected) {
        accent.copy(alpha = if (dark) 0.74f else 0.58f)
    } else {
        Color.White.copy(alpha = if (dark) (if (clear) 0.36f else 0.30f) else (if (clear) 0.96f else 0.94f))
    }
    val rimMid = Color.White.copy(alpha = if (dark) 0.06f else (if (clear) 0.22f else 0.30f))
    val rimBot = Color.White.copy(alpha = if (dark) (if (clear) 0.14f else 0.08f) else (if (clear) 0.54f else 0.34f))

    return this
        .shadow(
            elevation = if (clear) (shadowElevation + 1.dp).coerceAtMost(6.dp) else (shadowElevation + 1.5.dp).coerceAtMost(7.dp),
            shape = shape,
            clip = false,
            ambientColor = if (selected) accent.copy(alpha = 0.12f) else Color.Black.copy(alpha = if (dark) 0.24f else if (clear) 0.040f else 0.055f),
            spotColor = if (selected) accent.copy(alpha = 0.16f) else Color.Black.copy(alpha = if (dark) 0.30f else if (clear) 0.052f else 0.072f),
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
            // 毛玻璃用斜向左上角柔和漫射高光（复刻参考图 2/3），晶玻用顶部清晰镜面反光（复刻参考图 1）
            val cornerBloom = if (clear) {
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.08f else 0.22f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = (safeH * 0.44f).coerceAtLeast(1f),
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.05f else 0.24f),
                        Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(safeW * 0.65f, safeH * 0.65f),
                )
            }
            val specularStroke = Brush.linearGradient(
                listOf(rimTop, rimMid, rimBot),
                start = Offset.Zero,
                end = Offset(safeW, safeH),
            )
            val radiusPx = cornerRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val outerPx = 0.5.dp.toPx()
            val innerPx = (if (clear) 0.90.dp else 1.00.dp).toPx()
            val insetPx = outerPx + innerPx * 0.5f
            val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
            onDrawWithContent {
                drawRoundRect(diagonalGlass, cornerRadius = cr)
                drawRoundRect(cornerBloom, cornerRadius = cr)
                if (selected) {
                    drawRoundRect(baseFill, cornerRadius = cr)
                }
                drawContent()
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

/**
 * 交互控件专用光学胶囊层（晶玻锐利边缘透镜 & 柔雾拟态浮起毛玻璃）：
 * - [elevated] = true（悬浮胶囊/按钮/动作块）：CLEAR 呈现高通透双峰高光；FROSTED 呈现左上内高光与柔和外阴影浮雕。
 * - [elevated] = false（次级紧凑按钮）：温润微凸玻璃晶片。
 */
@Composable
internal fun Modifier.nexoControlSurface(
    cornerRadius: Dp = 19.dp,
    accent: Color = MiuixTheme.colorScheme.primary,
    elevated: Boolean = true,
    selected: Boolean = false,
    pressed: Boolean = false,
    shadowElevation: Dp = if (elevated) 2.dp else 0.dp,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }

    val topFill = when {
        selected && glass -> if (dark) accent.copy(alpha = 0.30f) else accent.copy(alpha = 0.16f)
        selected -> colors.primary.copy(alpha = 0.14f)
        !glass && elevated -> if (dark) Color(0xFF2B2E38) else Color.White
        !glass -> if (dark) Color(0xFF252831) else Color(0xFFF4F5F8)
        elevated -> if (dark) {
            Color(0xFF252833).copy(alpha = if (clear) 0.42f else 0.68f)
        } else {
            Color.White.copy(alpha = if (clear) 0.56f else 0.82f)
        }
        else -> if (dark) {
            Color(0xFF1F222C).copy(alpha = if (clear) 0.36f else 0.62f)
        } else {
            Color(0xFFF8F9FA).copy(alpha = if (clear) 0.46f else 0.72f)
        }
    }
    val midFill = when {
        selected -> topFill
        !glass -> topFill
        elevated -> if (dark) {
            Color(0xFF1E212B).copy(alpha = if (clear) 0.32f else 0.60f)
        } else {
            Color(0xFFFAFAFC).copy(alpha = if (clear) 0.44f else 0.74f)
        }
        else -> if (dark) {
            Color(0xFF1A1D26).copy(alpha = if (clear) 0.30f else 0.56f)
        } else {
            Color(0xFFF4F5F8).copy(alpha = if (clear) 0.38f else 0.66f)
        }
    }
    val botFill = when {
        selected && glass -> if (dark) accent.copy(alpha = 0.20f) else accent.copy(alpha = 0.10f)
        selected -> colors.primary.copy(alpha = 0.10f)
        !glass && elevated -> if (dark) Color(0xFF23262F) else Color(0xFFF7F8FA)
        !glass -> if (dark) Color(0xFF20222B) else Color(0xFFECEEF3)
        elevated -> if (dark) {
            Color(0xFF181B24).copy(alpha = if (clear) 0.36f else 0.62f)
        } else {
            Color(0xFFF4F5F8).copy(alpha = if (clear) 0.46f else 0.74f)
        }
        else -> if (dark) {
            Color(0xFF161922).copy(alpha = if (clear) 0.32f else 0.58f)
        } else {
            Color(0xFFEEEFF3).copy(alpha = if (clear) 0.40f else 0.68f)
        }
    }
    val pressWash = if (pressed) {
        if (dark) Color.White.copy(alpha = 0.14f) else accent.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }
    val outerHairline = when {
        selected -> accent.copy(alpha = if (dark) 0.58f else 0.42f)
        dark -> Color.White.copy(alpha = if (elevated) 0.18f else 0.13f)
        elevated -> Color(0xFF64748B).copy(alpha = if (clear) 0.18f else 0.14f)
        else -> Color(0xFF94A3B8).copy(alpha = 0.13f)
    }
    val innerRimTop = when {
        selected -> if (dark) Color.White.copy(alpha = 0.46f) else Color.White.copy(alpha = 0.98f)
        dark -> Color.White.copy(alpha = if (pressed) 0.38f else if (elevated) 0.34f else 0.18f)
        else -> Color.White.copy(alpha = if (pressed) 1.0f else 0.98f)
    }
    val innerRimMid = Color.White.copy(alpha = if (dark) 0.06f else (if (clear) 0.24f else 0.32f))
    val innerRimBot = when {
        selected -> accent.copy(alpha = if (dark) 0.26f else 0.20f)
        dark -> Color.White.copy(alpha = if (clear) 0.14f else 0.07f)
        else -> Color.White.copy(alpha = if (clear) 0.52f else 0.30f)
    }

    val effectiveElevation = when {
        pressed -> 0.dp
        !elevated -> 0.dp
        else -> if (clear) shadowElevation else (shadowElevation + 0.5.dp)
    }

    return this
        .then(
            if (effectiveElevation > 0.dp) {
                Modifier.shadow(
                    elevation = effectiveElevation,
                    shape = shape,
                    clip = false,
                    ambientColor = if (selected) accent.copy(alpha = 0.12f) else Color.Black.copy(alpha = if (dark) 0.22f else 0.045f),
                    spotColor = if (selected) accent.copy(alpha = 0.16f) else Color.Black.copy(alpha = if (dark) 0.26f else 0.060f),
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
            val radiusPx = cornerRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val outerPx = 0.45.dp.toPx()
            val innerPx = (if (elevated) 0.95.dp else 0.70.dp).toPx()
            val insetPx = outerPx + innerPx * 0.5f
            val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
            onDrawWithContent {
                drawRoundRect(face, cornerRadius = cr)
                if (pressWash != Color.Transparent) {
                    drawRoundRect(pressWash, cornerRadius = cr)
                }
                drawContent()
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
 * 全软件统一的输入域玻璃质感（SearchBar、单行/多行文本域、下拉槽、密码框等）：
 * 在柔雾毛玻璃模式下呈现内凹微暗玻璃槽与底缘微亮唇线（复刻参考图 2/3）。
 */
@Composable
internal fun Modifier.nexoFieldSurface(
    cornerRadius: Dp = 14.dp,
    focused: Boolean = false,
    accent: Color = MiuixTheme.colorScheme.primary,
): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val fill = when {
        !glass -> if (dark) Color(0xFF14161D) else Color.White
        clear -> if (dark) Color(0xFF13151B).copy(alpha = 0.44f) else Color.White.copy(alpha = 0.52f)
        else -> if (dark) Color(0xFF111319).copy(alpha = 0.56f) else Color(0xFFECEEF2).copy(alpha = 0.52f)
    }
    val topBorder = when {
        focused -> accent.copy(alpha = 0.88f)
        !glass -> if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF0F172A).copy(alpha = 0.12f)
        clear -> if (dark) Color.White.copy(alpha = 0.22f) else Color(0xFF64748B).copy(alpha = 0.18f)
        else -> if (dark) Color.Black.copy(alpha = 0.28f) else Color(0xFF475569).copy(alpha = 0.14f)
    }
    val botBorder = when {
        focused -> accent.copy(alpha = 0.88f)
        !glass -> topBorder
        clear -> if (dark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.78f)
        else -> if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.72f)
    }
    val strokeW = if (focused) 1.35.dp else 0.85.dp
    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = cornerRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val sw = strokeW.toPx()
            val inset = sw * 0.5f
            val innerCr = CornerRadius((radiusPx - inset).coerceAtLeast(0f))
            val rimBrush = Brush.verticalGradient(listOf(topBorder, botBorder))
            onDrawWithContent {
                drawRoundRect(fill, cornerRadius = cr)
                drawContent()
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
