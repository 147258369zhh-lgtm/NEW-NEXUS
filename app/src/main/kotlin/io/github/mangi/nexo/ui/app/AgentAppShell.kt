package io.github.mangi.nexo.ui.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.TtsProvider
import io.github.mangi.nexo.data.repository.SpeechSettingsRepository
import io.github.mangi.nexo.fork.meeting.MeetingRoomSummaryRow
import io.github.mangi.nexo.ui.components.AdaptiveTopAppBar
import io.github.mangi.nexo.ui.components.CharacterAvatar
import io.github.mangi.nexo.ui.components.ConversationSidePaneScaffold
import io.github.mangi.nexo.ui.components.NexoMotion
import io.github.mangi.nexo.ui.components.MiuixBackButton
import io.github.mangi.nexo.ui.components.RoleplayChatUi
import io.github.mangi.nexo.ui.components.TopBarBackdrop
import io.github.mangi.nexo.ui.components.NexoGlassIconButton
import io.github.mangi.nexo.ui.components.NexoSculptedIcon
import io.github.mangi.nexo.ui.components.nexoCardSurface
import io.github.mangi.nexo.ui.components.nexoPageAtmosphere
import io.github.mangi.nexo.ui.components.nexoPressScale
import io.github.mangi.nexo.ui.components.nexoControlSurface
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import io.github.mangi.nexo.ui.components.smoothShape
import io.github.mangi.nexo.ui.components.captureForTopBar
import io.github.mangi.nexo.ui.components.rememberTopBarBackdrop
import io.github.mangi.nexo.ui.components.topBarContainerColor
import io.github.mangi.nexo.ui.model.ConversationPaneUiState
import io.github.mangi.nexo.ui.model.ConversationFolderUi
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import io.github.mangi.nexo.ui.navigation.AppRoute
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowListPopup as WindowListPopup

/**
 * Agent App 统一壳层。
 *
 * - 负责全局 Scaffold、状态栏/横向安全边距、顶层工具栏。
 * - 首页工具栏只保留历史入口与溢出菜单，保持聊天舞台干净。
 * - 非首页子路由统一提供返回按钮与标题，避免每个页面各自像独立设置页。
 * - Settings 由标准二级页骨架自己提供 TopAppBar，壳层在此路由不重复绘制。
 */
@Composable
internal fun AgentAppShell(
    currentRoute: AppRoute?,
    isCurrentRoute: Boolean,
    conversationPaneState: ConversationPaneUiState?,
    isConversationPaneOpen: Boolean,
    onBack: () -> Unit,
    onOpenConversationPane: () -> Unit,
    onDismissConversationPane: () -> Unit,
    onSearchConversations: (String) -> Unit,
    onConversationPaneModeChange: (showMeetings: Boolean, meetingRoomId: String?) -> Unit,
    onOpenTerminal: () -> Unit,
    onLaunchKimiWeb: () -> Unit,
    kimiWebLabel: String,
    canStopKimiWeb: Boolean,
    onStopKimiWeb: () -> Unit,
    onRefreshKimiWeb: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenBranches: () -> Unit = {},
    onSelectConversation: (String) -> Unit,
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onConversationArchive: (ConversationSummaryUi) -> Unit,
    onConversationRestore: (ConversationSummaryUi) -> Unit,
    onConversationMoveToFolder: (ConversationSummaryUi) -> Unit,
    onConversationDropToFolder: (conversationId: String, folderId: String) -> Unit = { _, _ -> },
    onPanePlacement: (io.github.mangi.nexo.fork.conversations.ConversationPanePlacement) -> Unit = {},
    onOpenMeetingRoom: (String) -> Unit,
    onMeetingRoomRename: (MeetingRoomSummaryRow) -> Unit,
    onMeetingRoomTogglePin: (MeetingRoomSummaryRow) -> Unit,
    onMeetingRoomExport: (MeetingRoomSummaryRow) -> Unit,
    onMeetingRoomDelete: (MeetingRoomSummaryRow) -> Unit,
    onMeetingRoomArchiveChange: (MeetingRoomSummaryRow, Boolean) -> Unit,
    onCreateFolder: () -> Unit,
    onRenameFolder: (ConversationFolderUi) -> Unit,
    onArchiveViewChange: (Boolean) -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenCharacters: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppControl: () -> Unit,
    onOpenModelProviders: () -> Unit,
    onOpenNotepad: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    homeTitle: String? = null,
    showMeetingsByDefault: Boolean = false,
    activeMeetingRoomId: String? = null,
    meetingArchiveViewOpen: Boolean = false,
    onMeetingArchiveViewChange: (Boolean) -> Unit = {},
    homeCharacter: RoleplayChatUi? = null,
    onOpenCharacter: () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val backdrop = rememberTopBarBackdrop()
    val topBarColor = topBarContainerColor(backdrop)
    val pageContent: @Composable () -> Unit = {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
            ),
            topBar = {
                if (currentRoute !is AppRoute.Settings) {
                    TopBarBackdrop(backdrop) {
                        Box {
                            AgentTopBar(
                                route = currentRoute,
                                scrollBehavior = scrollBehavior,
                                color = topBarColor,
                                onBack = onBack,
                                onOpenConversationPane = onOpenConversationPane,
                                onOpenTerminal = onOpenTerminal,
                                onLaunchKimiWeb = onLaunchKimiWeb,
                                kimiWebLabel = kimiWebLabel,
                                canStopKimiWeb = canStopKimiWeb,
                                onStopKimiWeb = onStopKimiWeb,
                                onRefreshKimiWeb = onRefreshKimiWeb,
                                onOpenBrowser = onOpenBrowser,
                                onOpenBranches = onOpenBranches,
                                homeTitle = homeTitle,
                                homeCharacter = homeCharacter,
                                onOpenCharacter = onOpenCharacter,
                                onOpenAppControl = onOpenAppControl,
                                onOpenNotepad = onOpenNotepad,
                            )
                            if (currentRoute is AppRoute.Home) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    HomeModeSwitch(
                                        showMeetings = showMeetingsByDefault,
                                        onSelect = { onConversationPaneModeChange(it, null) },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .captureForTopBar(backdrop)
                    .then(if (glass) Modifier.nexoPageAtmosphere() else Modifier)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
            ) {
                content(padding)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (conversationPaneState != null && currentRoute is AppRoute.Home) {
            ConversationSidePaneScaffold(
                state = conversationPaneState,
                visible = isConversationPaneOpen,
                backHandlerEnabled = isCurrentRoute,
                onOpen = onOpenConversationPane,
                onDismiss = onDismissConversationPane,
                onSearchChange = onSearchConversations,
                onConversationSelected = onSelectConversation,
                onConversationTogglePin = onConversationTogglePin,
                onConversationRename = onConversationRename,
                onConversationExport = onConversationExport,
                onConversationDelete = onConversationDelete,
                onConversationArchive = onConversationArchive,
                onConversationRestore = onConversationRestore,
                onConversationMoveToFolder = onConversationMoveToFolder,
                onConversationDropToFolder = onConversationDropToFolder,
                onPanePlacement = onPanePlacement,
                onOpenMeetingRoom = onOpenMeetingRoom,
                onMeetingRoomRename = onMeetingRoomRename,
                onMeetingRoomTogglePin = onMeetingRoomTogglePin,
                onMeetingRoomExport = onMeetingRoomExport,
                onMeetingRoomDelete = onMeetingRoomDelete,
                onMeetingRoomArchiveChange = onMeetingRoomArchiveChange,
                onCreateFolder = onCreateFolder,
                onRenameFolder = onRenameFolder,
                onArchiveViewChange = onArchiveViewChange,
                onPaneModeChange = onConversationPaneModeChange,
                meetingArchiveViewOpen = meetingArchiveViewOpen,
                onMeetingArchiveViewChange = onMeetingArchiveViewChange,
                onOpenSettings = onOpenSettings,
                onOpenModelProviders = onOpenModelProviders,
                onOpenTools = onOpenTools,
                onOpenSkills = onOpenSkills,
                onOpenCharacters = onOpenCharacters,
                onOpenPermissions = onOpenPermissions,
                showMeetingsByDefault = showMeetingsByDefault,
                activeMeetingRoomId = activeMeetingRoomId,
            ) {
                pageContent()
            }
        } else {
            pageContent()
        }
    }
}

@Composable
private fun AgentTopBar(
    route: AppRoute?,
    scrollBehavior: ScrollBehavior,
    color: Color,
    onBack: () -> Unit,
    onOpenConversationPane: () -> Unit,
    onOpenTerminal: () -> Unit,
    onLaunchKimiWeb: () -> Unit,
    kimiWebLabel: String,
    canStopKimiWeb: Boolean,
    onStopKimiWeb: () -> Unit,
    onRefreshKimiWeb: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenBranches: () -> Unit,
    homeTitle: String?,
    homeCharacter: RoleplayChatUi?,
    onOpenCharacter: () -> Unit,
    onOpenAppControl: () -> Unit,
    onOpenNotepad: (() -> Unit)? = null,
) {
    val isHome = route is AppRoute.Home
    val navigationIcon: @Composable () -> Unit = {
        if (isHome) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NexoGlassIconButton(
                    onClick = onOpenConversationPane,
                    modifier = Modifier.padding(start = 6.dp),
                    size = 38.dp,
                ) {
                    NexoSculptedIcon(
                        icon = Icons.AutoMirrored.Outlined.ShortText,
                        contentDescription = stringResource(R.string.action_conversation_history),
                        tint = MiuixTheme.colorScheme.onSurface,
                        size = 21.dp,
                    )
                }
                // 角色对话的身份标识放在顶栏左侧，点按进入角色详情；普通对话保持空标题。
                homeCharacter?.let { character ->
                    CharacterTopBarIdentity(character = character, onClick = onOpenCharacter)
                }
            }
        } else {
            MiuixBackButton(onClick = onBack)
        }
    }
    val actions: @Composable RowScope.() -> Unit = {
        if (isHome) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                onOpenNotepad?.let { openNotepad ->
                    NotepadQuickButton(onClick = openNotepad)
                }
                TopBarOverflowMenu(
                    onOpenTerminal = onOpenTerminal,
                    onLaunchKimiWeb = onLaunchKimiWeb,
                    kimiWebLabel = kimiWebLabel,
                    canStopKimiWeb = canStopKimiWeb,
                    onStopKimiWeb = onStopKimiWeb,
                    onRefreshKimiWeb = onRefreshKimiWeb,
                    onOpenBrowser = onOpenBrowser,
                    onOpenBranches = onOpenBranches,
                    onOpenAppControl = onOpenAppControl,
                )
            }
        }
    }

    // 首页聊天舞台与终端这类整屏工具页没有可驱动折叠的滚动列表，大标题会一直展开、
    // 白占一屏顶部；它们使用紧凑标题，其余二级内容页统一使用可折叠大标题。
    val compactTitle = isHome || route is AppRoute.Terminal
    // The centered mode capsules own the home title slot. A room name in the
    // underlying app bar otherwise shows through underneath those controls.
    val topBarTitle = if (isHome) "" else titleForRoute(route)
    if (compactTitle) {
        SmallTopAppBar(
            title = topBarTitle,
            color = color,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
        )
    } else {
        AdaptiveTopAppBar(
            title = topBarTitle,
            color = color,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
        )
    }
}

/**
 * 首页主舞台的模式切换固定在顶栏正中，采用 iOS 27 流体滑动玻璃胶囊与弹簧手感，
 * 无论处于经典或清透液晶皮肤都保持统一的 38dp 精致高度。
 */
@Composable
private fun HomeModeSwitch(
    showMeetings: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val haptic = LocalHapticFeedback.current
    val trackWidth = 136.dp
    val trackHeight = 38.dp
    val innerPad = 3.dp
    val pillWidth = (trackWidth - innerPad * 2) / 2
    val density = LocalDensity.current
    val targetOffset = if (showMeetings) pillWidth else 0.dp
    val targetOffsetPx = with(density) { targetOffset.toPx() }
    val pillWidthPx = with(density) { pillWidth.toPx().coerceAtLeast(1f) }
    val pillOffsetState = animateDpAsState(
        targetValue = targetOffset,
        animationSpec = if (clear) NexoMotion.liquidSpring() else NexoMotion.frostedSpring(),
        label = "home-mode-pill-slide",
    )
    val trackShape = remember { smoothShape(19.dp) }
    val trackFill = when {
        !glass -> colors.surfaceContainerHigh.copy(alpha = 0.94f)
        dark -> Color.White.copy(alpha = if (clear) 0.11f else 0.14f)
        else -> Color(0xFF0F172A).copy(alpha = if (clear) 0.055f else 0.050f)
    }

    // 直接透出顶栏模糊底图，零额外 GPU 模糊 pass 与零暗区错位，并匹配水滴弹性形变动效
    Box(
        modifier = modifier
            .width(trackWidth)
            .height(trackHeight)
            .clip(trackShape)
            .background(trackFill, trackShape)
            .border(
                width = 0.65.dp,
                color = if (dark) {
                    Color.White.copy(alpha = if (clear) 0.22f else 0.16f)
                } else {
                    Color.White.copy(alpha = if (clear) 0.72f else 0.64f)
                },
                shape = trackShape,
            )
            .padding(innerPad),
    ) {
        // 滑动的高亮玻璃胶囊滑块：仅在 graphicsLayer / offset 阶段读动画值（0 重组合）
        Box(
            modifier = Modifier
                .offset { IntOffset(pillOffsetState.value.roundToPx(), 0) }
                .graphicsLayer {
                    val deltaRatio = (kotlin.math.abs(targetOffsetPx - pillOffsetState.value.toPx()) / pillWidthPx).coerceIn(0f, 1f)
                    scaleX = if (clear) 1f + deltaRatio * 0.07f else 1f + deltaRatio * 0.025f
                    scaleY = if (clear) 1f + deltaRatio * 0.04f else 1f + deltaRatio * 0.015f
                }
                .width(pillWidth)
                .height(trackHeight - innerPad * 2)
                .nexoControlSurface(
                    cornerRadius = 16.dp,
                    elevated = true,
                    selected = false,
                    shadowElevation = if (clear) 1.5.dp else 2.dp,
                ),
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeModeSwitchItem(
                label = "会话",
                selected = !showMeetings,
                onClick = {
                    if (showMeetings) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(false)
                    }
                },
                modifier = Modifier.weight(1f),
            )
            HomeModeSwitchItem(
                label = "会议室",
                selected = showMeetings,
                onClick = {
                    if (!showMeetings) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(true)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NotepadQuickButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(38.dp)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.91f, label = "notepad-quick")
            .nexoControlSurface(
                cornerRadius = 19.dp,
                elevated = true,
                pressed = pressed,
                shadowElevation = 1.5.dp,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        NexoSculptedIcon(
            icon = Icons.Rounded.EditNote,
            contentDescription = "打开记事本",
            size = 19.dp,
            tint = colors.onSurface,
        )
    }
}

@Composable
private fun HomeModeSwitchItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val textColor by animateColorAsState(
        targetValue = when {
            selected -> colors.onSurface
            glass -> colors.onSurface.copy(alpha = 0.72f)
            else -> colors.onSurfaceVariantSummary
        },
        animationSpec = NexoMotion.standard(),
        label = "home-mode-text",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.95f, label = "home-mode-$label")
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
    }
}

private val TopBarMenuIconSize = 20.dp

/**
 * 首页顶栏溢出菜单。WindowListPopup 以父布局为锚点，因此与触发按钮包在同一个 Box 中，
 * 弹层从按钮下方右对齐展开。
 */
@Composable
private fun TopBarOverflowMenu(
    onOpenTerminal: () -> Unit,
    onLaunchKimiWeb: () -> Unit,
    kimiWebLabel: String,
    canStopKimiWeb: Boolean,
    onStopKimiWeb: () -> Unit,
    onRefreshKimiWeb: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenBranches: () -> Unit,
    onOpenAppControl: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val hasSpeechPlayback = speechSettings?.let { it.tts != TtsProvider.NONE } == true
    val autoReadEnabled = speechSettings?.chatAutoSpeak == true
    Box {
        NexoGlassIconButton(
            onClick = { onRefreshKimiWeb(); showMenu = true },
            modifier = Modifier.padding(end = 6.dp),
            size = 38.dp,
        ) {
            NexoSculptedIcon(
                icon = Icons.Outlined.MoreHoriz,
                contentDescription = stringResource(R.string.action_more),
                tint = MiuixTheme.colorScheme.onSurface,
                size = 21.dp,
            )
        }
        WindowListPopup(
            show = showMenu,
            alignment = PopupPositionProvider.Align.End,
            enableWindowDim = false,
            onDismissRequest = { showMenu = false },
        ) {
            val openTerminalText = stringResource(R.string.action_open_terminal)
            val appControlText = "软件管家"
            val launchKimiWebText = kimiWebLabel
            val stopKimiWebText = stringResource(R.string.capability_kimi_stop)
            val openBrowserText = stringResource(R.string.action_open_browser)
            val branchesText = stringResource(R.string.branch_graph_title)
            val autoReadText = stringResource(
                if (autoReadEnabled) R.string.speech_disable_auto_read else R.string.speech_enable_auto_read,
            )
            val menuItems = remember(
                openTerminalText,
                appControlText,
                launchKimiWebText,
                openBrowserText,
                branchesText,
                stopKimiWebText,
                canStopKimiWeb,
                autoReadText,
                hasSpeechPlayback,
                autoReadEnabled,
            ) {
                listOf(
                    DropdownItem(
                        text = appControlText,
                        icon = { modifier ->
                            Icon(
                                imageVector = Icons.Rounded.SupportAgent,
                                contentDescription = null,
                                modifier = modifier.size(TopBarMenuIconSize),
                            )
                        },
                    ),
                    DropdownItem(
                        text = openTerminalText,
                        icon = { modifier ->
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                modifier = modifier.size(TopBarMenuIconSize),
                            )
                        },
                    ),
                    DropdownItem(
                        text = launchKimiWebText,
                        icon = { modifier ->
                            Icon(
                                painter = painterResource(R.drawable.ic_kimi_code),
                                contentDescription = null,
                                modifier = modifier.size(TopBarMenuIconSize),
                            )
                        },
                    ),
                    DropdownItem(
                        text = openBrowserText,
                        icon = { modifier ->
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                modifier = modifier.size(TopBarMenuIconSize),
                            )
                        },
                    ),
                    DropdownItem(text = branchesText),
                ) + (if (canStopKimiWeb) {
                    listOf(
                        DropdownItem(
                            text = stopKimiWebText,
                            icon = { modifier ->
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = modifier.size(TopBarMenuIconSize),
                                )
                            },
                        ),
                    )
                } else {
                    emptyList()
                }) + if (hasSpeechPlayback) {
                    listOf(
                        DropdownItem(
                            text = autoReadText,
                            icon = { modifier ->
                                Icon(
                                    imageVector = if (autoReadEnabled) Icons.AutoMirrored.Rounded.VolumeUp
                                        else Icons.AutoMirrored.Rounded.VolumeOff,
                                    contentDescription = null,
                                    modifier = modifier.size(TopBarMenuIconSize),
                                )
                            },
                        ),
                    )
                } else emptyList()
            }
            ListPopupColumn {
                menuItems.forEachIndexed { index, item ->
                    DropdownImpl(
                        item = item,
                        optionSize = menuItems.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = {
                            showMenu = false
                            when {
                                index == 0 -> onOpenAppControl()
                                index == 1 -> onOpenTerminal()
                                index == 2 -> onLaunchKimiWeb()
                                index == 3 -> onOpenBrowser()
                                index == 4 -> onOpenBranches()
                                canStopKimiWeb && index == 5 -> onStopKimiWeb()
                                hasSpeechPlayback && index == menuItems.lastIndex -> speechSettings?.let { current ->
                                    scope.launch {
                                        SpeechSettingsRepository.save(current.copy(chatAutoSpeak = !current.chatAutoSpeak))
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun titleForRoute(route: AppRoute?): String = when (route) {
    is AppRoute.Home, is AppRoute.Browser -> ""
    is AppRoute.AppControlCenter -> "软件管家"
    is AppRoute.Terminal -> stringResource(R.string.route_terminal)
    is AppRoute.Tools -> stringResource(R.string.route_tools)
    is AppRoute.ToolsAndDevices -> stringResource(R.string.settings_tools_devices_title)
    is AppRoute.WebToolsSettings -> stringResource(R.string.web_tools_settings_title)
    is AppRoute.CloudToolsSettings -> "云端工具"
    is AppRoute.Skills -> stringResource(R.string.route_skills)
    is AppRoute.PromptInjection -> "角色与指令"
    is AppRoute.CapabilityCenter -> "能力中心"
    is AppRoute.ApiConnectors -> "REST API 连接"
    is AppRoute.Subagents -> "Subagent"
    is AppRoute.TaskCenter -> stringResource(R.string.route_task_center)
    is AppRoute.A2AAgents -> stringResource(R.string.route_a2a_agents)
    is AppRoute.SelfLearning -> stringResource(R.string.route_self_learning)
    is AppRoute.Characters -> "角色与指令"
    is AppRoute.CharacterDetail -> "角色详情"
    is AppRoute.CharacterEditor -> "编辑角色"
    is AppRoute.CharacterPersona -> "我的人设"
    is AppRoute.CharacterMemory -> "剧情记忆"
    is AppRoute.ConversationInsights -> "会话详情"
    is AppRoute.ConnectorCenter -> "统一连接中心"
    is AppRoute.Permissions -> stringResource(R.string.route_permissions)
    is AppRoute.SystemEnhance -> stringResource(R.string.route_system_enhancements)
    is AppRoute.Settings -> stringResource(R.string.route_settings)
    is AppRoute.DigitalAssistantSettings -> stringResource(R.string.settings_digital_assistant_title)
    is AppRoute.SearchGestureSettings -> stringResource(R.string.settings_search_gestures_title)
    is AppRoute.SpeechSettings -> stringResource(R.string.speech_settings_title)
    is AppRoute.SpeechRecognition -> stringResource(R.string.speech_recognition_title)
    is AppRoute.SpeechWakeAndVoiceprint -> "唤醒词和声纹"
    is AppRoute.SpeechSynthesis -> stringResource(R.string.speech_synthesis_title)
    is AppRoute.SpeechOss -> stringResource(R.string.speech_oss_title)
    is AppRoute.AppearanceSettings -> stringResource(R.string.appearance_title)
    is AppRoute.MessageTypography -> stringResource(R.string.message_typography_title)
    is AppRoute.ConversationArchiveSettings -> stringResource(R.string.conversation_archive_settings_title)
    is AppRoute.MeetingRooms -> stringResource(R.string.meeting_rooms_title)
    is AppRoute.MeetingRoom -> stringResource(R.string.meeting_room_title)
    is AppRoute.MeetingSettings -> stringResource(R.string.meeting_settings_title)
    is AppRoute.DataBackup -> stringResource(R.string.data_backup_title)
    is AppRoute.Memory -> stringResource(R.string.route_memory)
    is AppRoute.LinuxEnvironment -> stringResource(R.string.route_linux_environment)
    is AppRoute.Workspace -> stringResource(R.string.capability_workspace)
    is AppRoute.Projects -> stringResource(R.string.capability_workspace)
    is AppRoute.SharedFolders -> stringResource(R.string.route_shared_folders)
    is AppRoute.LinuxFiles -> stringResource(R.string.route_linux_files)
    is AppRoute.ServiceConnections -> "服务账户与凭据"
    is AppRoute.ExistingImageConnection -> "已有图片连接"
    is AppRoute.ModelProviders -> stringResource(R.string.route_model_providers)
    is AppRoute.LocalModels -> stringResource(R.string.local_models_title)
    is AppRoute.CommunityCatalog -> "从 models.dev 添加"
    is AppRoute.CommunityCatalogProvider -> "选择模型"
    is AppRoute.McpServers -> stringResource(R.string.route_mcp_servers)
    is AppRoute.AgentMetrics -> stringResource(R.string.route_agent_metrics)
    is AppRoute.ConversationBranches -> stringResource(R.string.branch_graph_title)
    is AppRoute.AgentMetricDetail -> stringResource(R.string.metrics_detail_title)
    is AppRoute.AgentTokenPricing -> stringResource(R.string.metrics_prices_title)
    is AppRoute.AgentTokenPriceEditor -> stringResource(R.string.metrics_prices_edit)
    is AppRoute.McpServerDetail -> stringResource(R.string.route_mcp_server_detail)
    is AppRoute.McpCatalog -> stringResource(R.string.mcp_catalog_title)
    is AppRoute.ModelProviderDetail -> stringResource(R.string.route_provider_details)
    is AppRoute.ModelProviderNew -> stringResource(R.string.route_new_provider)
    null -> stringResource(R.string.app_name)
}

@Composable
private fun CharacterTopBarIdentity(character: RoleplayChatUi, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(smoothShape(20.dp))
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CharacterAvatar(
            name = character.characterName,
            avatarPath = character.avatarPath,
            size = 32.dp,
            shape = CircleShape,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = character.characterName,
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
    }
}
