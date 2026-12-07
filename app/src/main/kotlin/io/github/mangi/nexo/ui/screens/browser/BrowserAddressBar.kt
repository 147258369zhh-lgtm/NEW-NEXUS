package io.github.mangi.nexo.ui.screens.browser

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.browser.AgentBrowserSession
import io.github.mangi.nexo.agent.browser.BrowserSessionSnapshot
import io.github.mangi.nexo.agent.browser.BrowserTabSummary
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoWindowListPopup as WindowListPopup
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import io.github.mangi.nexo.ui.components.smoothShape
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun BrowserAddressBar(
    snapshot: BrowserSessionSnapshot,
    address: TextFieldValue,
    onAddressChange: (TextFieldValue) -> Unit,
    focused: Boolean,
    onFocusChange: (Boolean) -> Unit,
    actionPending: Boolean,
    onExit: () -> Unit,
    onGo: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefreshOrStop: () -> Unit,
    onOpenExternal: () -> Unit,
    onClosePage: () -> Unit,
    onClearData: () -> Unit,
    onScanQr: () -> Unit,
    onFinishTakeover: () -> Unit,
    desktopMode: Boolean = false,
    onToggleDesktopMode: () -> Unit = {},
    onNewTab: () -> Unit = {},
    searchEngineLabel: String = BrowserSearchEngine.defaultForLocale().label,
    onChooseSearchEngine: () -> Unit = {},
    onShowPageInfo: () -> Unit = {},
    addressFocusRequester: FocusRequester = remember { FocusRequester() },
    adBlockEnabled: Boolean = true,
    onToggleAdBlock: () -> Unit = {},
    darkWebEnabled: Boolean = false,
    onToggleDarkWeb: () -> Unit = {},
    onOpenBookmarksHistory: () -> Unit = {},
    onStartFindInPage: () -> Unit = {},
    onOpenReaderMode: () -> Unit = {},
    onClipToKnowledgeBase: () -> Unit = {},
    onGoHome: () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val addressLabel = stringResource(R.string.browser_search_or_address)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = !focused,
            enter = fadeIn() + expandHorizontally(),
            exit = fadeOut() + shrinkHorizontally(),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                BrowserControlButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    description = stringResource(if (snapshot.canGoBack) R.string.browser_back else R.string.action_back),
                    enabled = true,
                    onClick = if (snapshot.canGoBack) onBack else onExit,
                )
                BrowserControlButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    description = stringResource(R.string.browser_forward),
                    enabled = snapshot.canGoForward,
                    onClick = onForward,
                )
            }
        }
        Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(44.dp).clip(smoothShape(22.dp))) {
            val tokens = LocalNexoDesignTokens.current
            if (tokens.skin.isGlass) {
                Box(Modifier.matchParentSize().nexoGlassSurface(cornerRadius = 22.dp, elevated = true))
            } else {
                Box(Modifier.matchParentSize().background(tokens.surfaceElevated, smoothShape(22.dp)))
            }
            Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (snapshot.url.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Language,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (address.text.isEmpty()) {
                        Text(
                            text = addressLabel,
                            style = MiuixTheme.textStyles.body2,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = address,
                        onValueChange = onAddressChange,
                        singleLine = true,
                        textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { onGo() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(addressFocusRequester)
                            .semantics { contentDescription = addressLabel }
                            .onFocusChanged { onFocusChange(it.isFocused) },
                    )
                }
                BrowserSubmitAction(
                    focused = focused,
                    canSubmit = address.text.isNotBlank(),
                    onGo = onGo,
                )
            }
        }
        AnimatedVisibility(
            visible = !focused,
            enter = fadeIn() + expandHorizontally(),
            exit = fadeOut() + shrinkHorizontally(),
        ) {
            BrowserRefreshButton(
                loading = snapshot.isLoading,
                enabled = !focused && (snapshot.isLoading || snapshot.available),
                onClick = onRefreshOrStop,
            )
        }
        BrowserOverflowMenu(
            items = buildList {
                if (snapshot.isAgentTakeover) {
                    add(
                        DropdownItem(
                            text = stringResource(R.string.browser_finish_takeover),
                            onClick = onFinishTakeover,
                        ),
                    )
                }
                add(
                    DropdownItem(
                        text = "新建标签页",
                        enabled = !actionPending && snapshot.tabs.size < AgentBrowserSession.MAX_TABS,
                        onClick = onNewTab,
                    ),
                )
                add(
                    DropdownItem(
                        text = "主页（快速访问）",
                        enabled = !actionPending,
                        onClick = onGoHome,
                    ),
                )
                add(
                    DropdownItem(
                        text = "书签与浏览历史",
                        onClick = onOpenBookmarksHistory,
                    ),
                )
                if (snapshot.url.startsWith("http://") || snapshot.url.startsWith("https://")) {
                    add(
                        DropdownItem(
                            text = "阅读模式",
                            enabled = !actionPending,
                            onClick = onOpenReaderMode,
                        ),
                    )
                    add(
                        DropdownItem(
                            text = "剪藏到知识库",
                            enabled = !actionPending,
                            onClick = onClipToKnowledgeBase,
                        ),
                    )
                    add(
                        DropdownItem(
                            text = "页内查找",
                            onClick = onStartFindInPage,
                        ),
                    )
                }
                add(
                    DropdownItem(
                        text = if (adBlockEnabled) "广告拦截：已开启" else "广告拦截：已关闭",
                        onClick = onToggleAdBlock,
                    ),
                )
                add(
                    DropdownItem(
                        text = if (darkWebEnabled) "网页深色适配：已开启" else "网页深色适配：已关闭",
                        onClick = onToggleDarkWeb,
                    ),
                )
                add(
                    DropdownItem(
                        text = "搜索引擎：$searchEngineLabel",
                        onClick = onChooseSearchEngine,
                    ),
                )
                add(
                    DropdownItem(
                        text = stringResource(R.string.browser_scan_qr),
                        enabled = !actionPending,
                        onClick = onScanQr,
                    ),
                )
                add(
                    DropdownItem(
                        text = if (desktopMode) "切换为移动版视图" else "切换为桌面版视图",
                        enabled = !actionPending,
                        onClick = onToggleDesktopMode,
                    ),
                )
                add(
                    DropdownItem(
                        text = stringResource(R.string.browser_open_external),
                        enabled = snapshot.url.startsWith("http://") || snapshot.url.startsWith("https://"),
                        onClick = onOpenExternal,
                    ),
                )
                add(
                    DropdownItem(
                        text = "页面信息 / 调试",
                        onClick = onShowPageInfo,
                    ),
                )
                add(
                    DropdownItem(
                        text = stringResource(R.string.browser_close_page),
                        enabled = snapshot.available && !actionPending,
                        onClick = onClosePage,
                    ),
                )
                add(
                    DropdownItem(
                        text = stringResource(R.string.browser_clear_shared_data),
                        enabled = !actionPending,
                        onClick = onClearData,
                    ),
                )
            },
        )
    }
}

/** 紧凑横向多标签页条：支持一键切换、新建、关闭标签页并展示 Console/Network 报错徽点。 */
@Composable
internal fun BrowserTabStrip(
    snapshot: BrowserSessionSnapshot,
    actionPending: Boolean,
    showDebugTelemetry: Boolean = false,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val tabs = snapshot.tabs.ifEmpty {
        listOf(
            BrowserTabSummary(
                tabId = snapshot.activeTabId,
                title = snapshot.title,
                url = snapshot.url,
                active = true,
                loading = snapshot.isLoading,
                consoleErrorCount = snapshot.consoleErrorCount,
                networkErrorCount = snapshot.networkErrorCount,
            ),
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            val hasErrors = tab.consoleErrorCount > 0 || tab.networkErrorCount > 0
            val label = tab.title.ifBlank {
                runCatching { Uri.parse(tab.url).host }.getOrNull().orEmpty().ifBlank { "标签 ${index + 1}" }
            }
            val shape = smoothShape(14.dp)
            val bg = if (tab.active) colors.primary.copy(alpha = 0.14f) else tokens.surfaceElevated
            val borderColor = if (tab.active) colors.primary.copy(alpha = 0.45f) else colors.outline.copy(alpha = 0.25f)
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(shape)
                    .background(bg, shape)
                    .border(1.dp, borderColor, shape)
                    .clickable(enabled = !actionPending && !tab.active) { onSelectTab(tab.tabId) }
                    .padding(start = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if ((showDebugTelemetry && hasErrors) || tab.loading) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (showDebugTelemetry && hasErrors) colors.error else colors.primary),
                    )
                }
                Text(
                    text = label,
                    modifier = Modifier.widthIn(max = 128.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (tab.active) colors.primary else colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (tabs.size > 1 || tab.url.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !actionPending) { onCloseTab(tab.tabId) }
                            .semantics { contentDescription = "关闭标签页 $label" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
        if (tabs.size < AgentBrowserSession.MAX_TABS) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(tokens.surfaceElevated, CircleShape)
                    .clickable(enabled = !actionPending, onClick = onNewTab)
                    .semantics { contentDescription = "新建标签页" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun BrowserRefreshButton(
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(if (loading) R.string.browser_stop_loading else R.string.browser_refresh)
    NexoCompactAction(
        text = "",
        icon = if (loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
        onClick = onClick,
    )
}

@Composable
private fun BrowserSubmitAction(
    focused: Boolean,
    canSubmit: Boolean,
    onGo: () -> Unit,
) {
    // 操作槽保持固定宽度，输入动画只作用于图标，不改变网页的布局尺寸。
    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = focused,
            enter = fadeIn() + slideInHorizontally { it / 2 },
            exit = fadeOut() + slideOutHorizontally { it / 2 },
        ) {
            BrowserControlButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                description = stringResource(R.string.browser_search_or_address),
                enabled = focused && canSubmit,
                onClick = onGo,
                size = 44.dp,
            )
        }
    }
}

@Composable
private fun BrowserOverflowMenu(items: List<DropdownItem>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        BrowserControlButton(
            icon = Icons.Rounded.MoreVert,
            description = stringResource(R.string.action_more),
            onClick = { expanded = true },
        )
        WindowListPopup(
            show = expanded,
            alignment = PopupPositionProvider.Align.End,
            onDismissRequest = { expanded = false },
        ) {
            ListPopupColumn {
                items.forEachIndexed { index, item ->
                    DropdownImpl(
                        item = item,
                        optionSize = items.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = {
                            expanded = false
                            item.onClick?.invoke()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserControlButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    size: Dp = 44.dp,
) {
    NexoCompactAction(
        text = "",
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(size).semantics { contentDescription = description },
    )
}
