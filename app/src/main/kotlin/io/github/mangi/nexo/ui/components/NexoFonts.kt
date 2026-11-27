package io.github.mangi.nexo.ui.components

import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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

/** 现代几何标准黑体（Manrope 几何方正西文 + 系统标准黑体回退）。 */
internal val NexoGeometricSans = FontFamily(
    Font(R.font.manrope_variable, FontWeight.Normal),
    Font(R.font.manrope_variable, FontWeight.Medium),
    Font(R.font.manrope_variable, FontWeight.SemiBold),
    Font(R.font.manrope_variable, FontWeight.Bold),
)

/** 清朗屏显方正黑体（优先匹配系统内置 sans-serif-medium / OPPO Sans / MiSans / HarmonyOS Sans 标准黑体族）。 */
internal val NexoCleanSquareSans = FontFamily(
    Font(DeviceFontFamilyName("sans-serif"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.Medium),
    Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.SemiBold),
    Font(DeviceFontFamilyName("sans-serif"), FontWeight.Bold),
)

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

