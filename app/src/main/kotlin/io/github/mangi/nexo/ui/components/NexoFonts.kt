package io.github.mangi.nexo.ui.components

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.mangi.nexo.R

/**
 * 随包的等宽字体。部分系统会把 [FontFamily.Monospace] 替换成比例字体，终端列宽与对齐随之失效；
 * 终端界面统一使用这份字体，CJK 等缺失字形由系统字体回退，网格对齐由按单元格绘制保证。
 * 采用无连字版本，避免 `->`、`!=` 在命令与代码里被合成单个字形。
 */
internal val NexoMonospace = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

/**
 * 官方原版未修改 OPPO Sans 4.0（可变字重，OPPO 官方授权全球免费商用，版权声明见 assets/licenses/OPPO_SANS_4_0_LICENSE.txt）。
 * 笔画舒展清晰、屏显阅读极佳，作为 Nexo 默认推荐字体。
 */
@OptIn(ExperimentalTextApi::class)
internal val NexoOppoSans = FontFamily(
    Font(
        resId = R.font.oppo_sans_4,
        weight = FontWeight.Light,
        variationSettings = FontVariation.Settings(FontVariation.weight(300)),
    ),
    Font(
        resId = R.font.oppo_sans_4,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.oppo_sans_4,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.oppo_sans_4,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.oppo_sans_4,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

/**
 * 官方原版未修改 HarmonyOS Sans SC（华为官方授权全球免费商用，版权声明见 assets/licenses/HARMONYOS_SANS_LICENSE_NOTICE.txt）。
 * 几何克制、结构通透，大屏与长文均耐看。
 */
internal val NexoHarmonySansSc = FontFamily(
    Font(R.font.harmonyos_sans_sc_regular, FontWeight.Light),
    Font(R.font.harmonyos_sans_sc_regular, FontWeight.Normal),
    Font(R.font.harmonyos_sans_sc_medium, FontWeight.Medium),
    Font(R.font.harmonyos_sans_sc_medium, FontWeight.SemiBold),
    Font(R.font.harmonyos_sans_sc_medium, FontWeight.Bold),
)

/** 兼容旧版几何黑体预设：直接指向正版 HarmonyOS Sans SC。 */
internal val NexoGeometricSans: FontFamily = NexoHarmonySansSc

/** 兼容旧版清朗屏显黑体预设：直接指向正版 OPPO Sans 4.0。 */
internal val NexoCleanSquareSans: FontFamily = NexoOppoSans

/** 思源黑体（Noto Sans SC）：主流应用标准现代方正黑体。 */
internal val NexoNotoSansSc = FontFamily(
    Font(R.font.noto_sans_sc, FontWeight.Normal),
    Font(R.font.noto_sans_sc, FontWeight.Medium),
    Font(R.font.noto_sans_sc, FontWeight.SemiBold),
    Font(R.font.noto_sans_sc, FontWeight.Bold),
)

/** 标准现代等线黑体（DengXian）：横竖匀称、端正利落的现代黑体。 */
internal val NexoDengXianSc = FontFamily(
    Font(R.font.dengxian_sc, FontWeight.Normal),
    Font(R.font.dengxian_sc, FontWeight.Medium),
    Font(R.font.dengxian_sc, FontWeight.SemiBold),
    Font(R.font.dengxian_sc, FontWeight.Bold),
)


