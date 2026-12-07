package io.github.mangi.nexo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NexoDuotoneIconsClassificationTest {

    @Test
    fun pascalCaseAndSnakeCaseMaterialIconNamesNormalizeConsistently() {
        assertEquals(DuotoneArchetype.CHIP_MODEL, classifyIconArchetype("Rounded.SmartToy"))
        assertEquals(DuotoneArchetype.CHIP_MODEL, classifyIconArchetype("smart_toy"))
        assertEquals(DuotoneArchetype.SPEAKER_SOUND, classifyIconArchetype("Rounded.GraphicEq"))
        assertEquals(DuotoneArchetype.SPEAKER_SOUND, classifyIconArchetype("graphic_eq"))
        assertEquals(DuotoneArchetype.PERSON_WELLBEING, classifyIconArchetype("Rounded.AccountCircle"))
        assertEquals(DuotoneArchetype.TERMINAL_CODE, classifyIconArchetype("Rounded.DataObject"))
        assertEquals(DuotoneArchetype.PALETTE_THEME, classifyIconArchetype("Rounded.FormatPaint"))
        assertEquals(DuotoneArchetype.PERSON_WELLBEING, classifyIconArchetype("Rounded.SelfImprovement"))
    }

    @Test
    fun metricsDashboardAndCapabilityInventoryNeverCollide() {
        val metricsIcon = classifyIconArchetype("Rounded.Dashboard")
        val barChartIcon = classifyIconArchetype("Rounded.BarChart")
        val analyticsIcon = classifyIconArchetype("Rounded.Analytics")
        val dataUsageIcon = classifyIconArchetype("Rounded.DataUsage")
        val capabilityIcon = classifyIconArchetype("Rounded.Inventory2")
        val extensionIcon = classifyIconArchetype("Rounded.Extension")

        assertEquals(DuotoneArchetype.BAR_CHART_METRICS, metricsIcon)
        assertEquals(DuotoneArchetype.BAR_CHART_METRICS, barChartIcon)
        assertEquals(DuotoneArchetype.BAR_CHART_METRICS, analyticsIcon)
        assertEquals(DuotoneArchetype.BAR_CHART_METRICS, dataUsageIcon)
        assertEquals(DuotoneArchetype.GRID_APPS, capabilityIcon)
        assertEquals(DuotoneArchetype.GRID_APPS, extensionIcon)
        assertNotEquals(metricsIcon, capabilityIcon)
    }

    @Test
    fun commonSettingsAndSystemIconsMapToDistinctSemanticArchetypes() {
        val expected = mapOf(
            "Rounded.Info" to DuotoneArchetype.INFO_CIRCLE,
            "Rounded.CheckCircle" to DuotoneArchetype.CHECK_BADGE,
            "Rounded.Cached" to DuotoneArchetype.ARROWS_TRANSFER,
            "Rounded.Sync" to DuotoneArchetype.ARROWS_TRANSFER,
            "Rounded.RestartAlt" to DuotoneArchetype.ARROWS_TRANSFER,
            "Rounded.SystemUpdate" to DuotoneArchetype.SYSTEM_UPDATE,
            "Rounded.BugReport" to DuotoneArchetype.BUG_DIAGNOSTICS,
            "Rounded.Favorite" to DuotoneArchetype.HEART_FAVORITE,
            "Rounded.PowerSettingsNew" to DuotoneArchetype.POWER_CONTROL,
            "Rounded.SupportAgent" to DuotoneArchetype.HEADSET_ASSISTANT,
            "Rounded.AccessibilityNew" to DuotoneArchetype.PERSON_WELLBEING,
            "Rounded.TextFields" to DuotoneArchetype.TEXT_TYPOGRAPHY,
            "Rounded.EditNote" to DuotoneArchetype.TEXT_TYPOGRAPHY,
            "Rounded.Image" to DuotoneArchetype.IMAGE_MEDIA,
            "Rounded.AttachFile" to DuotoneArchetype.PAPERCLIP_ATTACH,
            "Rounded.Palette" to DuotoneArchetype.PALETTE_THEME,
            "Rounded.Smartphone" to DuotoneArchetype.DEVICE_PHONE,
            "Rounded.Translate" to DuotoneArchetype.GLOBE_NETWORK,
            "Rounded.Language" to DuotoneArchetype.GLOBE_NETWORK,
            "Rounded.SwipeUp" to DuotoneArchetype.GESTURE_SWIPE,
            "Rounded.TouchApp" to DuotoneArchetype.GESTURE_SWIPE,
            "AutoMirrored.Rounded.MenuBook" to DuotoneArchetype.LAYERS_MEMORY,
        )

        expected.forEach { (iconName, archetype) ->
            val resolved = classifyIconArchetype(iconName)
            assertEquals("Unexpected archetype for $iconName", archetype, resolved)
            assertNotEquals("$iconName must not silently collapse into DOCUMENT_SKILL", DuotoneArchetype.DOCUMENT_SKILL, resolved)
        }
    }
}
