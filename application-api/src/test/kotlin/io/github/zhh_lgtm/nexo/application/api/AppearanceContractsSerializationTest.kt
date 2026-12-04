package io.github.zhh_lgtm.nexo.application.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceContractsSerializationTest {
    @Test
    fun existingAppearanceAndTypographySnapshotsRoundTripWithTheirOriginalKeysAndEnumNames() {
        val raw = """{
          "skin":"LIQUID_GLASS", "themeMode":"DARK", "glassStyle":"FROSTED", "interfaceScale":0.9,
          "fontFamily":"NOTO_SANS_SC", "hapticStrength":"LIGHT_TICK",
          "messageTypography":{"preset":"CUSTOM", "font":"MONOSPACE", "bodySize":19.0, "codeWrap":true}
        }""".trimIndent()
        val saved = Json.decodeFromString<AppearanceSettings>(raw)
        assertEquals("liquid_glass", saved.skin.persistedValue)
        assertEquals(AppearanceThemeMode.DARK, saved.themeMode)
        assertEquals(AppearanceGlassStyle.FROSTED, saved.glassStyle)
        assertEquals(AppearanceFontFamily.NOTO_SANS_SC, saved.fontFamily)
        assertEquals("light_tick", saved.hapticStrength.persistedValue)
        assertEquals(19f, saved.messageTypography.bodySize)
        assertEquals(MessageFont.MONOSPACE, saved.messageTypography.font)
        assertEquals(
            Json.parseToJsonElement(raw),
            Json.parseToJsonElement(Json.encodeToString(AppearanceSettings.serializer(), saved)),
        )
        val typography = """{"preset":"RELAXED","font":"SYSTEM_SERIF","lineHeight":30.0}"""
        val standalone = Json.decodeFromString<MessageTypographySettings>(typography)
        assertEquals(MessageTypographyPreset.RELAXED, standalone.preset)
        assertEquals(
            Json.parseToJsonElement(typography),
            Json.parseToJsonElement(Json.encodeToString(MessageTypographySettings.serializer(), standalone)),
        )
    }

    @Test
    fun movedTypesKeepTheirPublishedSerializationNames() {
        val namespace = "io.github.mangi.nexo.data.model."
        val descriptors = mapOf(
            "AppearanceSettings" to AppearanceSettings.serializer().descriptor,
            "AppearanceCanvasTint" to AppearanceCanvasTint.serializer().descriptor,
            "AppearanceIconStyle" to AppearanceIconStyle.serializer().descriptor,
            "AppearanceDividerInset" to AppearanceDividerInset.serializer().descriptor,
            "AppearanceHapticStrength" to AppearanceHapticStrength.serializer().descriptor,
            "AppearancePerformanceMode" to AppearancePerformanceMode.serializer().descriptor,
            "AppearanceFontFamily" to AppearanceFontFamily.serializer().descriptor,
            "AppearanceSkin" to AppearanceSkin.serializer().descriptor,
            "AppearanceGlassStyle" to AppearanceGlassStyle.serializer().descriptor,
            "AppearanceThemeMode" to AppearanceThemeMode.serializer().descriptor,
            "AppearancePaletteStyle" to AppearancePaletteStyle.serializer().descriptor,
            "AppearanceAccentColor" to AppearanceAccentColor.serializer().descriptor,
            "AppearanceTopBarBlurStyle" to AppearanceTopBarBlurStyle.serializer().descriptor,
            "MessageTypographySettings" to MessageTypographySettings.serializer().descriptor,
            "MessageTypographyPreset" to MessageTypographyPreset.serializer().descriptor,
            "MessageFont" to MessageFont.serializer().descriptor,
        )
        for ((name, descriptor) in descriptors) {
            assertEquals(namespace + name, descriptor.serialName)
        }
    }
}
