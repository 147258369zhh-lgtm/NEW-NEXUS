package io.github.mangi.nexo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalBlurEnabled
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost

/** 当前树下方是否具备同窗口 MiuixPopupHost（供二/三级弹窗与下拉菜单自动升级为同窗光学浮层）。 */
internal val LocalNexoOverlayHostAvailable = compositionLocalOf { false }

/**
 * Only readers need to recompose when the first/last overlay toggles capture. A static local
 * invalidates the whole conversation tree at both ends of opening an attachment popup.
 */
internal val LocalNexoRootBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/** 标记是否处于独立 OS Dialog 窗口内部，避免子弹窗错误注册到底层 Activity 的 RootStates。 */
internal val LocalNexoInDialogWindow = compositionLocalOf { false }

/**
 * 按需激活的浮层追踪器：
 * 只有当屏幕上存在激活的 Dialog / BottomSheet / ListPopup 时才挂载整屏 `layerBackdrop`，
 * 闲置滑动和日常打字时保持 0 整屏重录开销，确保 120Hz 流畅度。
 */
internal class NexoOverlayHostTracker {
    var activeCount by mutableIntStateOf(0)
        private set

    fun retain() {
        activeCount++
    }

    fun release() {
        activeCount = (activeCount - 1).coerceAtLeast(0)
    }
}

internal val LocalNexoOverlayTracker = staticCompositionLocalOf<NexoOverlayHostTracker?> { null }

@Composable
internal fun TrackNexoActiveOverlay(active: Boolean) {
    val tracker = LocalNexoOverlayTracker.current
    DisposableEffect(tracker, active) {
        if (tracker != null && active) {
            tracker.retain()
            onDispose { tracker.release() }
        } else {
            onDispose {}
        }
    }
}

/**
 * 统一浮层玻璃窗口宿主：
 * 用透明 Miuix `Scaffold` 建立窗口级 `MiuixPopupHost` 并按需捕获整页内容为 `rootBackdrop`，
 * 让全软件的二级/三级/多级嵌套 Dialog、BottomSheet、Dropdown、ListPopup 在同一绘制层内拥有严格 Z-order 与真实模糊折射。
 */
@Composable
internal fun NexoGlassWindowHost(
    modifier: Modifier = Modifier,
    inDialogWindow: Boolean = false,
    content: @Composable () -> Unit,
) {
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val policy = rememberGlassRenderPolicy()
    val shouldSample = if (glass) {
        policy.sampleBackdrop
    } else {
        LocalBlurEnabled.current && isRuntimeShaderSupported() && LocalView.current.isHardwareAccelerated
    }
    val tracker = remember { NexoOverlayHostTracker() }
    val hostBackdrop = if (shouldSample) rememberLayerBackdrop() else null
    val recordHostBackdrop = shouldSample && hostBackdrop != null && tracker.activeCount > 0
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        popupHost = {
            CompositionLocalProvider(
                LocalNexoOverlayHostAvailable provides true,
                LocalNexoInDialogWindow provides inDialogWindow,
                LocalNexoOverlayTracker provides tracker,
                LocalNexoRootBackdrop provides hostBackdrop,
                LocalNexoBackdrop provides hostBackdrop,
            ) {
                MiuixPopupHost()
            }
        },
    ) { _ ->
        CompositionLocalProvider(
            LocalNexoOverlayHostAvailable provides true,
            LocalNexoInDialogWindow provides inDialogWindow,
            LocalNexoOverlayTracker provides tracker,
            // 仅当宿主的整屏 layerBackdrop 处于激活录制状态时才向下游暴露 RootBackdrop，
            // 避免未打开任何弹窗时下游浮层或子页面采样到尚未录制/未挂载的 hostBackdrop。
            LocalNexoRootBackdrop provides hostBackdrop.takeIf { recordHostBackdrop },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (recordHostBackdrop) Modifier.layerBackdrop(hostBackdrop) else Modifier)
                    .then(if (recordHostBackdrop && !inDialogWindow && glass) Modifier.nexoPageAtmosphere() else Modifier),
            ) {
                content()
            }
        }
    }
}

/**
 * 全软件统一的 iOS 27 流体分段控制器：
 * 等宽模式使用弹簧滑动的高光液态滑块（Liquid Pill Indicator），超长多标签平滑降级为横向滚动胶囊。
 * 替代历史并存的 NexoSettingsTabs 与 NexoSegmentedTabs，彻底消除视觉分叉。
 */
@Composable
internal fun NexoFluidSegmentedTabs(
    tabs: List<String>,
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.background.luminance() < 0.5f
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold)
    val requiredItemWidth = remember(tabs, labelStyle, density, textMeasurer) {
        val widestLabel = tabs.maxOf { textMeasurer.measure(it, labelStyle, maxLines = 1).size.width }
        with(density) { widestLabel.toDp() } + 28.dp
    }
    val outerShape = remember { smoothShape(18.dp) }
    val pillShape = remember { smoothShape(14.dp) }
    val trackFill = when {
        !glass -> if (dark) Color(0xFF1F2128) else Color(0xFFE7E8EC)
        dark -> Color.Black.copy(alpha = if (clear) 0.34f else 0.42f)
        else -> Color(0xFF1C1C1E).copy(alpha = if (clear) 0.052f else 0.048f)
    }
    val trackBorder = when {
        dark -> Color.White.copy(alpha = if (glass) 0.12f else 0.10f)
        else -> Color(0xFF0F172A).copy(alpha = if (glass) 0.06f else 0.07f)
    }

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxWidth()
                .clip(outerShape)
                .background(trackFill, outerShape)
                .border(width = 0.65.dp, color = trackBorder, shape = outerShape)
                .padding(4.dp),
        ) {
            val spacing = 4.dp
            val equalWidth = (maxWidth - spacing * (tabs.size - 1)) / tabs.size
            if (tabs.size <= 4 && requiredItemWidth <= equalWidth) {
                val safeIndex = selectedTabIndex.coerceIn(0, tabs.lastIndex)
                val clearTabs = glass && LocalNexoDesignTokens.current.glassStyle == AppearanceGlassStyle.CLEAR
                val tabDensity = LocalDensity.current
                val equalWidthPx = with(tabDensity) { equalWidth.toPx().coerceAtLeast(1f) }
                val targetOffset = (equalWidth + spacing) * safeIndex
                val targetOffsetPx = with(tabDensity) { targetOffset.toPx() }
                val indicatorOffsetState = animateDpAsState(
                    targetValue = targetOffset,
                    animationSpec = if (clearTabs) NexoMotion.liquidSpring() else NexoMotion.frostedSpring(),
                    label = "fluid-tab-offset",
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    // 滑动液态玻璃高光胶囊底座：在 offset/graphicsLayer 渲染期读取动画状态，CLEAR 呈现水滴般弹性拉伸
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(indicatorOffsetState.value.roundToPx(), 0) }
                            .graphicsLayer {
                                val deltaRatio = (kotlin.math.abs(targetOffsetPx - indicatorOffsetState.value.toPx()) / equalWidthPx).coerceIn(0f, 1f)
                                scaleX = if (clearTabs) 1f + deltaRatio * 0.065f else 1f + deltaRatio * 0.025f
                                scaleY = if (clearTabs) 1f + deltaRatio * 0.036f else 1f + deltaRatio * 0.015f
                            }
                            .width(equalWidth)
                            .height(40.dp)
                            .nexoControlSurface(
                                cornerRadius = 14.dp,
                                elevated = true,
                                selected = true,
                                shadowElevation = if (clearTabs) 2.dp else 2.5.dp,
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { index, title ->
                            FluidTabLabel(
                                text = title,
                                selected = index == safeIndex,
                                onClick = { if (index != selectedTabIndex) onTabSelected(index) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp),
                            )
                        }
                    }
                }
            } else {
                val state = rememberLazyListState(initialFirstVisibleItemIndex = selectedTabIndex.coerceAtLeast(0))
                LaunchedEffect(selectedTabIndex, tabs.size) {
                    if (selectedTabIndex in tabs.indices) state.animateScrollToItem(selectedTabIndex)
                }
                LazyRow(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(tabs, key = { index, _ -> index }) { index, title ->
                        val selected = index == selectedTabIndex
                        Box(
                            modifier = Modifier
                                .width(requiredItemWidth.coerceIn(88.dp, 240.dp))
                                .height(40.dp)
                                .then(
                                    if (selected) {
                                        Modifier.nexoControlSurface(
                                            cornerRadius = 14.dp,
                                            elevated = true,
                                            selected = true,
                                            shadowElevation = 1.5.dp,
                                        )
                                    } else {
                                        Modifier.clip(pillShape)
                                    },
                                ),
                        ) {
                            FluidTabLabel(
                                text = title,
                                selected = selected,
                                onClick = { if (index != selectedTabIndex) onTabSelected(index) },
                                modifier = Modifier.fillMaxWidth().height(40.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FluidTabLabel(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val textColor by animateColorAsState(
        targetValue = if (selected) colors.onSurface else colors.onSurfaceVariantSummary,
        animationSpec = tween(durationMillis = 150),
        label = "fluid-tab-color",
    )
    Box(
        modifier = modifier
            .nexoPressScale(interactionSource, enabled = true, pressedScale = 0.96f, label = "tab:$text")
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 统一悬浮弹出容器（用于气泡菜单、选择器、快捷列表）：
 * 自动适配 iOS 27 全透晶玻与柔雾毛玻璃光学边界，统一 20dp 连续曲率与立体投影。
 */
@Composable
internal fun NexoGlassPopupSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    shadowElevation: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(6.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val backdrop = LocalNexoRootBackdrop.current ?: LocalNexoBackdrop.current
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val resolvedShadow = shadowElevation ?: if (glass) 14.dp else 10.dp
    Box(
        modifier = modifier
            .then(
                if (resolvedShadow > 0.dp) {
                    Modifier.shadow(
                        elevation = resolvedShadow,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.14f),
                        spotColor = Color.Black.copy(alpha = 0.18f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape),
    ) {
        if (glass && backdrop != null) {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                backdrop = backdrop,
                cornerRadius = cornerRadius,
                selected = true,
                refract = true,
                intensity = 0.94f,
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .nexoGlassSurface(
                        cornerRadius = cornerRadius,
                        elevated = true,
                        shadowElevation = 0.dp,
                    ),
            )
        }
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

/**
 * 统一底部滑出面板表面（BottomSheet / 预览抽屉 / 结果卡）：
 * 顶部 28dp 连续曲率 + 标准化胶囊抓手条（Grabber）+ iOS 27 玻璃光学层。
 */
@Composable
internal fun NexoGlassSheetSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    showGrabber: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.42f
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val backdrop = LocalNexoRootBackdrop.current ?: LocalNexoBackdrop.current
    val shape = remember(cornerRadius) {
        NexoSmoothShape(
            topStart = cornerRadius,
            topEnd = cornerRadius,
            bottomStart = cornerRadius,
            bottomEnd = cornerRadius,
        )
    }
    Box(
        modifier = modifier
            .shadow(
                elevation = if (glass) 20.dp else 12.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.42f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.48f else 0.18f),
            )
            .clip(shape),
    ) {
        if (glass && backdrop != null) {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                backdrop = backdrop,
                cornerRadius = cornerRadius,
                selected = true,
                refract = true,
                intensity = 0.96f,
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .nexoGlassSurface(
                        cornerRadius = cornerRadius,
                        elevated = true,
                        shadowElevation = 0.dp,
                    ),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
        ) {
            if (showGrabber) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 12.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(
                            colors.onSurface.copy(alpha = if (dark) 0.24f else 0.18f),
                        ),
                )
            }
            content()
        }
    }
}

/**
 * 统一模态对话框宿主：
 * 收口全软件对话框背景颜色、标题/正文排版与圆角规范。
 */
@Composable
internal fun NexoGlassDialog(
    show: Boolean,
    title: String,
    onDismissRequest: () -> Unit,
    summary: String? = null,
    content: @Composable () -> Unit,
) {
    NexoWindowDialog(
        show = show,
        title = title,
        summary = summary,
        onDismissRequest = onDismissRequest,
        content = content,
    )
}
