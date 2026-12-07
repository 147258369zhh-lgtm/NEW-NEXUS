package io.github.mangi.nexo.ui.components

import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.ui.screens.characters.CharacterPortraitAspect
import io.github.mangi.nexo.ui.screens.characters.CharacterPortraitCorner
import java.util.Calendar
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWallpaperAndClockTest {

    @Test
    fun wallpaperKindNormalization_supportsFourModesAndRejectsVideo() {
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind(null))
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind(""))
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind("NONE"))
        assertEquals(ChatWallpaperKind.IMAGE, normalizeWallpaperKind("image"))
        assertEquals(ChatWallpaperKind.ANIMATED, normalizeWallpaperKind("  Animated "))
        assertEquals(ChatWallpaperKind.SHADER, normalizeWallpaperKind("SHADER"))
        // Video / MP4 wallpaper is explicitly unsupported and must normalize to NONE.
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind("VIDEO"))
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind("MP4"))
        assertEquals(ChatWallpaperKind.NONE, normalizeWallpaperKind("UNKNOWN_KIND"))
    }

    @Test
    fun shaderPresetNormalization_andAgslContracts() {
        assertEquals(ChatWallpaperShaderPreset.LIQUID_AURORA, normalizeWallpaperShaderPreset(null))
        assertEquals(ChatWallpaperShaderPreset.LIQUID_AURORA, normalizeWallpaperShaderPreset("liquid_aurora"))
        assertEquals(ChatWallpaperShaderPreset.PEARL_GLASS, normalizeWallpaperShaderPreset(" PEARL_GLASS "))
        assertEquals(ChatWallpaperShaderPreset.STARDUST_DRIFT, normalizeWallpaperShaderPreset("stardust_drift"))
        assertEquals(ChatWallpaperShaderPreset.SOFT_RIPPLE, normalizeWallpaperShaderPreset("SOFT_RIPPLE"))
        assertEquals(ChatWallpaperShaderPreset.LIQUID_AURORA, normalizeWallpaperShaderPreset("INVALID"))

        ChatWallpaperShaderPreset.entries.forEach { preset ->
            val src = agslSourceForPreset(preset)
            assertTrue("Missing main in $preset", src.contains("half4 main(float2 fragCoord)"))
            assertTrue("Missing iResolution in $preset", src.contains("uniform float2 iResolution;"))
            assertTrue("Missing iTime in $preset", src.contains("uniform float iTime;"))
            assertTrue("Missing iDark in $preset", src.contains("uniform float iDark;"))
            assertTrue("Missing iAccent in $preset", src.contains("uniform float3 iAccent;"))
            assertTrue("Missing iBase in $preset", src.contains("uniform float3 iBase;"))
        }
    }

    @Test
    fun wallpaperMimeValidation_allowsStaticAndGifWebp_rejectsMp4AndVideo() {
        assertTrue(isSupportedWallpaperMime("image/png"))
        assertTrue(isSupportedWallpaperMime("image/jpeg"))
        assertTrue(isSupportedWallpaperMime("image/webp"))
        assertTrue(isSupportedWallpaperMime("image/gif"))
        assertTrue(isSupportedWallpaperMime("image/heif"))
        assertTrue(isSupportedWallpaperMime("image/heic"))
        assertTrue(isSupportedWallpaperMime("IMAGE/AVIF"))

        // MP4 and all video/* MIME types must be rejected.
        assertFalse(isSupportedWallpaperMime("video/mp4"))
        assertFalse(isSupportedWallpaperMime("video/webm"))
        assertFalse(isSupportedWallpaperMime("video/quicktime"))
        assertFalse(isSupportedWallpaperMime("VIDEO/MP4"))
        assertFalse(isSupportedWallpaperMime("application/pdf"))
        assertFalse(isSupportedWallpaperMime(""))
        assertFalse(isSupportedWallpaperMime(null))

        assertTrue(isAnimatedWallpaperMime("image/gif"))
        assertTrue(isAnimatedWallpaperMime("image/webp"))
        assertTrue(isAnimatedWallpaperMime(null, "loop.webp"))
        assertTrue(isAnimatedWallpaperMime("", "party.GIF"))
        assertFalse(isAnimatedWallpaperMime("image/png", "loop.webp"))
        assertFalse(isAnimatedWallpaperMime("image/jpeg"))
        assertFalse(isAnimatedWallpaperMime("video/mp4", "clip.mp4"))
        assertFalse(isAnimatedWallpaperMime(null, "clip.mp4"))
    }

    @Test
    fun boundedSampleSize_preventsOversizedWallpaperDecode() {
        assertEquals(1, computeBoundedSampleSize(1920, 1080, 2048))
        assertEquals(1, computeBoundedSampleSize(2048, 2048, 2048))
        assertEquals(2, computeBoundedSampleSize(4000, 3000, 2048))
        assertEquals(4, computeBoundedSampleSize(8192, 6144, 2048))
        assertEquals(1, computeBoundedSampleSize(0, 0, 2048))
    }

    @Test
    fun clockLayoutVisibilityRules_honorEmptyCenterFadeAndTopPinning() {
        val disabled = resolveWallpaperClockLayout(
            enabled = false,
            styleRaw = "DIGITAL_MINIMAL",
            positionRaw = "EMPTY_CENTER",
            opacity = 0.85f,
            scale = 1.0f,
            isConversationEmpty = true,
        )
        assertFalse(disabled.visible)
        assertEquals(0f, disabled.effectiveAlpha, 0.0001f)

        val emptyCenterWhenEmpty = resolveWallpaperClockLayout(
            enabled = true,
            styleRaw = "FLIP_CARD",
            positionRaw = "EMPTY_CENTER",
            opacity = 0.90f,
            scale = 1.10f,
            isConversationEmpty = true,
        )
        assertTrue(emptyCenterWhenEmpty.visible)
        assertFalse(emptyCenterWhenEmpty.compact)
        assertEquals(WallpaperClockStyle.FLIP_CARD, emptyCenterWhenEmpty.style)
        assertEquals(WallpaperClockPosition.EMPTY_CENTER, emptyCenterWhenEmpty.position)
        assertEquals(0.90f, emptyCenterWhenEmpty.effectiveAlpha, 0.0001f)

        val emptyCenterWithMessages = resolveWallpaperClockLayout(
            enabled = true,
            styleRaw = "FLIP_CARD",
            positionRaw = "EMPTY_CENTER",
            opacity = 0.90f,
            scale = 1.10f,
            isConversationEmpty = false,
        )
        assertFalse(emptyCenterWithMessages.visible)
        assertEquals(0f, emptyCenterWithMessages.effectiveAlpha, 0.0001f)

        val topRightWithMessages = resolveWallpaperClockLayout(
            enabled = true,
            styleRaw = "ANALOG_MINIMAL",
            positionRaw = "TOP_RIGHT",
            opacity = 0.80f,
            scale = 2.50f,
            isConversationEmpty = false,
        )
        assertTrue(topRightWithMessages.visible)
        assertTrue(topRightWithMessages.compact)
        assertEquals(WallpaperClockStyle.ANALOG_MINIMAL, topRightWithMessages.style)
        assertEquals(WallpaperClockPosition.TOP_RIGHT, topRightWithMessages.position)
        assertEquals(1.35f, topRightWithMessages.scale, 0.0001f)
        assertTrue(topRightWithMessages.effectiveAlpha < 0.80f)
        assertTrue(topRightWithMessages.effectiveAlpha > 0.50f)

        val fallback = resolveWallpaperClockLayout(
            enabled = true,
            styleRaw = "UNKNOWN",
            positionRaw = "UNKNOWN",
            opacity = Float.NaN,
            scale = Float.NEGATIVE_INFINITY,
            isConversationEmpty = true,
        )
        assertEquals(WallpaperClockStyle.DIGITAL_MINIMAL, fallback.style)
        assertEquals(WallpaperClockPosition.EMPTY_CENTER, fallback.position)
        assertEquals(0.85f, fallback.effectiveAlpha, 0.0001f)
        assertEquals(1.0f, fallback.scale, 0.0001f)
    }

    @Test
    fun clockDateFormatting_andCompactCharacterCardMetrics() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 6)
        }
        assertEquals("12月6日 · 周日", formatWallpaperClockDate(cal, Locale.SIMPLIFIED_CHINESE))
        assertTrue(formatWallpaperClockDate(cal, Locale.US).contains("6"))

        assertEquals(1.15f, CharacterPortraitAspect, 0.0001f)
        assertEquals(16.dp, CharacterPortraitCorner)
    }

    @Test
    fun hasActiveChatWallpaper_requiresUriForImageAndAnimatedOnly() {
        assertFalse(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "NONE", wallpaperUri = "file:///a.png")))
        assertTrue(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "SHADER", wallpaperUri = "")))
        assertFalse(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "IMAGE", wallpaperUri = "")))
        assertFalse(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "IMAGE", wallpaperUri = "   ")))
        assertTrue(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "IMAGE", wallpaperUri = "file:///wall.jpg")))
        assertFalse(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "ANIMATED", wallpaperUri = "")))
        assertTrue(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "ANIMATED", wallpaperUri = "content://media/wall.webp")))
        assertFalse(hasActiveChatWallpaper(AppearanceSettings(wallpaperKind = "VIDEO", wallpaperUri = "file:///clip.mp4")))
    }
}
