package io.github.mangi.nexo.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceDividerInset
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorOsSettingsVisualsTest {

    @Test
    fun iconTonesMatchRestrainedColorOsFourColorPalettePlusCrimsonRisk() {
        assertEquals(Color(0xFF2E6BFF), NexoIconTone.MODEL.accent)
        assertEquals(Color(0xFF5388FF), NexoIconTone.MODEL.darkAccent)
        assertEquals(Color(0xFF4CC43B), NexoIconTone.SYSTEM.accent)
        assertEquals(Color(0xFF62D450), NexoIconTone.SYSTEM.darkAccent)
        assertEquals(Color(0xFFF2763B), NexoIconTone.MEMORY.accent)
        assertEquals(Color(0xFFFF8D57), NexoIconTone.MEMORY.darkAccent)
        assertEquals(Color(0xFFF0B429), NexoIconTone.AUTOMATION.accent)
        assertEquals(Color(0xFFF7C64A), NexoIconTone.AUTOMATION.darkAccent)
        assertEquals(Color(0xFF2E6BFF), NexoIconTone.TOOL.accent)
        assertEquals(Color(0xFFF2763B), NexoIconTone.DATA.accent)
        assertEquals(Color(0xFFE52B50), NexoIconTone.RISK.accent)
        assertEquals(Color(0xFFFF5272), NexoIconTone.RISK.darkAccent)
    }

    @Test
    fun colorOsIconTintCalibratesLightDarkAndNeutralizesDefaultVibrancyOverdrive() {
        assertEquals(ColorOsIconPalette.CobaltBlueLight, resolveColorOsIconTint(Color(0xFF2E6BFF), isDark = false))
        assertEquals(ColorOsIconPalette.CobaltBlueDark, resolveColorOsIconTint(Color(0xFF2E6BFF), isDark = true))
        assertEquals(ColorOsIconPalette.LeafGreenDark, resolveColorOsIconTint(Color(0xFF4CC43B), isDark = true))
        assertEquals(ColorOsIconPalette.WarmCoralDark, resolveColorOsIconTint(Color(0xFFF2763B), isDark = true))
        assertEquals(ColorOsIconPalette.SoftAmberDark, resolveColorOsIconTint(Color(0xFFF0B429), isDark = true))
        assertEquals(ColorOsIconPalette.CrimsonDark, resolveColorOsIconTint(Color(0xFFE52B50), isDark = true))

        // Legacy neon cyan/pink/green are tamed into restrained ColorOS tones.
        assertEquals(ColorOsIconPalette.CobaltBlueLight, resolveColorOsIconTint(Color(0xFF00B4D8), isDark = false))
        assertEquals(ColorOsIconPalette.LeafGreenLight, resolveColorOsIconTint(Color(0xFF00C853), isDark = false))
        assertEquals(ColorOsIconPalette.CrimsonLight, resolveColorOsIconTint(Color(0xFFFF2D78), isDark = false))

        // Default persisted vibrancy (1.35f) must produce pure neutral ColorOS tone with zero neon overdrive.
        val defaultSpec = resolveColorOsIconPaintSpec(
            accent = ColorOsIconPalette.CobaltBlueLight,
            isDark = false,
            enabled = true,
            style = AppearanceIconStyle.DUOTONE,
            vibrancy = 1.35f,
            secondaryAlpha = 0.45f,
        )
        assertEquals(ColorOsIconPalette.CobaltBlueLight, defaultSpec.baseColor)
        assertEquals(ColorOsIconPalette.CobaltBlueLight, defaultSpec.bottomColor)
        assertEquals(0f, defaultSpec.badgeFillAlpha, 0.0001f)
        assertFalse(defaultSpec.diagonalGradient)

        val crystalSpec = resolveColorOsIconPaintSpec(
            accent = ColorOsIconPalette.WarmCoralLight,
            isDark = false,
            enabled = true,
            style = AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF,
            vibrancy = 1.35f,
            secondaryAlpha = 0.45f,
        )
        assertTrue(crystalSpec.badgeFillAlpha in 0.08f..0.22f)
    }

    @Test
    fun arrowPreferencePromotesShortSingleLineSummaryToTrailingValueInSettings() {
        val promoted = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "Ubuntu",
            trailingValue = null,
            hasEndActions = false,
        )
        assertNull(promoted.belowSummary)
        assertEquals("Ubuntu", promoted.inlineTrailingValue)

        val versionPromoted = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "v0.9.0-debug",
            trailingValue = null,
            hasEndActions = false,
        )
        assertNull(versionPromoted.belowSummary)
        assertEquals("v0.9.0-debug", versionPromoted.inlineTrailingValue)

        // Long summary (> 16 chars) or multiline stays below title.
        val longSummary = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "这是一段超过十六个字符的详细说明副标题文案",
            trailingValue = null,
            hasEndActions = false,
        )
        assertEquals("这是一段超过十六个字符的详细说明副标题文案", longSummary.belowSummary)
        assertNull(longSummary.inlineTrailingValue)

        val multiline = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "第一行\n第二行",
            trailingValue = null,
            hasEndActions = false,
        )
        assertEquals("第一行\n第二行", multiline.belowSummary)
        assertNull(multiline.inlineTrailingValue)

        // Rows with custom endActions (e.g. status pill) keep summary below to avoid crowding.
        val withPill = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "智能审批",
            trailingValue = null,
            hasEndActions = true,
        )
        assertEquals("智能审批", withPill.belowSummary)
        assertNull(withPill.inlineTrailingValue)

        // Explicit trailingValue renders inline while preserving below summary.
        val explicit = resolveArrowPreferenceTextSlots(
            inSettings = true,
            summary = "详细描述",
            trailingValue = "已开启",
            hasEndActions = false,
        )
        assertEquals("详细描述", explicit.belowSummary)
        assertEquals("已开启", explicit.inlineTrailingValue)

        // Outside Settings mode, short summaries remain below title.
        val nonSettings = resolveArrowPreferenceTextSlots(
            inSettings = false,
            summary = "Ubuntu",
            trailingValue = null,
            hasEndActions = false,
        )
        assertEquals("Ubuntu", nonSettings.belowSummary)
        assertNull(nonSettings.inlineTrailingValue)
    }

    @Test
    fun settingsDividerStartInsetAlignsWithRowTextOrTextOnlyEdges() {
        assertEquals(
            56.dp,
            resolveSettingsDividerStartInset(
                insetMode = AppearanceDividerInset.ALIGN_TEXT,
                hasIcon = true,
                iconSizeDp = 23f,
            ),
        )
        assertEquals(
            16.dp,
            resolveSettingsDividerStartInset(
                insetMode = AppearanceDividerInset.ALIGN_TEXT,
                hasIcon = false,
                iconSizeDp = 23f,
            ),
        )
        assertEquals(
            16.dp,
            resolveSettingsDividerStartInset(
                insetMode = AppearanceDividerInset.FULL_BLEED,
                hasIcon = true,
                iconSizeDp = 23f,
            ),
        )
    }
}
