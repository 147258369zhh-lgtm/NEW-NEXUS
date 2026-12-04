package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.layout.WidePageContent
import io.github.mangi.nexo.ui.layout.horizontalCutoutPadding
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.ui.unit.dp

/**
 * Nexo 二级列表页的统一骨架：手机折叠大标题、宽屏固定小标题、顶栏毛玻璃、横屏安全区、
 * 宽屏内容居中、滚动边界触感与越界回弹均由此处统一提供。
 */
@Composable
fun MiuixScaffoldPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    compactTitle: Boolean = false,
    staticTopBarBackdrop: Boolean = false,
    aboveContent: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val backdrop = rememberTopBarBackdrop()
    val topBarColor = topBarContainerColor(backdrop)
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (glass) androidx.compose.ui.graphics.Color.Transparent else MiuixTheme.colorScheme.background,
        popupHost = {
            CompositionLocalProvider(LocalNexoBackdrop provides (LocalNexoRootBackdrop.current ?: backdrop)) {
                top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost()
            }
        },
        topBar = {
            TopBarBackdrop(backdrop) {
                Column(Modifier.fillMaxWidth()) {
                    // 页面自带主视觉（如角色详情）时用紧凑标题，避免大标题与主视觉重复。
                    if (compactTitle || io.github.mangi.nexo.ui.app.LocalNexoPresentationProfile.current.id in setOf("omni", "aurora", "frost_glass", "liquid_glass")) {
                        SmallTopAppBar(
                            title = title,
                            color = topBarColor,
                            navigationIcon = { MiuixBackButton(onClick = onBack) },
                            actions = actions,
                            scrollBehavior = scrollBehavior,
                        )
                    } else {
                        AdaptiveTopAppBar(
                            title = title,
                            color = topBarColor,
                            navigationIcon = { MiuixBackButton(onClick = onBack) },
                            actions = actions,
                            scrollBehavior = scrollBehavior,
                        )
                    }
                    Box(Modifier.fillMaxWidth().horizontalCutoutPadding()) {
                        aboveContent()
                    }
                }
            }
        },
    ) { innerPadding ->
        // captureForTopBar 必须在 nexoPageAtmosphere 外侧包裹，确保 backdrop 采集到的卡片阴影下有实色底图，
        // 避免 Miuix BLUR_SHADER 对透明投影做 unpremul 后把卡片滑入顶栏边缘染黑。
        Box(
            Modifier
                .fillMaxSize()
                .captureForTopBar(if (staticTopBarBackdrop) null else backdrop)
                .nexoPageAtmosphere(),
        ) {
            WidePageContent(modifier = Modifier.fillMaxSize()) { sidePadding ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding()
                        .scrollEndHaptic()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        start = sidePadding,
                        top = innerPadding.calculateTopPadding() + 4.dp,
                        end = sidePadding,
                    ),
                ) {
                    content()
                    item(key = "bottom_spacer") {
                        MiuixPageBottomSpacer()
                    }
                }
            }
        }
        CompositionLocalProvider(LocalNexoBackdrop provides (LocalNexoRootBackdrop.current ?: backdrop)) {
            overlay()
        }
    }
}

/**
 * 自定义内容二级页的低层骨架。调用方负责把顶部 padding、横向安全区与 nested scroll
 * 接入自己的内容；[sidePadding] 用于在宽屏限制实际内容宽度，滚动容器本身仍应保持全宽。
 */
@Composable
fun MiuixScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    compactTitle: Boolean = false,
    content: @Composable (
        paddingValues: PaddingValues,
        scrollBehavior: ScrollBehavior,
        sidePadding: Dp,
    ) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val backdrop = rememberTopBarBackdrop()
    val topBarColor = topBarContainerColor(backdrop)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (glass) androidx.compose.ui.graphics.Color.Transparent else MiuixTheme.colorScheme.background,
        popupHost = {
            CompositionLocalProvider(LocalNexoBackdrop provides (LocalNexoRootBackdrop.current ?: backdrop)) {
                top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost()
            }
        },
        topBar = {
            TopBarBackdrop(backdrop) {
                if (compactTitle || io.github.mangi.nexo.ui.app.LocalNexoPresentationProfile.current.id in setOf("omni", "aurora", "frost_glass", "liquid_glass")) {
                    SmallTopAppBar(
                        title = title,
                        color = topBarColor,
                        navigationIcon = { MiuixBackButton(onClick = onBack) },
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                } else {
                    AdaptiveTopAppBar(
                        title = title,
                        color = topBarColor,
                        navigationIcon = { MiuixBackButton(onClick = onBack) },
                        actions = actions,
                        scrollBehavior = scrollBehavior,
                    )
                }
            }
        },
    ) { paddingValues ->
        Box(
            Modifier
                .fillMaxSize()
                .captureForTopBar(backdrop)
                .nexoPageAtmosphere(),
        ) {
            // content 位于 captureForTopBar(backdrop) 内部，绝不能将自身宿主 backdrop
            // 通过 LocalNexoBackdrop 暴露给子组件自采样；局部叠加层需使用独立底层 backdrop。
            CompositionLocalProvider(LocalNexoBackdrop provides null) {
                WidePageContent { sidePadding ->
                    content(paddingValues, scrollBehavior, sidePadding)
                }
            }
        }
    }
}

@Composable
fun MiuixPageBottomSpacer(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .height(24.dp)
            .navigationBarsPadding(),
    )
}
