package io.github.mangi.nexo.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.model.AppearanceAccentColor
import io.github.mangi.nexo.data.model.AppearanceCanvasTint
import io.github.mangi.nexo.data.model.AppearanceDividerInset
import io.github.mangi.nexo.data.model.AppearanceFontFamily
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.AppearanceHapticStrength
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import io.github.mangi.nexo.data.model.AppearancePaletteStyle
import io.github.mangi.nexo.data.model.AppearancePerformanceMode
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.model.AppearanceSkin
import io.github.mangi.nexo.data.model.AppearanceThemeMode
import io.github.mangi.nexo.data.model.AppearanceTopBarBlurStyle
import io.github.mangi.nexo.data.model.MAX_INTERFACE_SCALE
import io.github.mangi.nexo.data.model.MIN_INTERFACE_SCALE
import io.github.mangi.nexo.data.model.normalizeInterfaceScale
import io.github.mangi.nexo.data.repository.AppearanceSettingsRepository
import io.github.mangi.nexo.ui.app.LocalAppearanceLivePreviewSetter
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.LanguagePreference
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoHapticEvent
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoSegmentedTabs
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSliderPreference as SliderPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.mangi.nexo.ui.components.nexoControlSurface
import io.github.mangi.nexo.ui.components.nexoFieldSurface
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import io.github.mangi.nexo.ui.components.nexoGlassSwitchColors
import io.github.mangi.nexo.ui.components.nexoPageAtmosphere
import io.github.mangi.nexo.ui.components.nexoPressScale
import io.github.mangi.nexo.ui.components.performNexoHaptic
import io.github.mangi.nexo.ui.components.scaledNexoCorner
import io.github.mangi.nexo.ui.components.smoothShape
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 1:1 严格对应的 4 大「实时预览舞台 & 下方 DIY 设置分类」：
 * 上方预览标签与下方工作区分类 Tab 名称、顺序、内容完全一致，切哪一栏就看哪一栏的实时变化。
 */
private enum class DiyCategoryScene(val label: String) {
    COLOR_MATERIAL("色彩与材质"),
    LIST_ICONS("列表与图标"),
    CONTROLS_POPUP("控件与弹窗"),
    FONT_MOTION("字体与动效"),
}

@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit, onOpenMessageTypography: () -> Unit = {}) {
    val appearance = LocalAppearanceSettings.current
    val setLivePreview = LocalAppearanceLivePreviewSetter.current
    val context = LocalContext.current
    val view = LocalView.current
    val saveFailedMessage = stringResource(R.string.appearance_save_failed)
    val coroutineScope = rememberCoroutineScope()

    // 上方预览舞台与下方分类 Tab 共用同一个 0..3 索引，1:1 严格锁定
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val activeScene = DiyCategoryScene.entries[selectedTab.coerceIn(0, DiyCategoryScene.entries.lastIndex)]
    var lastAdjustedHint by rememberSaveable { mutableStateOf("拖动下方任意滑杆或切换选项，此处实时呈现改变") }

    val screenHeight = LocalConfiguration.current.screenHeightDp
    var compactPreview by rememberSaveable(screenHeight < 520) { mutableStateOf(screenHeight < 520) }

    val colorTabListState = rememberLazyListState()
    val listIconTabListState = rememberLazyListState()
    val controlPopupTabListState = rememberLazyListState()
    val fontMotionTabListState = rememberLazyListState()

    // 各分类下的折叠面板状态
    var expandSkinSection by rememberSaveable { mutableStateOf(true) }
    var expandColorDiySection by rememberSaveable { mutableStateOf(true) }
    var expandMaterialSection by rememberSaveable { mutableStateOf(true) }

    var expandIconSection by rememberSaveable { mutableStateOf(true) }
    var expandLayoutSection by rememberSaveable { mutableStateOf(true) }

    var expandControlSection by rememberSaveable { mutableStateOf(true) }
    var expandDialogSection by rememberSaveable { mutableStateOf(true) }

    var expandFontSection by rememberSaveable { mutableStateOf(true) }
    var expandSpringSection by rememberSaveable { mutableStateOf(true) }
    var expandHapticSection by rememberSaveable { mutableStateOf(true) }
    var expandGestureSection by rememberSaveable { mutableStateOf(false) }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var showScaleDialog by remember { mutableStateOf(false) }
    var scaleInput by remember { mutableStateOf("") }

    // 滑杆草稿状态
    var scaleDraft by remember(appearance.interfaceScale) { mutableFloatStateOf(appearance.interfaceScale * 100f) }
    var opacityDraft by remember { mutableFloatStateOf(appearance.glassOpacityMultiplier * 100f) }
    var blurDraft by remember { mutableFloatStateOf(appearance.glassBlurMultiplier * 100f) }
    var borderDraft by remember { mutableFloatStateOf(appearance.glassBorderIntensity * 100f) }
    var atmosphereDraft by remember { mutableFloatStateOf(appearance.atmosphereIntensity * 100f) }
    var shadowDraft by remember { mutableFloatStateOf(appearance.shadowIntensity * 100f) }
    var cornerDraft by remember { mutableFloatStateOf(appearance.cornerRadiusScale * 100f) }
    var cardMarginDraft by remember { mutableFloatStateOf(appearance.cardHorizontalMarginDp) }
    var rowPaddingDraft by remember { mutableFloatStateOf(appearance.rowVerticalPaddingDp) }
    var spacingDraft by remember { mutableFloatStateOf(appearance.cardSpacingScale * 100f) }
    var dividerAlphaDraft by remember { mutableFloatStateOf(appearance.dividerAlphaScale * 100f) }
    var dividerThickDraft by remember { mutableFloatStateOf(appearance.dividerThicknessDp) }

    var hueDraft by remember { mutableFloatStateOf(appearance.customAccentHue) }
    var saturationDraft by remember { mutableFloatStateOf(appearance.customAccentSaturation * 100f) }
    var lightnessDraft by remember { mutableFloatStateOf(appearance.customAccentLightness * 100f) }
    var secHueShiftDraft by remember { mutableFloatStateOf(appearance.secondaryHueShift) }

    var iconSizeDraft by remember { mutableFloatStateOf(appearance.iconSizeDp) }
    var iconSecAlphaDraft by remember { mutableFloatStateOf(appearance.iconSecondaryAlpha * 100f) }
    var iconVibrancyDraft by remember { mutableFloatStateOf(appearance.iconVibrancy * 100f) }

    var sliderTrackDraft by remember { mutableFloatStateOf(appearance.sliderTrackHeightDp) }
    var sliderThumbDraft by remember { mutableFloatStateOf(appearance.sliderThumbSizeDp) }
    var btnCornerDraft by remember { mutableFloatStateOf(appearance.buttonCornerScale * 100f) }
    var btnHeightDraft by remember { mutableFloatStateOf(appearance.buttonHeightScale * 100f) }
    var switchScaleDraft by remember { mutableFloatStateOf(appearance.switchScale * 100f) }
    var inputCornerDraft by remember { mutableFloatStateOf(appearance.inputCornerScale * 100f) }
    var inputBorderDraft by remember { mutableFloatStateOf(appearance.inputBorderScale * 100f) }

    var dialogCornerDraft by remember { mutableFloatStateOf(appearance.dialogCornerRadiusDp) }
    var dialogOpacityDraft by remember { mutableFloatStateOf(appearance.dialogOpacityMultiplier * 100f) }
    var dialogDimDraft by remember { mutableFloatStateOf(appearance.dialogDimAmount * 100f) }
    var dialogBorderDraft by remember { mutableFloatStateOf(appearance.dialogBorderIntensity * 100f) }

    var fontWeightDraft by remember { mutableFloatStateOf(appearance.fontWeightOffset.toFloat()) }
    var letterSpacingDraft by remember { mutableFloatStateOf(appearance.globalLetterSpacingSp) }
    var lineHeightScaleDraft by remember { mutableFloatStateOf(appearance.globalLineHeightScale * 100f) }
    var titleScaleDraft by remember { mutableFloatStateOf(appearance.titleScaleMultiplier * 100f) }

    var bounceDraft by remember { mutableFloatStateOf(appearance.bounceIntensity * 100f) }
    var dampingDraft by remember { mutableFloatStateOf(appearance.springDamping * 100f) }
    var stiffnessDraft by remember { mutableFloatStateOf(appearance.springStiffness) }
    var animSpeedDraft by remember { mutableFloatStateOf(appearance.animationSpeedScale * 100f) }
    var swipeDraft by remember(appearance.homeModeSwipeThresholdDp) { mutableFloatStateOf(appearance.homeModeSwipeThresholdDp) }

    val blurSupported = isRuntimeShaderSupported()

    DisposableEffect(setLivePreview) {
        onDispose { setLivePreview?.invoke(null) }
    }

    LaunchedEffect(appearance, isDraggingSlider) {
        if (!isDraggingSlider) {
            opacityDraft = appearance.glassOpacityMultiplier * 100f
            blurDraft = appearance.glassBlurMultiplier * 100f
            borderDraft = appearance.glassBorderIntensity * 100f
            atmosphereDraft = appearance.atmosphereIntensity * 100f
            shadowDraft = appearance.shadowIntensity * 100f
            cornerDraft = appearance.cornerRadiusScale * 100f
            cardMarginDraft = appearance.cardHorizontalMarginDp
            rowPaddingDraft = appearance.rowVerticalPaddingDp
            spacingDraft = appearance.cardSpacingScale * 100f
            dividerAlphaDraft = appearance.dividerAlphaScale * 100f
            dividerThickDraft = appearance.dividerThicknessDp
            hueDraft = appearance.customAccentHue
            saturationDraft = appearance.customAccentSaturation * 100f
            lightnessDraft = appearance.customAccentLightness * 100f
            secHueShiftDraft = appearance.secondaryHueShift
            iconSizeDraft = appearance.iconSizeDp
            iconSecAlphaDraft = appearance.iconSecondaryAlpha * 100f
            iconVibrancyDraft = appearance.iconVibrancy * 100f
            sliderTrackDraft = appearance.sliderTrackHeightDp
            sliderThumbDraft = appearance.sliderThumbSizeDp
            btnCornerDraft = appearance.buttonCornerScale * 100f
            btnHeightDraft = appearance.buttonHeightScale * 100f
            switchScaleDraft = appearance.switchScale * 100f
            inputCornerDraft = appearance.inputCornerScale * 100f
            inputBorderDraft = appearance.inputBorderScale * 100f
            dialogCornerDraft = appearance.dialogCornerRadiusDp
            dialogOpacityDraft = appearance.dialogOpacityMultiplier * 100f
            dialogDimDraft = appearance.dialogDimAmount * 100f
            dialogBorderDraft = appearance.dialogBorderIntensity * 100f
            fontWeightDraft = appearance.fontWeightOffset.toFloat()
            letterSpacingDraft = appearance.globalLetterSpacingSp
            lineHeightScaleDraft = appearance.globalLineHeightScale * 100f
            titleScaleDraft = appearance.titleScaleMultiplier * 100f
            bounceDraft = appearance.bounceIntensity * 100f
            dampingDraft = appearance.springDamping * 100f
            stiffnessDraft = appearance.springStiffness
            animSpeedDraft = appearance.animationSpeedScale * 100f
        }
    }

    fun previewLive(scene: DiyCategoryScene, hint: String = "", transform: (AppearanceSettings) -> AppearanceSettings) {
        isDraggingSlider = true
        selectedTab = scene.ordinal
        if (hint.isNotBlank()) lastAdjustedHint = hint
        setLivePreview?.invoke(transform(appearance).normalized())
    }

    fun update(scene: DiyCategoryScene? = null, hint: String = "", transform: (AppearanceSettings) -> AppearanceSettings) {
        isDraggingSlider = false
        if (scene != null) selectedTab = scene.ordinal
        if (hint.isNotBlank()) lastAdjustedHint = hint
        val write = AppearanceSettingsRepository.saveAppearanceChange(transform)
        coroutineScope.launch {
            try {
                write.await()
                setLivePreview?.invoke(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setLivePreview?.invoke(null)
                Toast.makeText(context, saveFailedMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun commitScale(percent: Float) {
        val scale = normalizeInterfaceScale(percent.roundToInt() / 100f)
        scaleDraft = scale * 100f
        update(DiyCategoryScene.FONT_MOTION, "界面整体缩放 → ${(scale * 100).roundToInt()}%") { current ->
            current.copy(interfaceScale = scale)
        }
    }

    val themeModes = AppearanceThemeMode.entries
    val themeModeLabels = listOf(
        stringResource(R.string.appearance_theme_system),
        stringResource(R.string.appearance_theme_light),
        stringResource(R.string.appearance_theme_dark),
    )
    val skins = listOf(AppearanceSkin.CLASSIC, AppearanceSkin.LIQUID_GLASS)
    val skinLabels = listOf(
        stringResource(R.string.appearance_skin_classic),
        stringResource(R.string.appearance_skin_liquid_glass),
    )
    val glassStyles = AppearanceGlassStyle.entries
    val glassStyleLabels = listOf(
        stringResource(R.string.appearance_glass_style_clear),
        stringResource(R.string.appearance_glass_style_frosted),
    )
    val glassStyleSummaries = listOf(
        stringResource(R.string.appearance_glass_style_clear_summary),
        stringResource(R.string.appearance_glass_style_frosted_summary),
    )
    val canvasTints = AppearanceCanvasTint.entries
    val canvasTintLabels = listOf(
        "标准纯净底（默认）",
        "温润丝绸暖瓷",
        "清冷极地雾白",
        "护眼羊皮米黄",
        "深邃冷岩灰底",
    )
    val performanceModes = AppearancePerformanceMode.entries
    val performanceModeLabels = listOf(
        "极致顺滑（零模糊满帧）",
        "均衡流畅（推荐）",
        "旗舰全特效",
    )
    val performanceModeSummaries = listOf(
        "关闭实时背景模糊、曲面折射与卡片投影，全程 120Hz 丝滑滚动",
        "智能限制模糊半径与采样层数，兼顾通透光学层次与高帧率顺滑响应",
        "开启完整高斯磨砂半径与边缘色散折射，呈现极致光学质感",
    )
    val paletteStyles = AppearancePaletteStyle.entries
    val paletteLabels = listOf(
        stringResource(R.string.appearance_palette_tonal_spot),
        stringResource(R.string.appearance_palette_neutral),
        stringResource(R.string.appearance_palette_vibrant),
        stringResource(R.string.appearance_palette_expressive),
        stringResource(R.string.appearance_palette_rainbow),
        stringResource(R.string.appearance_palette_fruit_salad),
        stringResource(R.string.appearance_palette_monochrome),
        stringResource(R.string.appearance_palette_fidelity),
        stringResource(R.string.appearance_palette_content),
    )
    val accentColors = AppearanceAccentColor.entries
    val accentLabels = listOf(
        stringResource(R.string.appearance_accent_system),
        stringResource(R.string.appearance_accent_blue),
        stringResource(R.string.appearance_accent_purple),
        stringResource(R.string.appearance_accent_pink),
        stringResource(R.string.appearance_accent_red),
        stringResource(R.string.appearance_accent_orange),
        stringResource(R.string.appearance_accent_yellow),
        stringResource(R.string.appearance_accent_green),
        stringResource(R.string.appearance_accent_teal),
    )
    val iconStyles = AppearanceIconStyle.entries
    val iconStyleLabels = listOf(
        "经典高对比双色（原厂鲜明推荐）",
        "经典冷暖雅致双色（iOS 经典搭配）",
        "经典琉璃浮雕双色（ColorOS 立体层次）",
    )
    val iconStyleSummaries = listOf(
        "无外框束缚，同色系醇厚渐变主结构 + 清透副结构 + 精准负空间高光镂空",
        "主结构采用纯正主色，副结构搭配 iOS 原生级经典冷暖谐和邻近色，明快耐看",
        "在经典双色基础上强化层间接触投影与顶部琉璃高光切边，立体浮雕感十足",
    )
    val dividerInsets = AppearanceDividerInset.entries
    val dividerInsetLabels = listOf(
        "对齐文字左缘（推荐）",
        "通栏延伸（左右留白 16dp）",
        "完全隐藏分割线",
    )
    val blurStyles = AppearanceTopBarBlurStyle.entries
    val blurStyleLabels = listOf(
        stringResource(R.string.appearance_blur_style_gaussian),
        stringResource(R.string.appearance_blur_style_progressive),
    )
    val blurStyleSummaries = listOf(
        stringResource(R.string.appearance_blur_style_gaussian_summary),
        stringResource(R.string.appearance_blur_style_progressive_summary),
    )
    val fontFamilies = AppearanceFontFamily.entries
    val fontFamilyLabels = listOf(
        "系统默认标准黑体（原生推荐）",
        "思源黑体·标准方正（Noto Sans SC）",
        "清朗屏显方正黑体（OPPOSans / MiSans 屏显风）",
        "现代几何标准黑体（HarmonyOS / 普惠体风）",
        "标准现代等线黑体（DengXian 端正中黑）",
        "标准方正等宽体（JetBrains Mono）",
    )
    val hapticStrengths = AppearanceHapticStrength.entries
    val hapticStrengthLabels = listOf(
        "关闭触觉振动",
        "轻柔微振（Light Tick · 如呼吸轻抚）",
        "清脆微动（Crisp Tick · 默认推荐）",
        "扎实机械按键（Mechanical Click · 段落感）",
        "强力重锤确认（Heavy Impact · 浑厚反馈）",
    )

    MiuixScaffoldPage(
        title = stringResource(R.string.appearance_title),
        onBack = onBack,
        listState = listOf(colorTabListState, listIconTabListState, controlPopupTabListState, fontMotionTabListState)[selectedTab.coerceIn(0, 3)],
        aboveContent = {
            Column(modifier = Modifier.fillMaxWidth()) {
                AppearanceLivePreviewStage(
                    appearance = appearance,
                    scene = activeScene,
                    lastAdjustedHint = lastAdjustedHint,
                    onSelectScene = { scene -> selectedTab = scene.ordinal },
                    compact = compactPreview,
                    onToggleCompact = { compactPreview = !compactPreview },
                    onResetAll = {
                        update(hint = "已恢复默认外观设置") { current ->
                            AppearanceSettings(messageTypography = current.messageTypography)
                        }
                    },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(top = 4.dp, bottom = 2.dp),
                )
                NexoSegmentedTabs(
                    tabs = DiyCategoryScene.entries.map { it.label },
                    selectedTabIndex = selectedTab.coerceIn(0, 3),
                    onTabSelected = { tab -> selectedTab = tab },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        },
    ) {
        // ═══════════════════════════════════════════════════════════════════════
        // 分类 0: 色彩与材质 (1:1 对应上方「色彩与材质」预览舞台)
        // ═══════════════════════════════════════════════════════════════════════
        if (selectedTab == 0) item(key = "tab0_skin_base") {
            DiyCollapsibleSection(
                title = "基底皮肤、明暗与画布底色",
                badge = "${if (appearance.skin.isGlass) "清透玻璃" else "经典平面"} · ${canvasTintLabels[appearance.canvasTintPreset.ordinal].substringBefore('（')}",
                icon = Icons.Rounded.Palette,
                tone = NexoIconTone.MODEL,
                expanded = expandSkinSection,
                onToggle = { expandSkinSection = !expandSkinSection },
            ) {
                OverlayDropdownPreference(
                    title = stringResource(R.string.appearance_skin),
                    items = skinLabels,
                    selectedIndex = skins.indexOf(appearance.skin).coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        skins.getOrNull(index)?.let { skin ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "皮肤材质 → ${skinLabels[index]}") { current ->
                                current.copy(skin = skin)
                            }
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.skin.isGlass,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.appearance_glass_style),
                        summary = glassStyleSummaries[appearance.glassStyle.ordinal],
                        items = glassStyleLabels,
                        selectedIndex = appearance.glassStyle.ordinal,
                        onSelectedIndexChange = { index ->
                            glassStyles.getOrNull(index)?.let { style ->
                                update(DiyCategoryScene.COLOR_MATERIAL, "玻璃风格 → ${glassStyleLabels[index]}") { current ->
                                    current.copy(glassStyle = style)
                                }
                            }
                        },
                    )
                }
                OverlayDropdownPreference(
                    title = stringResource(R.string.appearance_theme_mode),
                    items = themeModeLabels,
                    selectedIndex = appearance.themeMode.ordinal,
                    onSelectedIndexChange = { index ->
                        themeModes.getOrNull(index)?.let { mode ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "深浅模式 → ${themeModeLabels[index]}") { current ->
                                current.copy(themeMode = mode)
                            }
                        }
                    },
                )
                OverlayDropdownPreference(
                    title = "页面画布底色冷暖色调",
                    summary = "直接改变全软件页面与上方预览框的背景冷暖底色",
                    items = canvasTintLabels,
                    selectedIndex = appearance.canvasTintPreset.ordinal,
                    onSelectedIndexChange = { index ->
                        canvasTints.getOrNull(index)?.let { preset ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "画布底色 → ${canvasTintLabels[index]}") { current ->
                                current.copy(canvasTintPreset = preset)
                            }
                        }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_pure_black),
                    summary = "深色模式下将背景切换为纯黑 OLED 零功耗底",
                    checked = appearance.pureBlackEnabled,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.COLOR_MATERIAL, "纯黑底色 → ${if (enabled) "开启" else "关闭"}") {
                            it.copy(pureBlackEnabled = enabled)
                        }
                    },
                )
            }
        }

        if (selectedTab == 0) item(key = "tab0_color_hsl") {
            val colorBadge = if (appearance.customAccentEnabled) {
                "HSL 自定义 (${hueDraft.roundToInt()}°)"
            } else {
                accentLabels[appearance.accentColor.ordinal]
            }
            DiyCollapsibleSection(
                title = "主辅色与 HSL 无极调色盘",
                badge = colorBadge,
                icon = Icons.Rounded.AutoAwesome,
                tone = NexoIconTone.DATA,
                expanded = expandColorDiySection,
                onToggle = { expandColorDiySection = !expandColorDiySection },
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_monet),
                    summary = "根据种子色动态派生全局按钮、高亮、开关与辅助容器色阶",
                    checked = appearance.monetEnabled,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.COLOR_MATERIAL, "动态取色 → ${if (enabled) "开启" else "关闭"}") { current ->
                            current.copy(monetEnabled = enabled)
                        }
                    },
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.appearance_palette_style),
                    summary = "控制主次色相跨度与整体色彩活跃度",
                    items = paletteLabels,
                    selectedIndex = appearance.paletteStyle.ordinal,
                    onSelectedIndexChange = { index ->
                        paletteStyles.getOrNull(index)?.let { style ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "调色盘风格 → ${paletteLabels[index]}") { current ->
                                current.copy(paletteStyle = style, monetEnabled = true)
                            }
                        }
                    },
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.appearance_accent_color),
                    summary = if (appearance.customAccentEnabled) "已启用下方 HSL 无极调色盘" else "快速选择预设强调色",
                    enabled = !appearance.customAccentEnabled,
                    items = accentLabels,
                    selectedIndex = appearance.accentColor.ordinal,
                    onSelectedIndexChange = { index ->
                        accentColors.getOrNull(index)?.let { accent ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "强调色 → ${accentLabels[index]}") { current ->
                                current.copy(accentColor = accent, monetEnabled = true)
                            }
                        }
                    },
                )
                SwitchPreference(
                    title = "启用 HSL 无极自定义主色",
                    summary = "自由调配 360° 任意色相、饱和度与明度",
                    checked = appearance.customAccentEnabled,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.COLOR_MATERIAL, "HSL 自定义主色 → ${if (enabled) "开启" else "关闭"}") { current ->
                            current.copy(customAccentEnabled = enabled, monetEnabled = if (enabled) true else current.monetEnabled)
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.customAccentEnabled,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    val liveCustomColor = remember(hueDraft, saturationDraft, lightnessDraft) {
                        Color.hsl(
                            hue = hueDraft.coerceIn(0f, 360f),
                            saturation = (saturationDraft / 100f).coerceIn(0.15f, 1f),
                            lightness = (lightnessDraft / 100f).coerceIn(0.25f, 0.80f),
                        )
                    }
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(liveCustomColor)
                                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color.hsl(0f, 0.85f, 0.55f),
                                                Color.hsl(60f, 0.85f, 0.55f),
                                                Color.hsl(120f, 0.85f, 0.55f),
                                                Color.hsl(180f, 0.85f, 0.55f),
                                                Color.hsl(240f, 0.85f, 0.55f),
                                                Color.hsl(300f, 0.85f, 0.55f),
                                                Color.hsl(360f, 0.85f, 0.55f),
                                            ),
                                        ),
                                    ),
                            )
                            Text(
                                text = "H${hueDraft.roundToInt()}° S${saturationDraft.roundToInt()}% L${lightnessDraft.roundToInt()}%",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        SliderPreference(
                            title = "主色色相 (Hue)",
                            value = hueDraft.coerceIn(0f, 360f),
                            valueRange = 0f..360f,
                            onValueChange = { value ->
                                hueDraft = value
                                previewLive(DiyCategoryScene.COLOR_MATERIAL, "主色色相 → ${value.roundToInt()}°") {
                                    it.copy(customAccentHue = value, customAccentEnabled = true)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.COLOR_MATERIAL, "主色色相 → ${hueDraft.roundToInt()}°") {
                                    it.copy(customAccentHue = hueDraft, customAccentEnabled = true)
                                }
                            },
                            valueText = "${hueDraft.roundToInt()}°",
                        )
                        SliderPreference(
                            title = "主色饱和度 (Saturation)",
                            value = saturationDraft.coerceIn(15f, 100f),
                            valueRange = 15f..100f,
                            onValueChange = { value ->
                                saturationDraft = value
                                previewLive(DiyCategoryScene.COLOR_MATERIAL, "主色饱和度 → ${value.roundToInt()}%") {
                                    it.copy(customAccentSaturation = value / 100f, customAccentEnabled = true)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.COLOR_MATERIAL, "主色饱和度 → ${saturationDraft.roundToInt()}%") {
                                    it.copy(customAccentSaturation = saturationDraft / 100f, customAccentEnabled = true)
                                }
                            },
                            valueText = "${saturationDraft.roundToInt()}%",
                        )
                        SliderPreference(
                            title = "主色明度 (Lightness)",
                            value = lightnessDraft.coerceIn(25f, 80f),
                            valueRange = 25f..80f,
                            onValueChange = { value ->
                                lightnessDraft = value
                                previewLive(DiyCategoryScene.COLOR_MATERIAL, "主色明度 → ${value.roundToInt()}%") {
                                    it.copy(customAccentLightness = value / 100f, customAccentEnabled = true)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.COLOR_MATERIAL, "主色明度 → ${lightnessDraft.roundToInt()}%") {
                                    it.copy(customAccentLightness = lightnessDraft / 100f, customAccentEnabled = true)
                                }
                            },
                            valueText = "${lightnessDraft.roundToInt()}%",
                        )
                    }
                }
                SliderPreference(
                    title = "次级强调色冷暖色相偏移",
                    summary = "调节上方预览右上方副光斑与全局次级高亮胶囊的色相跨度",
                    value = secHueShiftDraft.coerceIn(-120f, 120f),
                    valueRange = -120f..120f,
                    onValueChange = { value ->
                        secHueShiftDraft = value
                        previewLive(DiyCategoryScene.COLOR_MATERIAL, "次级色相偏移 → ${value.roundToInt()}°") {
                            it.copy(secondaryHueShift = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.COLOR_MATERIAL, "次级色相偏移 → ${secHueShiftDraft.roundToInt()}°") {
                            it.copy(secondaryHueShift = secHueShiftDraft)
                        }
                    },
                    valueText = "${if (secHueShiftDraft > 0) "+" else ""}${secHueShiftDraft.roundToInt()}°",
                    showKeyPoints = true,
                    keyPoints = listOf(-60f, 0f, 60f),
                )
            }
        }

        if (selectedTab == 0) item(key = "tab0_card_optics") {
            DiyCollapsibleSection(
                title = "卡片透度、切边光影与模糊档位",
                badge = "透度 ${opacityDraft.roundToInt()}% · 切边 ${borderDraft.roundToInt()}%",
                icon = Icons.Rounded.Tune,
                tone = NexoIconTone.TOOL,
                expanded = expandMaterialSection,
                onToggle = { expandMaterialSection = !expandMaterialSection },
                headerAction = {
                    NexoCompactAction(
                        text = "重置材质",
                        icon = Icons.Rounded.RestartAlt,
                        onClick = {
                            update(DiyCategoryScene.COLOR_MATERIAL, "已重置卡片材质参数") { current ->
                                current.copy(
                                    performanceMode = AppearancePerformanceMode.BALANCED,
                                    glassOpacityMultiplier = 1f,
                                    glassBlurMultiplier = 1f,
                                    glassBorderIntensity = 1f,
                                    atmosphereIntensity = 1f,
                                    shadowIntensity = 1f,
                                    glassRefractionEnabled = true,
                                    surfaceShadowEnabled = true,
                                )
                            }
                        },
                    )
                },
            ) {
                OverlayDropdownPreference(
                    title = "流畅度与渲染档位",
                    summary = performanceModeSummaries[appearance.performanceMode.ordinal],
                    items = performanceModeLabels,
                    selectedIndex = appearance.performanceMode.ordinal,
                    onSelectedIndexChange = { index ->
                        performanceModes.getOrNull(index)?.let { mode ->
                            update(DiyCategoryScene.COLOR_MATERIAL, "渲染档位 → ${performanceModeLabels[index]}") { current ->
                                current.copy(performanceMode = mode)
                            }
                        }
                    },
                )
                SliderPreference(
                    title = "卡片透度与浓度",
                    summary = "越低越清澈透出背后彩色光晕，越高越实色稳重（经典与玻璃皮肤均实时可见）",
                    value = opacityDraft.coerceIn(20f, 180f),
                    valueRange = 20f..180f,
                    onValueChange = { value ->
                        opacityDraft = value
                        previewLive(DiyCategoryScene.COLOR_MATERIAL, "卡片透度与浓度 → ${value.roundToInt()}%") {
                            it.copy(glassOpacityMultiplier = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.COLOR_MATERIAL, "卡片透度与浓度 → ${opacityDraft.roundToInt()}%") {
                            it.copy(glassOpacityMultiplier = opacityDraft / 100f)
                        }
                    },
                    valueText = "${opacityDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(40f, 75f, 100f, 140f),
                )
                SliderPreference(
                    title = "边缘高光切边强度与粗细",
                    summary = "调节卡片外围光学亮边对比度与描边线宽（0% 无框 — 200% 鲜明亮边）",
                    value = borderDraft.coerceIn(0f, 200f),
                    valueRange = 0f..200f,
                    onValueChange = { value ->
                        borderDraft = value
                        previewLive(DiyCategoryScene.COLOR_MATERIAL, "边缘高光切边 → ${value.roundToInt()}%") {
                            it.copy(glassBorderIntensity = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.COLOR_MATERIAL, "边缘高光切边 → ${borderDraft.roundToInt()}%") {
                            it.copy(glassBorderIntensity = borderDraft / 100f)
                        }
                    },
                    valueText = "${borderDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(0f, 60f, 100f, 150f),
                )
                SliderPreference(
                    title = "背景氛围流光强度",
                    summary = "调节页面与预览舞台背后双色光晕的弥散浓度（0% 为纯色底）",
                    value = atmosphereDraft.coerceIn(0f, 180f),
                    valueRange = 0f..180f,
                    onValueChange = { value ->
                        atmosphereDraft = value
                        previewLive(DiyCategoryScene.COLOR_MATERIAL, "背景氛围流光 → ${value.roundToInt()}%") {
                            it.copy(atmosphereIntensity = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.COLOR_MATERIAL, "背景氛围流光 → ${atmosphereDraft.roundToInt()}%") {
                            it.copy(atmosphereIntensity = atmosphereDraft / 100f)
                        }
                    },
                    valueText = "${atmosphereDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(0f, 60f, 100f, 140f),
                )
                SwitchPreference(
                    title = "卡片立体投影",
                    summary = "开启后为悬浮卡片、按钮与弹窗注入柔和景深阴影",
                    checked = appearance.surfaceShadowEnabled && appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH,
                    enabled = appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.COLOR_MATERIAL, "卡片立体投影 → ${if (enabled) "开启" else "关闭"}") { current ->
                            current.copy(surfaceShadowEnabled = enabled)
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.surfaceShadowEnabled && appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    SliderPreference(
                        title = "卡片投影深浅扩散度",
                        summary = "调节卡片与弹窗悬浮阴影的弥散半径与浓度",
                        value = shadowDraft.coerceIn(0f, 180f),
                        valueRange = 0f..180f,
                        onValueChange = { value ->
                            shadowDraft = value
                            previewLive(DiyCategoryScene.COLOR_MATERIAL, "卡片投影扩散度 → ${value.roundToInt()}%") {
                                it.copy(shadowIntensity = value / 100f)
                            }
                        },
                        onValueChangeFinished = {
                            update(DiyCategoryScene.COLOR_MATERIAL, "卡片投影扩散度 → ${shadowDraft.roundToInt()}%") {
                                it.copy(shadowIntensity = shadowDraft / 100f)
                            }
                        },
                        valueText = "${shadowDraft.roundToInt()}%",
                        showKeyPoints = true,
                        keyPoints = listOf(50f, 100f, 150f),
                    )
                }
                SwitchPreference(
                    title = stringResource(R.string.appearance_blur),
                    checked = appearance.blurEnabled && blurSupported,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.COLOR_MATERIAL, "实时模糊 → ${if (enabled) "开启" else "关闭"}") { current ->
                            current.copy(blurEnabled = enabled)
                        }
                    },
                    enabled = blurSupported,
                )
                val liveBlurActive = appearance.blurEnabled &&
                    blurSupported &&
                    appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH
                AnimatedVisibility(
                    visible = liveBlurActive,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        OverlayDropdownPreference(
                            title = stringResource(R.string.appearance_blur_style),
                            summary = blurStyleSummaries[appearance.topBarBlurStyle.ordinal],
                            items = blurStyleLabels,
                            selectedIndex = appearance.topBarBlurStyle.ordinal,
                            onSelectedIndexChange = { index ->
                                blurStyles.getOrNull(index)?.let { style ->
                                    update(DiyCategoryScene.COLOR_MATERIAL, "顶栏模糊风格 → ${blurStyleLabels[index]}") { current ->
                                        current.copy(topBarBlurStyle = style)
                                    }
                                }
                            },
                        )
                        SliderPreference(
                            title = stringResource(R.string.appearance_glass_softness),
                            summary = "调节顶栏、输入栏、玻璃卡片与弹窗的磨砂雾化半径",
                            value = blurDraft.coerceIn(0f, 220f),
                            valueRange = 0f..220f,
                            onValueChange = { value ->
                                blurDraft = value
                                previewLive(DiyCategoryScene.COLOR_MATERIAL, "磨砂雾化半径 → ${value.roundToInt()}%") {
                                    it.copy(glassBlurMultiplier = value / 100f)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.COLOR_MATERIAL, "磨砂雾化半径 → ${blurDraft.roundToInt()}%") {
                                    it.copy(glassBlurMultiplier = blurDraft / 100f)
                                }
                            },
                            valueText = "${blurDraft.roundToInt()}%",
                            showKeyPoints = true,
                            keyPoints = listOf(50f, 100f, 160f),
                        )
                        SwitchPreference(
                            title = stringResource(R.string.appearance_glass_refraction),
                            summary = "在液态玻璃边缘呈现物理曲面透镜折射与微色散高光",
                            checked = appearance.glassRefractionEnabled,
                            onCheckedChange = { enabled ->
                                update(DiyCategoryScene.COLOR_MATERIAL, "曲面折射 → ${if (enabled) "开启" else "关闭"}") { current ->
                                    current.copy(glassRefractionEnabled = enabled)
                                }
                            },
                        )
                    }
                }
            }
        }

        // ═══════════════════════════════════════════════════════════════════════
        // 分类 1: 列表与图标 (1:1 对应上方「列表与图标」预览舞台)
        // ═══════════════════════════════════════════════════════════════════════
        if (selectedTab == 1) item(key = "tab1_icons") {
            val safeStyleOrdinal = appearance.iconStyle.ordinal.coerceIn(0, iconStyleLabels.lastIndex)
            DiyCollapsibleSection(
                title = "三套经典精雕双色图标 DIY",
                badge = "${iconStyleLabels[safeStyleOrdinal].substringBefore('（')} · ${iconSizeDraft.roundToInt()}dp · ${iconVibrancyDraft.roundToInt()}%",
                icon = Icons.Rounded.Apps,
                tone = NexoIconTone.SYSTEM,
                expanded = expandIconSection,
                onToggle = { expandIconSection = !expandIconSection },
            ) {
                OverlayDropdownPreference(
                    title = "图标经典配色与层次风格",
                    summary = iconStyleSummaries[safeStyleOrdinal],
                    items = iconStyleLabels,
                    selectedIndex = safeStyleOrdinal,
                    onSelectedIndexChange = { index ->
                        iconStyles.getOrNull(index)?.let { style ->
                            update(DiyCategoryScene.LIST_ICONS, "图标风格 → ${iconStyleLabels[index].substringBefore('（')}") { current ->
                                current.copy(iconStyle = style)
                            }
                        }
                    },
                )
                SliderPreference(
                    title = "图标视觉尺寸",
                    summary = "调节列表、记忆与自学习、定时任务及设置页图标大小（默认 23dp）",
                    value = iconSizeDraft.coerceIn(18f, 30f),
                    valueRange = 18f..30f,
                    onValueChange = { value ->
                        iconSizeDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "图标尺寸 → ${value.roundToInt()}dp") {
                            it.copy(iconSizeDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "图标尺寸 → ${iconSizeDraft.roundToInt()}dp") {
                            it.copy(iconSizeDp = iconSizeDraft)
                        }
                    },
                    valueText = "${iconSizeDraft.roundToInt()} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(20f, 23f, 26f),
                )
                SliderPreference(
                    title = "双色图标副层透明度对比",
                    summary = "调节图标后景副结构层浓度（越低主次反差越强，越高双层越饱满）",
                    value = iconSecAlphaDraft.coerceIn(18f, 85f),
                    valueRange = 18f..85f,
                    onValueChange = { value ->
                        iconSecAlphaDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "图标副层浓度 → ${value.roundToInt()}%") {
                            it.copy(iconSecondaryAlpha = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "图标副层浓度 → ${iconSecAlphaDraft.roundToInt()}%") {
                            it.copy(iconSecondaryAlpha = iconSecAlphaDraft / 100f)
                        }
                    },
                    valueText = "${iconSecAlphaDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(30f, 45f, 65f),
                )
                SliderPreference(
                    title = "图标色彩鲜艳度",
                    summary = "调节全软件精雕无框图标的色彩饱和度与明快张力（50%–250%）",
                    value = iconVibrancyDraft.coerceIn(50f, 250f),
                    valueRange = 50f..250f,
                    onValueChange = { value ->
                        iconVibrancyDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "图标鲜艳度 → ${value.roundToInt()}%") {
                            it.copy(iconVibrancy = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "图标鲜艳度 → ${iconVibrancyDraft.roundToInt()}%") {
                            it.copy(iconVibrancy = iconVibrancyDraft / 100f)
                        }
                    },
                    valueText = "${iconVibrancyDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(100f, 150f, 200f, 250f),
                )
            }
        }

        if (selectedTab == 1) item(key = "tab1_layout_dividers") {
            DiyCollapsibleSection(
                title = "列表卡片圆角、边距、行高与分割线 DIY",
                badge = "圆角 ${cornerDraft.roundToInt()}% · 边距 ${cardMarginDraft.roundToInt()}dp · 行高 ${rowPaddingDraft.roundToInt()}dp",
                icon = Icons.Rounded.Lock,
                tone = NexoIconTone.MODEL,
                expanded = expandLayoutSection,
                onToggle = { expandLayoutSection = !expandLayoutSection },
            ) {
                SliderPreference(
                    title = "全局卡片圆角曲率",
                    summary = "统一缩放设置卡片、列表分组与信息卡的圆角弧度（55% 硬朗 — 150% 圆润）",
                    value = cornerDraft.coerceIn(55f, 150f),
                    valueRange = 55f..150f,
                    onValueChange = { value ->
                        cornerDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "全局卡片圆角 → ${value.roundToInt()}%") {
                            it.copy(cornerRadiusScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "全局卡片圆角 → ${cornerDraft.roundToInt()}%") {
                            it.copy(cornerRadiusScale = cornerDraft / 100f)
                        }
                    },
                    valueText = "${cornerDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(75f, 100f, 125f),
                )
                SliderPreference(
                    title = "卡片左右页面外边距",
                    summary = "8dp 为宽幅饱满布局，16dp 为标准留白，24dp 为精致收窄布局",
                    value = cardMarginDraft.coerceIn(8f, 24f),
                    valueRange = 8f..24f,
                    onValueChange = { value ->
                        cardMarginDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "卡片左右外边距 → ${value.roundToInt()}dp") {
                            it.copy(cardHorizontalMarginDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "卡片左右外边距 → ${cardMarginDraft.roundToInt()}dp") {
                            it.copy(cardHorizontalMarginDp = cardMarginDraft)
                        }
                    },
                    valueText = "${cardMarginDraft.roundToInt()} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(12f, 16f, 20f),
                )
                SliderPreference(
                    title = "列表行上下内边距（行高密度）",
                    summary = "8dp 为高密度紧凑列表，13dp 为标准舒适行高，20dp 为舒展大行高",
                    value = rowPaddingDraft.coerceIn(8f, 20f),
                    valueRange = 8f..20f,
                    onValueChange = { value ->
                        rowPaddingDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "列表行高内边距 → ${value.roundToInt()}dp") {
                            it.copy(rowVerticalPaddingDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "列表行高内边距 → ${rowPaddingDraft.roundToInt()}dp") {
                            it.copy(rowVerticalPaddingDp = rowPaddingDraft)
                        }
                    },
                    valueText = "${rowPaddingDraft.roundToInt()} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(10f, 13f, 16f),
                )
                SliderPreference(
                    title = "分组与卡片垂直间距",
                    summary = "调节不同分组卡片之间的上下呼吸留白比例",
                    value = spacingDraft.coerceIn(60f, 160f),
                    valueRange = 60f..160f,
                    onValueChange = { value ->
                        spacingDraft = value
                        previewLive(DiyCategoryScene.LIST_ICONS, "卡片垂直间距 → ${value.roundToInt()}%") {
                            it.copy(cardSpacingScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.LIST_ICONS, "卡片垂直间距 → ${spacingDraft.roundToInt()}%") {
                            it.copy(cardSpacingScale = spacingDraft / 100f)
                        }
                    },
                    valueText = "${spacingDraft.roundToInt()}%",
                )
                OverlayDropdownPreference(
                    title = "列表分割线缩进模式",
                    items = dividerInsetLabels,
                    selectedIndex = appearance.dividerInsetMode.ordinal,
                    onSelectedIndexChange = { index ->
                        dividerInsets.getOrNull(index)?.let { mode ->
                            update(DiyCategoryScene.LIST_ICONS, "分割线模式 → ${dividerInsetLabels[index]}") { current ->
                                current.copy(dividerInsetMode = mode)
                            }
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.dividerInsetMode != AppearanceDividerInset.HIDDEN,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        SliderPreference(
                            title = "列表分割线粗细",
                            value = dividerThickDraft.coerceIn(0.3f, 1.5f),
                            valueRange = 0.3f..1.5f,
                            onValueChange = { value ->
                                dividerThickDraft = value
                                previewLive(DiyCategoryScene.LIST_ICONS, "分割线粗细 → ${String.format("%.1f", value)}dp") {
                                    it.copy(dividerThicknessDp = value)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.LIST_ICONS, "分割线粗细 → ${String.format("%.1f", dividerThickDraft)}dp") {
                                    it.copy(dividerThicknessDp = dividerThickDraft)
                                }
                            },
                            valueText = "${String.format("%.1f", dividerThickDraft)} dp",
                        )
                        SliderPreference(
                            title = "列表分割线浓度",
                            value = dividerAlphaDraft.coerceIn(0f, 180f),
                            valueRange = 0f..180f,
                            onValueChange = { value ->
                                dividerAlphaDraft = value
                                previewLive(DiyCategoryScene.LIST_ICONS, "分割线浓度 → ${value.roundToInt()}%") {
                                    it.copy(dividerAlphaScale = value / 100f)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.LIST_ICONS, "分割线浓度 → ${dividerAlphaDraft.roundToInt()}%") {
                                    it.copy(dividerAlphaScale = dividerAlphaDraft / 100f)
                                }
                            },
                            valueText = "${dividerAlphaDraft.roundToInt()}%",
                        )
                    }
                }
            }
        }

        // ═══════════════════════════════════════════════════════════════════════
        // 分类 2: 控件与弹窗 (1:1 对应上方「控件与弹窗」预览舞台)
        // ═══════════════════════════════════════════════════════════════════════
        if (selectedTab == 2) item(key = "tab2_controls") {
            DiyCollapsibleSection(
                title = "按钮、滑杆、开关与输入框微雕 DIY",
                badge = "滑杆 ${String.format("%.1f", sliderTrackDraft)}dp · 按钮圆角 ${btnCornerDraft.roundToInt()}%",
                icon = Icons.Rounded.Tune,
                tone = NexoIconTone.AUTOMATION,
                expanded = expandControlSection,
                onToggle = { expandControlSection = !expandControlSection },
            ) {
                SliderPreference(
                    title = "按钮圆角弧度比例",
                    summary = "40% 为微圆角硬朗方钮，100% 为标准圆角，160% 为全圆胶囊按钮",
                    value = btnCornerDraft.coerceIn(40f, 160f),
                    valueRange = 40f..160f,
                    onValueChange = { value ->
                        btnCornerDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "按钮圆角比例 → ${value.roundToInt()}%") {
                            it.copy(buttonCornerScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "按钮圆角比例 → ${btnCornerDraft.roundToInt()}%") {
                            it.copy(buttonCornerScale = btnCornerDraft / 100f)
                        }
                    },
                    valueText = "${btnCornerDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(60f, 100f, 140f),
                )
                SliderPreference(
                    title = "按钮高度与饱满度",
                    summary = "调节弹窗操作按钮与页面主次按钮的垂直高度比例",
                    value = btnHeightDraft.coerceIn(82f, 122f),
                    valueRange = 82f..122f,
                    onValueChange = { value ->
                        btnHeightDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "按钮高度比例 → ${value.roundToInt()}%") {
                            it.copy(buttonHeightScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "按钮高度比例 → ${btnHeightDraft.roundToInt()}%") {
                            it.copy(buttonHeightScale = btnHeightDraft / 100f)
                        }
                    },
                    valueText = "${btnHeightDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(90f, 100f, 112f),
                )
                SliderPreference(
                    title = "滑杆轨道粗细",
                    summary = "直接改变本页及全软件所有滑杆导轨高度（3dp 极细线 — 14dp 饱满轨）",
                    value = sliderTrackDraft.coerceIn(3f, 14f),
                    valueRange = 3f..14f,
                    onValueChange = { value ->
                        sliderTrackDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "滑杆轨道粗细 → ${String.format("%.1f", value)}dp") {
                            it.copy(sliderTrackHeightDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "滑杆轨道粗细 → ${String.format("%.1f", sliderTrackDraft)}dp") {
                            it.copy(sliderTrackHeightDp = sliderTrackDraft)
                        }
                    },
                    valueText = "${String.format("%.1f", sliderTrackDraft)} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(4f, 5.5f, 8f, 12f),
                )
                SliderPreference(
                    title = "滑杆圆球滑块大小",
                    summary = "调节滑杆拖动圆球（Thumb）直径（默认 20dp）",
                    value = sliderThumbDraft.coerceIn(14f, 26f),
                    valueRange = 14f..26f,
                    onValueChange = { value ->
                        sliderThumbDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "滑杆圆球大小 → ${value.roundToInt()}dp") {
                            it.copy(sliderThumbSizeDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "滑杆圆球大小 → ${sliderThumbDraft.roundToInt()}dp") {
                            it.copy(sliderThumbSizeDp = sliderThumbDraft)
                        }
                    },
                    valueText = "${sliderThumbDraft.roundToInt()} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(16f, 20f, 24f),
                )
                SliderPreference(
                    title = "开关 (Switch) 视觉比例",
                    summary = "调节开关控件的饱满度与缩放比例",
                    value = switchScaleDraft.coerceIn(82f, 118f),
                    valueRange = 82f..118f,
                    onValueChange = { value ->
                        switchScaleDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "开关缩放比例 → ${value.roundToInt()}%") {
                            it.copy(switchScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "开关缩放比例 → ${switchScaleDraft.roundToInt()}%") {
                            it.copy(switchScale = switchScaleDraft / 100f)
                        }
                    },
                    valueText = "${switchScaleDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(90f, 100f, 110f),
                )
                SliderPreference(
                    title = "输入框与搜索栏圆角比例",
                    summary = "调节文本输入框与内凹槽的圆角弧度",
                    value = inputCornerDraft.coerceIn(50f, 150f),
                    valueRange = 50f..150f,
                    onValueChange = { value ->
                        inputCornerDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "输入框圆角 → ${value.roundToInt()}%") {
                            it.copy(inputCornerScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "输入框圆角 → ${inputCornerDraft.roundToInt()}%") {
                            it.copy(inputCornerScale = inputCornerDraft / 100f)
                        }
                    },
                    valueText = "${inputCornerDraft.roundToInt()}%",
                )
                SliderPreference(
                    title = "输入框边框与聚焦高亮粗细",
                    summary = "调节输入槽内凹唇线及聚焦态高亮外框的清晰度",
                    value = inputBorderDraft.coerceIn(30f, 180f),
                    valueRange = 30f..180f,
                    onValueChange = { value ->
                        inputBorderDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "输入框边框粗细 → ${value.roundToInt()}%") {
                            it.copy(inputBorderScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "输入框边框粗细 → ${inputBorderDraft.roundToInt()}%") {
                            it.copy(inputBorderScale = inputBorderDraft / 100f)
                        }
                    },
                    valueText = "${inputBorderDraft.roundToInt()}%",
                )
            }
        }

        if (selectedTab == 2) item(key = "tab2_dialogs") {
            DiyCollapsibleSection(
                title = "悬浮弹窗、底部抽屉与下拉菜单 DIY",
                badge = "圆角 ${dialogCornerDraft.roundToInt()}dp · 遮罩压暗 ${dialogDimDraft.roundToInt()}%",
                icon = Icons.Rounded.Notifications,
                tone = NexoIconTone.MEMORY,
                expanded = expandDialogSection,
                onToggle = { expandDialogSection = !expandDialogSection },
            ) {
                SliderPreference(
                    title = "弹窗与底部抽屉圆角",
                    summary = "同步调节对话框、底部抽屉与下拉菜单的圆角曲率（见上方预览右侧弹窗）",
                    value = dialogCornerDraft.coerceIn(14f, 38f),
                    valueRange = 14f..38f,
                    onValueChange = { value ->
                        dialogCornerDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "弹窗圆角 → ${value.roundToInt()}dp") {
                            it.copy(dialogCornerRadiusDp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "弹窗圆角 → ${dialogCornerDraft.roundToInt()}dp") {
                            it.copy(dialogCornerRadiusDp = dialogCornerDraft)
                        }
                    },
                    valueText = "${dialogCornerDraft.roundToInt()} dp",
                    showKeyPoints = true,
                    keyPoints = listOf(18f, 26f, 34f),
                )
                SliderPreference(
                    title = "弹窗与菜单卡片透度/实度",
                    summary = "越低弹窗越通透，越高弹窗底色越扎实清晰",
                    value = dialogOpacityDraft.coerceIn(45f, 145f),
                    valueRange = 45f..145f,
                    onValueChange = { value ->
                        dialogOpacityDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "弹窗透度/实度 → ${value.roundToInt()}%") {
                            it.copy(dialogOpacityMultiplier = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "弹窗透度/实度 → ${dialogOpacityDraft.roundToInt()}%") {
                            it.copy(dialogOpacityMultiplier = dialogOpacityDraft / 100f)
                        }
                    },
                    valueText = "${dialogOpacityDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(65f, 100f, 130f),
                )
                SliderPreference(
                    title = "弹窗背后遮罩压暗浓度",
                    summary = "调节弹出对话框或抽屉时底层页面的变暗程度（8% 清透 — 75% 沉浸聚焦）",
                    value = dialogDimDraft.coerceIn(8f, 75f),
                    valueRange = 8f..75f,
                    onValueChange = { value ->
                        dialogDimDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "弹窗遮罩压暗 → ${value.roundToInt()}%") {
                            it.copy(dialogDimAmount = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "弹窗遮罩压暗 → ${dialogDimDraft.roundToInt()}%") {
                            it.copy(dialogDimAmount = dialogDimDraft / 100f)
                        }
                    },
                    valueText = "${dialogDimDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(18f, 34f, 55f),
                )
                SliderPreference(
                    title = "弹窗边缘高光切边强度",
                    summary = "调节弹窗与下拉菜单外围光学描边的锐利度",
                    value = dialogBorderDraft.coerceIn(0f, 180f),
                    valueRange = 0f..180f,
                    onValueChange = { value ->
                        dialogBorderDraft = value
                        previewLive(DiyCategoryScene.CONTROLS_POPUP, "弹窗切边强度 → ${value.roundToInt()}%") {
                            it.copy(dialogBorderIntensity = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.CONTROLS_POPUP, "弹窗切边强度 → ${dialogBorderDraft.roundToInt()}%") {
                            it.copy(dialogBorderIntensity = dialogBorderDraft / 100f)
                        }
                    },
                    valueText = "${dialogBorderDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(0f, 100f, 150f),
                )
            }
        }

        // ═══════════════════════════════════════════════════════════════════════
        // 分类 3: 字体与动效 (1:1 对应上方「字体与动效」预览舞台)
        // ═══════════════════════════════════════════════════════════════════════
        if (selectedTab == 3) item(key = "tab3_typography") {
            val safeFontOrdinal = appearance.fontFamily.ordinal.coerceIn(0, fontFamilyLabels.lastIndex)
            DiyCollapsibleSection(
                title = "六款标准方正黑体与全局六级字阶 DIY",
                badge = fontFamilyLabels[safeFontOrdinal].substringBefore('（'),
                icon = Icons.Rounded.TextFields,
                tone = NexoIconTone.MODEL,
                expanded = expandFontSection,
                onToggle = { expandFontSection = !expandFontSection },
                headerAction = {
                    NexoCompactAction(
                        text = "重置字阶",
                        icon = Icons.Rounded.RestartAlt,
                        onClick = {
                            update(DiyCategoryScene.FONT_MOTION, "已重置为系统标准黑体与字阶") { current ->
                                current.copy(
                                    fontFamily = AppearanceFontFamily.SYSTEM,
                                    fontWeightOffset = 0,
                                    globalLetterSpacingSp = 0f,
                                    globalLineHeightScale = 1f,
                                    titleScaleMultiplier = 1f,
                                )
                            }
                        },
                    )
                },
            ) {
                OverlayDropdownPreference(
                    title = stringResource(R.string.appearance_font_family),
                    summary = "精选 6 款字面端正、方方正正、笔画清晰利落的现代标准无衬线黑体与等宽体",
                    items = fontFamilyLabels,
                    selectedIndex = safeFontOrdinal,
                    onSelectedIndexChange = { index ->
                        fontFamilies.getOrNull(index)?.let { family ->
                            update(DiyCategoryScene.FONT_MOTION, "系统字体 → ${fontFamilyLabels[index].substringBefore('（')}") { current ->
                                current.copy(fontFamily = family)
                            }
                        }
                    },
                )
                SliderPreference(
                    title = "全局字体粗细无极偏移",
                    summary = "无极微调全软件标题与正文的笔画浓淡（-150 纤细 — 0 标准 — +250 浓重）",
                    value = fontWeightDraft.coerceIn(-150f, 250f),
                    valueRange = -150f..250f,
                    onValueChange = { value ->
                        fontWeightDraft = value
                        previewLive(DiyCategoryScene.FONT_MOTION, "字体粗细偏移 → ${if (value > 0) "+" else ""}${value.roundToInt()}") {
                            it.copy(fontWeightOffset = value.roundToInt())
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.FONT_MOTION, "字体粗细偏移 → ${if (fontWeightDraft > 0) "+" else ""}${fontWeightDraft.roundToInt()}") {
                            it.copy(fontWeightOffset = fontWeightDraft.roundToInt())
                        }
                    },
                    valueText = "${if (fontWeightDraft > 0) "+" else ""}${fontWeightDraft.roundToInt()}",
                    showKeyPoints = true,
                    keyPoints = listOf(-100f, 0f, 100f, 200f),
                )
                SliderPreference(
                    title = "全局字间距 (Letter Spacing)",
                    summary = "调节界面文字之间的横向疏密呼吸感",
                    value = letterSpacingDraft.coerceIn(-0.4f, 1.8f),
                    valueRange = -0.4f..1.8f,
                    onValueChange = { value ->
                        letterSpacingDraft = value
                        previewLive(DiyCategoryScene.FONT_MOTION, "全局字间距 → ${String.format("%.1f", value)}sp") {
                            it.copy(globalLetterSpacingSp = value)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.FONT_MOTION, "全局字间距 → ${String.format("%.1f", letterSpacingDraft)}sp") {
                            it.copy(globalLetterSpacingSp = letterSpacingDraft)
                        }
                    },
                    valueText = "${String.format("%.1f", letterSpacingDraft)} sp",
                    showKeyPoints = true,
                    keyPoints = listOf(0f, 0.5f, 1.0f),
                )
                SliderPreference(
                    title = "全局行高倍率",
                    summary = "统一缩放各级文本的上下行距比例（85% 紧凑 — 128% 舒展）",
                    value = lineHeightScaleDraft.coerceIn(85f, 128f),
                    valueRange = 85f..128f,
                    onValueChange = { value ->
                        lineHeightScaleDraft = value
                        previewLive(DiyCategoryScene.FONT_MOTION, "全局行高倍率 → ${value.roundToInt()}%") {
                            it.copy(globalLineHeightScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.FONT_MOTION, "全局行高倍率 → ${lineHeightScaleDraft.roundToInt()}%") {
                            it.copy(globalLineHeightScale = lineHeightScaleDraft / 100f)
                        }
                    },
                    valueText = "${lineHeightScaleDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(95f, 100f, 115f),
                )
                SliderPreference(
                    title = "大标题与正文字阶对比度",
                    summary = "调节页面主标题、分区标题相对于正文的醒目倍率",
                    value = titleScaleDraft.coerceIn(88f, 125f),
                    valueRange = 88f..125f,
                    onValueChange = { value ->
                        titleScaleDraft = value
                        previewLive(DiyCategoryScene.FONT_MOTION, "标题字阶对比度 → ${value.roundToInt()}%") {
                            it.copy(titleScaleMultiplier = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.FONT_MOTION, "标题字阶对比度 → ${titleScaleDraft.roundToInt()}%") {
                            it.copy(titleScaleMultiplier = titleScaleDraft / 100f)
                        }
                    },
                    valueText = "${titleScaleDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(95f, 100f, 112f),
                )
                SliderPreference(
                    title = stringResource(R.string.appearance_interface_scale),
                    summary = "点击右侧百分比可手动输入精确缩放值（80%–110%）",
                    value = scaleDraft.coerceIn(
                        MIN_INTERFACE_SCALE * 100f,
                        MAX_INTERFACE_SCALE * 100f,
                    ),
                    onValueChange = { scaleDraft = it },
                    valueRange = (MIN_INTERFACE_SCALE * 100f)..(MAX_INTERFACE_SCALE * 100f),
                    onValueChangeFinished = { commitScale(scaleDraft) },
                    valueText = "${scaleDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(80f, 90f, 100f, 110f),
                    magnetThreshold = 0.01f,
                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                    onClick = {
                        scaleInput = scaleDraft.roundToInt().toString()
                        showScaleDialog = true
                    },
                    holdDownState = showScaleDialog,
                )
                NexoSettingsArrowPreference(
                    title = stringResource(R.string.message_typography_title),
                    summary = "单独定制对话正文、思考、代码块圆角、行内代码、引用竖线、列表与表格细节",
                    startAction = {
                        NexoIconTile(Icons.Rounded.TextFields, tone = NexoIconTone.TOOL)
                    },
                    onClick = onOpenMessageTypography,
                )
                LanguagePreference(
                    startAction = {
                        NexoIconTile(Icons.Rounded.Language, tone = NexoIconTone.MODEL)
                    },
                )
            }
        }

        if (selectedTab == 3) item(key = "tab3_spring_physics") {
            DiyCollapsibleSection(
                title = "物理弹簧、果冻按压回弹与动画速度 DIY",
                badge = "回弹 ${bounceDraft.roundToInt()}% · 速度 ${animSpeedDraft.roundToInt()}%",
                icon = Icons.Rounded.Bolt,
                tone = NexoIconTone.AUTOMATION,
                expanded = expandSpringSection,
                onToggle = { expandSpringSection = !expandSpringSection },
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_press_feedback),
                    summary = "开启后按钮、卡片与列表行具备物理下沉与果冻回跃动效",
                    checked = appearance.pressFeedbackEnabled,
                    onCheckedChange = { enabled ->
                        update(DiyCategoryScene.FONT_MOTION, "按压果冻回弹 → ${if (enabled) "开启" else "关闭"}") {
                            it.copy(pressFeedbackEnabled = enabled)
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.pressFeedbackEnabled,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        SliderPreference(
                            title = "按压下沉与果冻形变幅度",
                            summary = "0% 为静止无形变，100% 为标准微键下沉，160% 为超 Q 弹果冻形变",
                            value = bounceDraft.coerceIn(0f, 160f),
                            valueRange = 0f..160f,
                            onValueChange = { value ->
                                bounceDraft = value
                                previewLive(DiyCategoryScene.FONT_MOTION, "果冻形变幅度 → ${value.roundToInt()}%") {
                                    it.copy(bounceIntensity = value / 100f)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.FONT_MOTION, "果冻形变幅度 → ${bounceDraft.roundToInt()}%") {
                                    it.copy(bounceIntensity = bounceDraft / 100f)
                                }
                            },
                            valueText = "${bounceDraft.roundToInt()}%",
                            showKeyPoints = true,
                            keyPoints = listOf(0f, 60f, 100f, 140f),
                        )
                        SliderPreference(
                            title = "弹簧阻尼比（果冻回跃弹性）",
                            summary = "越低松手后过冲回跃越活泼（28% 极 Q 弹），越高越沉稳利落（88% 无过冲）",
                            value = dampingDraft.coerceIn(28f, 88f),
                            valueRange = 28f..88f,
                            onValueChange = { value ->
                                dampingDraft = value
                                previewLive(DiyCategoryScene.FONT_MOTION, "弹簧阻尼比 → ${value.roundToInt()}%") {
                                    it.copy(springDamping = value / 100f)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.FONT_MOTION, "弹簧阻尼比 → ${dampingDraft.roundToInt()}%") {
                                    it.copy(springDamping = dampingDraft / 100f)
                                }
                            },
                            valueText = "${dampingDraft.roundToInt()}%",
                            showKeyPoints = true,
                            keyPoints = listOf(38f, 48f, 68f),
                        )
                        SliderPreference(
                            title = "弹簧刚度（回弹爆发速度）",
                            summary = "控制松手回弹的干脆度与响应速率（默认 450）",
                            value = stiffnessDraft.coerceIn(220f, 850f),
                            valueRange = 220f..850f,
                            onValueChange = { value ->
                                stiffnessDraft = value
                                previewLive(DiyCategoryScene.FONT_MOTION, "弹簧刚度 → ${value.roundToInt()}") {
                                    it.copy(springStiffness = value)
                                }
                            },
                            onValueChangeFinished = {
                                update(DiyCategoryScene.FONT_MOTION, "弹簧刚度 → ${stiffnessDraft.roundToInt()}") {
                                    it.copy(springStiffness = stiffnessDraft)
                                }
                            },
                            valueText = "${stiffnessDraft.roundToInt()}",
                            showKeyPoints = true,
                            keyPoints = listOf(320f, 450f, 650f),
                        )
                    }
                }
                SliderPreference(
                    title = "全局动效速度倍率",
                    summary = "50% 为舒缓慢放，100% 为标准节奏，150% 为极速凌厉响应",
                    value = animSpeedDraft.coerceIn(50f, 150f),
                    valueRange = 50f..150f,
                    onValueChange = { value ->
                        animSpeedDraft = value
                        previewLive(DiyCategoryScene.FONT_MOTION, "全局动效速度 → ${value.roundToInt()}%") {
                            it.copy(animationSpeedScale = value / 100f)
                        }
                    },
                    onValueChangeFinished = {
                        update(DiyCategoryScene.FONT_MOTION, "全局动效速度 → ${animSpeedDraft.roundToInt()}%") {
                            it.copy(animationSpeedScale = animSpeedDraft / 100f)
                        }
                    },
                    valueText = "${animSpeedDraft.roundToInt()}%",
                    showKeyPoints = true,
                    keyPoints = listOf(75f, 100f, 125f),
                )
            }
        }

        if (selectedTab == 3) item(key = "tab3_haptics") {
            DiyCollapsibleSection(
                title = "多级触觉振动 (Haptics) DIY",
                badge = hapticStrengthLabels[appearance.hapticStrength.ordinal].substringBefore('（'),
                icon = Icons.Rounded.Vibration,
                tone = NexoIconTone.SYSTEM,
                expanded = expandHapticSection,
                onToggle = { expandHapticSection = !expandHapticSection },
                headerAction = {
                    NexoCompactAction(
                        text = "试振一下",
                        icon = Icons.Rounded.Vibration,
                        onClick = {
                            performNexoHaptic(view, appearance.copy(pressFeedbackEnabled = true), NexoHapticEvent.TAP)
                        },
                    )
                },
            ) {
                OverlayDropdownPreference(
                    title = "全局触觉振感波形档位",
                    summary = "切换后立即触发一次当前档位的真实物理马达反馈",
                    items = hapticStrengthLabels,
                    selectedIndex = appearance.hapticStrength.ordinal,
                    onSelectedIndexChange = { index ->
                        hapticStrengths.getOrNull(index)?.let { strength ->
                            val next = appearance.copy(hapticStrength = strength)
                            performNexoHaptic(view, next.copy(pressFeedbackEnabled = true), NexoHapticEvent.TAP)
                            update(DiyCategoryScene.FONT_MOTION, "触觉振感 → ${hapticStrengthLabels[index].substringBefore('（')}") { current ->
                                current.copy(hapticStrength = strength)
                            }
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.hapticStrength != AppearanceHapticStrength.OFF,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        SwitchPreference(
                            title = "按钮与列表点按振感",
                            summary = "点击常规按钮、卡片与设置项时触发清脆微振",
                            checked = appearance.hapticOnTap,
                            onCheckedChange = { enabled ->
                                update(DiyCategoryScene.FONT_MOTION) { it.copy(hapticOnTap = enabled) }
                            },
                        )
                        SwitchPreference(
                            title = "开关切换段落振感",
                            summary = "拨动 Switch 开关时提供明确的状态切换反馈",
                            checked = appearance.hapticOnSwitch,
                            onCheckedChange = { enabled ->
                                update(DiyCategoryScene.FONT_MOTION) { it.copy(hapticOnSwitch = enabled) }
                            },
                        )
                        SwitchPreference(
                            title = "滑杆拖动齿轮刻度振感",
                            summary = "拖动滑杆跨越刻度区间时提供细腻的棘轮齿轮振感",
                            checked = appearance.hapticOnSliderStep,
                            onCheckedChange = { enabled ->
                                update(DiyCategoryScene.FONT_MOTION) { it.copy(hapticOnSliderStep = enabled) }
                            },
                        )
                        SwitchPreference(
                            title = "长按与浮层呼出振感",
                            summary = "长按控件、呼出菜单或录音时触发确认振感",
                            checked = appearance.hapticOnLongPress,
                            onCheckedChange = { enabled ->
                                update(DiyCategoryScene.FONT_MOTION) { it.copy(hapticOnLongPress = enabled) }
                            },
                        )
                    }
                }
            }
        }

        if (selectedTab == 3) item(key = "tab3_gestures") {
            DiyCollapsibleSection(
                title = stringResource(R.string.appearance_gesture_group),
                badge = "阈值 ${swipeDraft.roundToInt()}dp",
                icon = Icons.Rounded.VolumeUp,
                tone = NexoIconTone.TOOL,
                expanded = expandGestureSection,
                onToggle = { expandGestureSection = !expandGestureSection },
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_swipe_dismiss),
                    checked = appearance.swipeDismissEnabled,
                    onCheckedChange = { enabled -> update(DiyCategoryScene.FONT_MOTION) { it.copy(swipeDismissEnabled = enabled) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_predictive_back),
                    checked = appearance.predictiveBackEnabled,
                    onCheckedChange = { enabled -> update(DiyCategoryScene.FONT_MOTION) { it.copy(predictiveBackEnabled = enabled) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_mode_swipe),
                    checked = appearance.homeModeSwipeEnabled,
                    onCheckedChange = { enabled -> update(DiyCategoryScene.FONT_MOTION) { it.copy(homeModeSwipeEnabled = enabled) } },
                )
                SliderPreference(
                    title = stringResource(R.string.appearance_mode_swipe_distance),
                    enabled = appearance.homeModeSwipeEnabled,
                    value = swipeDraft,
                    valueRange = 32f..96f,
                    onValueChange = { swipeDraft = it },
                    onValueChangeFinished = { update(DiyCategoryScene.FONT_MOTION) { it.copy(homeModeSwipeThresholdDp = swipeDraft) } },
                    valueText = "${swipeDraft.roundToInt()} dp",
                )
            }
        }
    }

    val parsedScale = scaleInput.toIntOrNull()
    WindowDialog(
        show = showScaleDialog,
        title = stringResource(R.string.appearance_interface_scale_dialog_title),
        summary = stringResource(R.string.appearance_interface_scale_dialog_summary),
        onDismissRequest = { showScaleDialog = false },
    ) {
        Column {
            TextField(
                value = scaleInput,
                onValueChange = { value -> scaleInput = value.filter(Char::isDigit).take(3) },
                label = stringResource(R.string.appearance_interface_scale_input_label),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
            )
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_confirm),
                confirmEnabled = parsedScale != null && parsedScale in 80..110,
                onCancel = { showScaleDialog = false },
                onConfirm = {
                    parsedScale?.let { commitScale(it.toFloat()) }
                    showScaleDialog = false
                },
            )
        }
    }
}

@Composable
private fun DiyCollapsibleSection(
    title: String,
    badge: String,
    icon: ImageVector,
    tone: NexoIconTone,
    expanded: Boolean,
    onToggle: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val appearance = LocalAppearanceSettings.current
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val hMargin = appearance.cardHorizontalMarginDp.coerceIn(8f, 24f).dp
    val bMargin = (10f * appearance.cardSpacingScale.coerceIn(0.6f, 1.6f)).dp

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = hMargin)
            .padding(bottom = bMargin),
        insideMargin = PaddingValues(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NexoIconTile(icon = icon, tone = tone)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.main.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = badge,
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            headerAction?.invoke()
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = if (dark) 0.08f else 0.05f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起 $title" else "展开 $title",
                    modifier = Modifier.size(17.dp),
                    tint = colors.onSurfaceVariantActions,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(0.5.dp)
                        .background(colors.dividerLine.copy(alpha = 0.45f)),
                )
                content()
            }
        }
    }
}

/**
 * 顶部常驻「1:1 分类严格对应」实时预览舞台：
 * - 上方 4 个场景与下方 4 个大分类 Tab 完全同名同序（色彩与材质 | 列表与图标 | 控件与弹窗 | 字体与动效）；
 * - 实时显示最近一次调节的参数反馈胶囊，确保每一项改动都一目了然。
 */
@Composable
private fun AppearanceLivePreviewStage(
    appearance: AppearanceSettings,
    scene: DiyCategoryScene,
    lastAdjustedHint: String,
    onSelectScene: (DiyCategoryScene) -> Unit,
    compact: Boolean,
    onToggleCompact: () -> Unit,
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val dark = colors.background.luminance() < 0.5f
    val accent = colors.primary
    val secondary = colors.secondary
    val stageRadius = 20.dp.scaledNexoCorner(tokens.cornerRadiusScale)
    val stageShape = remember(stageRadius) { smoothShape(stageRadius) }
    val atmScale = appearance.atmosphereIntensity.coerceIn(0f, 1.8f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(stageShape)
            .nexoPageAtmosphere()
            .drawBehind {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                // 背景参照双色光斑（随 atmosphereIntensity 与主/次色实时变化，让卡片透度变化清晰可见）
                val glow1Alpha = ((if (dark) 0.44f else 0.32f) * atmScale.coerceAtLeast(0.25f)).coerceIn(0f, 0.72f)
                val glow2Alpha = ((if (dark) 0.38f else 0.28f) * atmScale.coerceAtLeast(0.25f)).coerceIn(0f, 0.65f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = glow1Alpha), Color.Transparent),
                        center = Offset(w * 0.22f, h * 0.56f),
                        radius = w * 0.40f,
                    ),
                    radius = w * 0.40f,
                    center = Offset(w * 0.22f, h * 0.56f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = glow2Alpha), Color.Transparent),
                        center = Offset(w * 0.78f, h * 0.36f),
                        radius = w * 0.34f,
                    ),
                    radius = w * 0.34f,
                    center = Offset(w * 0.78f, h * 0.36f),
                )
            }
            .border(
                width = 0.7.dp,
                color = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.09f),
                shape = stageShape,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // 顶栏：实时状态反馈条 + 重置 & 折叠按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent.copy(alpha = if (dark) 0.22f else 0.13f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "实时预览 · ${scene.label}",
                        style = MiuixTheme.textStyles.footnote2.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = accent,
                        maxLines = 1,
                    )
                }
                Text(
                    text = lastAdjustedHint,
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                NexoCompactAction(text = "重置", onClick = onResetAll)
                NexoCompactAction(
                    text = "",
                    icon = if (compact) Icons.Rounded.UnfoldMore else Icons.Rounded.UnfoldLess,
                    onClick = onToggleCompact,
                    modifier = Modifier.semantics {
                        contentDescription = if (compact) "展开主题预览" else "收起主题预览"
                    },
                )
            }

            // 4 大 1:1 联动微缩预览场景主体
            Crossfade(targetState = scene, label = "diy-preview-scene") { currentScene ->
                when (currentScene) {
                    DiyCategoryScene.COLOR_MATERIAL -> PreviewSceneColorMaterial(appearance, compact, onSelectScene)
                    DiyCategoryScene.LIST_ICONS -> PreviewSceneListIcons(appearance, compact)
                    DiyCategoryScene.CONTROLS_POPUP -> PreviewSceneControlsPopup(appearance, compact)
                    DiyCategoryScene.FONT_MOTION -> PreviewSceneFontMotion(appearance, compact)
                }
            }
        }
    }
}

/** 预览场景 0（对应 Tab 0「色彩与材质」）：画布冷暖底色、主辅色胶囊、卡片透度、高光切边与立体阴影实时对比。 */
@Composable
private fun PreviewSceneColorMaterial(
    appearance: AppearanceSettings,
    compact: Boolean,
    @Suppress("UNUSED_PARAMETER") onSelectScene: (DiyCategoryScene) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1.15f)
                .nexoGlassSurface(
                    cornerRadius = 16.dp,
                    elevated = true,
                    shadowElevation = 4.dp,
                )
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NexoIconTile(icon = Icons.Rounded.Palette, tone = NexoIconTone.MODEL, accentColor = colors.primary)
                Column {
                    Text(
                        text = if (appearance.skin.isGlass) "清透玻璃材质卡片" else "经典微雕平面卡片",
                        style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "透度 ${(appearance.glassOpacityMultiplier * 100).roundToInt()}% · 切边 ${(appearance.glassBorderIntensity * 100).roundToInt()}%",
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
            if (!compact) {
                Text(
                    text = "卡片背后透出主辅双色流光 (${(appearance.atmosphereIntensity * 100).roundToInt()}%) 与悬浮投影 (${(appearance.shadowIntensity * 100).roundToInt()}%)",
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!compact) {
            Column(
                modifier = Modifier
                    .weight(0.85f)
                    .nexoGlassSurface(
                        cornerRadius = 16.dp,
                        elevated = false,
                        selected = true,
                        shadowElevation = 2.dp,
                    )
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(colors.primary)
                            .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    )
                    Text(
                        text = "主强调色",
                        style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(colors.secondary)
                            .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    )
                    Text(
                        text = "次级色 (${appearance.secondaryHueShift.roundToInt()}°)",
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 预览场景 1（对应 Tab 1「列表与图标」）：3 套经典精雕双色图标、列表行高密度、卡片圆角边距与分割线实时预览。 */
@Composable
private fun PreviewSceneListIcons(
    appearance: AppearanceSettings,
    compact: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    var previewSwitch by remember { mutableStateOf(true) }
    val vPad = (appearance.rowVerticalPaddingDp.coerceIn(8f, 20f) * 0.72f).dp
    val sideInset = ((appearance.cardHorizontalMarginDp.coerceIn(8f, 24f) - 8f) * 0.8f).dp
    val dividerScale = appearance.dividerAlphaScale.coerceIn(0f, 1.8f)
    val dividerThick = appearance.dividerThicknessDp.coerceIn(0.3f, 1.5f).dp
    val dividerColor = (if (dark) Color.White else Color.Black).copy(alpha = (0.09f * dividerScale).coerceIn(0f, 0.42f))

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = sideInset),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = vPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NexoIconTile(icon = Icons.Rounded.Palette, tone = NexoIconTone.DATA)
                NexoIconTile(icon = Icons.Rounded.Lock, tone = NexoIconTone.MODEL)
                Text(
                    text = "经典精雕双色图标",
                    modifier = Modifier.weight(1f),
                    style = MiuixTheme.textStyles.main,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${appearance.iconSizeDp.roundToInt()}dp · ${(appearance.iconVibrancy * 100).roundToInt()}%",
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.primary,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = colors.onSurfaceVariantActions.copy(alpha = 0.6f),
                )
            }
            if (!compact) {
                if (appearance.dividerInsetMode != AppearanceDividerInset.HIDDEN && dividerColor.alpha > 0.004f) {
                    val startPad = if (appearance.dividerInsetMode == AppearanceDividerInset.FULL_BLEED) 12.dp else 48.dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad, end = 12.dp)
                            .height(dividerThick)
                            .background(dividerColor),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NexoIconTile(icon = Icons.Rounded.AutoAwesome, tone = NexoIconTone.MEMORY)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "列表行高 ${appearance.rowVerticalPaddingDp.roundToInt()}dp · 圆角 ${(appearance.cornerRadiusScale * 100).roundToInt()}%",
                            style = MiuixTheme.textStyles.main,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = "副层 ${(appearance.iconSecondaryAlpha * 100).roundToInt()}% · 边距 ${appearance.cardHorizontalMarginDp.roundToInt()}dp",
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                    Switch(
                        checked = previewSwitch,
                        onCheckedChange = { previewSwitch = it },
                        colors = nexoGlassSwitchColors(),
                        modifier = Modifier.scale(appearance.switchScale.coerceIn(0.82f, 1.18f) * 0.9f),
                    )
                }
            }
        }
    }
}

/** 预览场景 2（对应 Tab 2「控件与弹窗」）：左侧展示按钮/滑杆/开关/输入框，右侧展示带遮罩压暗的微缩悬浮弹窗。 */
@Composable
private fun PreviewSceneControlsPopup(
    appearance: AppearanceSettings,
    compact: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    var sampleChecked by remember { mutableStateOf(true) }
    val primary = colors.primary
    val primaryTop = remember(primary) { lerp(primary, Color.White, 0.18f) }

    val dimAlpha = appearance.dialogDimAmount.coerceIn(0.08f, 0.75f)
    val dialogRadius = (appearance.dialogCornerRadiusDp.coerceIn(14f, 38f) * 0.62f).dp
    val dialogShape = remember(dialogRadius) { smoothShape(dialogRadius) }
    val dialogOp = appearance.dialogOpacityMultiplier.coerceIn(0.45f, 1.45f)
    val dialogBorderMul = appearance.dialogBorderIntensity.coerceIn(0f, 1.8f)
    val cardFill = if (dark) {
        Color(0xFF1A1E2B).copy(alpha = (0.78f * dialogOp).coerceIn(0.32f, 0.98f))
    } else {
        Color.White.copy(alpha = (0.86f * dialogOp).coerceIn(0.36f, 0.99f))
    }
    val rimColor = if (dark) {
        Color.White.copy(alpha = (0.22f * dialogBorderMul).coerceIn(0f, 0.75f))
    } else {
        Color(0xFF0F172A).copy(alpha = (0.12f * dialogBorderMul).coerceIn(0f, 0.50f))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左半区：按钮 + 滑杆 + 开关 + 输入框
        Column(
            modifier = Modifier.weight(1.1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NexoTextButton(
                    text = "主按钮",
                    onClick = {},
                    cornerRadius = 14.dp,
                    minHeight = 34.dp,
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = sampleChecked,
                    onCheckedChange = { sampleChecked = it },
                    colors = nexoGlassSwitchColors(),
                    modifier = Modifier.scale(appearance.switchScale.coerceIn(0.82f, 1.18f) * 0.88f),
                )
            }
            if (!compact) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexoControlSurface(cornerRadius = 11.dp, elevated = true)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    val trackH = appearance.sliderTrackHeightDp.coerceIn(3f, 14f).dp
                    val thumbD = appearance.sliderThumbSizeDp.coerceIn(14f, 26f).dp
                    Canvas(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                        val tH = trackH.toPx().coerceAtMost(size.height * 0.75f)
                        val tR = (thumbD.toPx() * 0.44f).coerceAtLeast(tH * 0.55f)
                        val cy = size.height * 0.5f
                        val startX = tR
                        val endX = (size.width - tR).coerceAtLeast(startX + 1f)
                        val midX = startX + (endX - startX) * 0.62f
                        drawRoundRect(
                            color = if (dark) Color.White.copy(alpha = 0.16f) else Color(0xFF64748B).copy(alpha = 0.18f),
                            topLeft = Offset(startX, cy - tH * 0.5f),
                            size = Size(endX - startX, tH),
                            cornerRadius = CornerRadius(tH * 0.5f),
                        )
                        drawRoundRect(
                            brush = Brush.horizontalGradient(listOf(primaryTop, primary)),
                            topLeft = Offset(startX, cy - tH * 0.5f),
                            size = Size(midX - startX, tH),
                            cornerRadius = CornerRadius(tH * 0.5f),
                        )
                        drawCircle(color = Color.White, radius = tR, center = Offset(midX, cy))
                        drawCircle(color = primary, radius = tR, center = Offset(midX, cy), style = Stroke(width = 1.4.dp.toPx()))
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexoFieldSurface(cornerRadius = 11.dp, focused = true)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "输入框边框 ${(appearance.inputBorderScale * 100).roundToInt()}%",
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }

        // 右半区：带遮罩压暗的微缩悬浮弹窗
        Box(
            modifier = Modifier
                .weight(0.95f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = dimAlpha))
                .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dialogShape)
                    .background(cardFill, dialogShape)
                    .then(
                        if (dialogBorderMul > 0.02f) {
                            Modifier.border(
                                width = (0.75f * dialogBorderMul.coerceIn(0.4f, 1.8f)).dp,
                                color = rimColor,
                                shape = dialogShape,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "弹窗 ${appearance.dialogCornerRadiusDp.roundToInt()}dp",
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                )
                if (!compact) {
                    Text(
                        text = "压暗 ${(dimAlpha * 100).roundToInt()}% · 透度 ${(dialogOp * 100).roundToInt()}%",
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.5.sp),
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val btnShape = RoundedCornerShape((7f * appearance.buttonCornerScale).coerceIn(3f, 14f).dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(btnShape)
                            .background(colors.onSurface.copy(alpha = 0.08f))
                            .padding(vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("取消", style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.5.sp), color = colors.onSurface)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(btnShape)
                            .background(colors.primary)
                            .padding(vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("确认", style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), color = Color.White)
                    }
                }
            }
        }
    }
}

/** 预览场景 3（对应 Tab 3「字体与动效」）：6 款标准方正黑体、字重字距行高对比 + 点按 Q 弹果冻与振感实时测试按钮。 */
@Composable
private fun PreviewSceneFontMotion(
    appearance: AppearanceSettings,
    compact: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val view = LocalView.current
    val testInteraction = remember { MutableInteractionSource() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "标准方正黑体与六级字阶",
                    style = MiuixTheme.textStyles.title2,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .nexoPressScale(testInteraction, enabled = true, pressedScale = 0.88f, label = "preview-bounce-test")
                        .nexoControlSurface(
                            cornerRadius = 12.dp,
                            accent = colors.primary,
                            elevated = true,
                            selected = true,
                        )
                        .clickable(
                            interactionSource = testInteraction,
                            indication = null,
                            onClick = {
                                performNexoHaptic(view, appearance.copy(pressFeedbackEnabled = true), NexoHapticEvent.TAP)
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "点我测 Q 弹与振感",
                        style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primary,
                    )
                }
            }
            if (!compact) {
                Text(
                    text = "天地玄黄，宇宙洪荒。标标准准、方方正正的现代屏显黑体 ABCD 0123456789。",
                    style = MiuixTheme.textStyles.body1,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "字重 ${if (appearance.fontWeightOffset > 0) "+" else ""}${appearance.fontWeightOffset} · 字距 ${String.format("%.1f", appearance.globalLetterSpacingSp)}sp · 行高 ${(appearance.globalLineHeightScale * 100).roundToInt()}% · 回弹 ${(appearance.bounceIntensity * 100).roundToInt()}%",
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
