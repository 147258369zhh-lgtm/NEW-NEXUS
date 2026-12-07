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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
    val backdrop = rememberTopBarBackdrop(skipCapture = staticTopBarBackdrop)
    // 经典皮肤永不捕获 backdrop，不在 Scaffold 根级订阅 listState.canScrollBackward，彻底消除滚动越界重组。
    val hasScrolledContentState = remember(listState, glass, staticTopBarBackdrop) {
        if (glass && !staticTopBarBackdrop) {
            derivedStateOf { listState.canScrollBackward }
        } else {
            null
        }
    }
    val activeGlassBackdrop = if (glass && !staticTopBarBackdrop && hasScrolledContentState?.value == true) backdrop else null
    val topBarColor = topBarContainerColor(activeGlassBackdrop)
    val scrolledProvider = remember(listState) { { listState.canScrollBackward } }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (glass) androidx.compose.ui.graphics.Color.Transparent else MiuixTheme.colorScheme.background,
        popupHost = {
            CompositionLocalProvider(LocalNexoBackdrop provides (LocalNexoRootBackdrop.current ?: activeGlassBackdrop)) {
                top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost()
            }
        },
        topBar = {
            TopBarBackdrop(activeGlassBackdrop, scrolledProvider = scrolledProvider) {
                Column(Modifier.fillMaxWidth()) {
                    // 顶栏结构仅由页面内容决定，不随皮肤切换跳变。
                    if (compactTitle) {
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
        // captureForTopBar 必须在 nexoPageAtmosphere 外侧包裹，且玻璃皮肤仅在列表滚入顶栏下方时开启录制。
        Box(
            Modifier
                .fillMaxSize()
                .captureForTopBar(activeGlassBackdrop)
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
                    item(key = "bottom_spacer", contentType = "bottom_spacer") {
                        MiuixPageBottomSpacer()
                    }
                }
            }
        }
        CompositionLocalProvider(LocalNexoBackdrop provides (LocalNexoRootBackdrop.current ?: activeGlassBackdrop)) {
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
                if (compactTitle) {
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
