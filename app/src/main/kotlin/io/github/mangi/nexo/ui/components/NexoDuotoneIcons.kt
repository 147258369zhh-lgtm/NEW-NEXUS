package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 旗舰级精雕「无外框 + 经典双色主次分层 + 立体接触阴影 + 贝塞尔连续曲率」矢量图标引擎：
 * - 每一枚图标均经过三次贝塞尔曲线（Cubic Bezier）精修弧度与比例；
 * - 前景主结构（Primary Layer）与后景副结构（Secondary Layer）之间内置柔和接触阴影（Contact Shadow）与顶部高光唇线（Specular Rim），层次分明、立体通透；
 * - 提供 3 套经典高级配色方案：
 *   1. `DUOTONE`（经典高对比双色）：同色系醇厚渐变主层 + 清透副层；
 *   2. `CLASSIC_WARM_HARMONY`（经典冷暖雅致双色）：iOS 原生级冷暖邻近搭档配色（如海蓝配天青、暖橙配琥珀金、翡翠配青柠）；
 *   3. `CLASSIC_CRYSTAL_RELIEF`（经典琉璃浮雕双色）：ColorOS 立体双层景深 + 强化接触阴影与琉璃内高光切线。
 */
private enum class DuotoneArchetype {
    PERSONALIZATION_PHONE,
    SUN_BRIGHTNESS,
    MOON_DARK,
    SPEAKER_SOUND,
    BELL_NOTIFICATION,
    LOCK_SECURITY,
    SHIELD_PRIVACY,
    GRID_APPS,
    WIFI_SIGNAL,
    GLOBE_NETWORK,
    ORBIT_INTERCONNECT,
    ARROWS_TRANSFER,
    LAYERS_MEMORY,
    PERSON_WELLBEING,
    SPARKLE_LEARNING,
    CLOCK_SCHEDULE,
    BOLT_AUTOMATION,
    DOCUMENT_SKILL,
    TERMINAL_CODE,
    CHIP_MODEL,
    SEARCH_ANALYTICS,
    WARNING_SOS,
    SLIDERS_SETTINGS,
    CLOUD_BACKUP,
    FOLDER_PROJECT,
    CHAT_MESSAGE,
}

private fun classifyIconArchetype(rawName: String): DuotoneArchetype {
    val name = rawName.lowercase()
    return when {
        "palette" in name || "color" in name || "brush" in name || "style" in name || "wallpaper" in name || "format_paint" in name ->
            DuotoneArchetype.PERSONALIZATION_PHONE
        "lightmode" in name || "light_mode" in name || "sunny" in name || "brightness" in name ->
            DuotoneArchetype.SUN_BRIGHTNESS
        "darkmode" in name || "dark_mode" in name || "bedtime" in name || "night" in name ->
            DuotoneArchetype.MOON_DARK
        "volume" in name || "speaker" in name || "mic" in name || "record" in name || "graphic_eq" in name || "headset" in name || "audio" in name || "voice" in name ->
            DuotoneArchetype.SPEAKER_SOUND
        "notif" in name || "alarm" in name || "campaign" in name || "ring" in name ->
            DuotoneArchetype.BELL_NOTIFICATION
        "lock" in name || "key" in name || "password" in name || "fingerprint" in name || "vpn" in name ->
            DuotoneArchetype.LOCK_SECURITY
        "security" in name || "shield" in name || "verified" in name || "policy" in name || "gpp" in name || "privacy" in name || "admin" in name ->
            DuotoneArchetype.SHIELD_PRIVACY
        "apps" in name || "grid" in name || "dashboard" in name || "widget" in name || "extension" in name || "inventory" in name || "module" in name || "category" in name ->
            DuotoneArchetype.GRID_APPS
        "wifi" in name || "signal" in name || "rss" in name || "podcast" in name ->
            DuotoneArchetype.WIFI_SIGNAL
        "language" in name || "public" in name || "globe" in name || "travel" in name || "translate" in name || "web" in name ->
            DuotoneArchetype.GLOBE_NETWORK
        "hub" in name || "accounttree" in name || "account_tree" in name || "callsplit" in name || "call_split" in name || "share" in name || "mediation" in name || "lan" in name || "webhook" in name || "cable" in name || "link" in name ->
            DuotoneArchetype.ORBIT_INTERCONNECT
        "swap" in name || "sync" in name || "import" in name || "export" in name || "compare" in name || "refresh" in name || "autorenew" in name || "loop" in name || "restart" in name || "unfold" in name ->
            DuotoneArchetype.ARROWS_TRANSFER
        "layer" in name || "storage" in name || "dns" in name || "database" in name || "library" in name || "book" in name || "collection" in name ->
            DuotoneArchetype.LAYERS_MEMORY
        "person" in name || "account_circle" in name || "face" in name || "badge" in name || "contact" in name || "favorite" in name || "health" in name || "self_improvement" in name || "group" in name ->
            DuotoneArchetype.PERSON_WELLBEING
        "awesome" in name || "psychology" in name || "lightbulb" in name || "star" in name || "flare" in name || "magic" in name || "science" in name || "school" in name || "tips" in name ->
            DuotoneArchetype.SPARKLE_LEARNING
        "schedule" in name || "history" in name || "timer" in name || "time" in name || "update" in name || "today" in name || "event" in name || "calendar" in name || "date" in name ->
            DuotoneArchetype.CLOCK_SCHEDULE
        "bolt" in name || "flash" in name || "electric" in name || "play" in name || "speed" in name || "rocket" in name || "pause" in name ->
            DuotoneArchetype.BOLT_AUTOMATION
        "terminal" in name || "code" in name || "data_object" in name || "bug" in name || "developer" in name || "integration" in name ->
            DuotoneArchetype.TERMINAL_CODE
        "smart_toy" in name || "memory" in name || "board" in name || "computer" in name || "device" in name || "phone" in name || "hardware" in name || "token" in name || "cpu" in name || "battery" in name ->
            DuotoneArchetype.CHIP_MODEL
        "search" in name || "analytics" in name || "insight" in name || "trend" in name || "chart" in name || "assess" in name || "stats" in name || "monitor" in name ->
            DuotoneArchetype.SEARCH_ANALYTICS
        "warn" in name || "error" in name || "report" in name || "delete" in name || "block" in name || "cancel" in name || "danger" in name || "sos" in name ->
            DuotoneArchetype.WARNING_SOS
        "cloud" in name || "backup" in name || "upload" in name || "download" in name ->
            DuotoneArchetype.CLOUD_BACKUP
        "folder" in name || "archive" in name || "work" in name || "project" in name ->
            DuotoneArchetype.FOLDER_PROJECT
        "chat" in name || "forum" in name || "message" in name || "sms" in name || "comment" in name ->
            DuotoneArchetype.CHAT_MESSAGE
        "setting" in name || "tune" in name || "build" in name || "engineer" in name || "handyman" in name || "construction" in name ->
            DuotoneArchetype.SLIDERS_SETTINGS
        else ->
            DuotoneArchetype.DOCUMENT_SKILL
    }
}

private data class HsvColor(val h: Float, val s: Float, val v: Float)

private fun Color.toHsv(): HsvColor {
    val r = red.coerceIn(0f, 1f)
    val g = green.coerceIn(0f, 1f)
    val b = blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val hRaw = when {
        delta < 0.0001f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    val h = ((hRaw % 360f) + 360f) % 360f
    val s = if (cMax < 0.0001f) 0f else (delta / cMax).coerceIn(0f, 1f)
    return HsvColor(h, s, cMax.coerceIn(0f, 1f))
}

private fun HsvColor.toComposeColor(alpha: Float = 1f): Color {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val value = v.coerceIn(0f, 1f)
    val c = value * sat
    val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
    val m = value - c
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = alpha.coerceIn(0f, 1f),
    )
}

/**
 * 经典冷暖雅致双色搭档色相（参照 iOS / ColorOS 原厂系统设置图标的经典冷暖谐和法则）：
 * - 海蓝主色 -> 冰晶天青副色（192°）
 * - 活力橙主色 -> 暖阳琥珀金副色（44°）
 * - 翡翠绿主色 -> 清新薄荷青副色（162°）
 * - 星曜紫主色 -> 雅致薰衣草蓝紫副色（234°）
 * - 珊瑚红/粉主色 -> 温润暖蜜桃橘副色（24°）
 */
private fun classicWarmHarmonyHue(primaryHue: Float): Float = when {
    primaryHue in 195f..250f -> 190f
    primaryHue in 15f..65f -> 45f
    primaryHue in 110f..194f -> 164f
    primaryHue in 251f..315f -> 230f
    else -> 22f
}

@Composable
internal fun NexoDuotoneCanvasIcon(
    icon: ImageVector,
    accent: Color,
    size: Dp,
    secondaryAlpha: Float = 0.45f,
    cutoutColor: Color = Color.White,
    enabled: Boolean = true,
    style: AppearanceIconStyle = AppearanceIconStyle.DUOTONE,
    vibrancy: Float = 1.35f,
    modifier: Modifier = Modifier,
) {
    val archetype = remember(icon.name) { classifyIconArchetype(icon.name) }
    val vib = vibrancy.coerceIn(0.50f, 2.50f)
    val overdrive = ((vib - 1f) / 1.50f).coerceIn(0f, 1f)
    val secAlphaBase = secondaryAlpha.coerceIn(0.18f, 0.88f)
    val baseHsv = remember(accent, vib) {
        val raw = accent.toHsv()
        if (vib >= 1f) {
            val boostedS = (raw.s + (1f - raw.s) * (0.32f + 0.68f * overdrive)).coerceIn(0f, 1f)
            val boostedV = (raw.v + (1f - raw.v) * (0.26f + 0.74f * overdrive)).coerceIn(0f, 1f)
            HsvColor(raw.h, boostedS, boostedV)
        } else {
            val mute = ((1f - vib) / 0.50f).coerceIn(0f, 1f)
            HsvColor(raw.h, (raw.s * (1f - mute * 0.45f)).coerceIn(0.14f, 1f), raw.v)
        }
    }

    val topAccent = remember(baseHsv, style, overdrive, enabled) {
        val hShift = when (style) {
            AppearanceIconStyle.DUOTONE -> -8f - overdrive * 4f
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> -12f
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> -10f - overdrive * 5f
        }
        HsvColor(
            h = baseHsv.h + hShift,
            s = (baseHsv.s * (0.86f + overdrive * 0.14f)).coerceIn(0.22f, 1f),
            v = (baseHsv.v + (1f - baseHsv.v) * (0.48f + overdrive * 0.42f)).coerceIn(0.35f, 1f),
        ).toComposeColor(alpha = if (enabled) 1f else 0.42f)
    }

    val midStopAccent = remember(baseHsv, overdrive, enabled) {
        HsvColor(
            h = baseHsv.h,
            s = (baseHsv.s + overdrive * 0.14f).coerceIn(0.28f, 1f),
            v = (baseHsv.v + overdrive * 0.16f).coerceIn(0.32f, 1f),
        ).toComposeColor(alpha = if (enabled) 1f else 0.36f)
    }

    val bottomAccent = remember(baseHsv, style, overdrive, enabled) {
        val hShift = when (style) {
            AppearanceIconStyle.DUOTONE -> 8f + overdrive * 4f
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> 11f
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> 12f + overdrive * 5f
        }
        HsvColor(
            h = baseHsv.h + hShift,
            s = (baseHsv.s + (1f - baseHsv.s) * (0.45f + overdrive * 0.55f)).coerceIn(0.32f, 1f),
            v = (baseHsv.v * (0.88f + overdrive * 0.10f)).coerceIn(0.28f, 0.98f),
        ).toComposeColor(alpha = if (enabled) 1f else 0.30f)
    }

    val secondaryColor = remember(baseHsv, style, secAlphaBase, overdrive, enabled) {
        val partnerH = when (style) {
            AppearanceIconStyle.DUOTONE -> baseHsv.h - 6f
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> classicWarmHarmonyHue(baseHsv.h)
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> baseHsv.h - 10f
        }
        val effectiveAlpha = when (style) {
            AppearanceIconStyle.DUOTONE -> (secAlphaBase * (1.15f + overdrive * 0.25f)).coerceIn(0.28f, 0.86f)
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> (secAlphaBase * (1.28f + overdrive * 0.24f)).coerceIn(0.36f, 0.90f)
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> (secAlphaBase * (1.22f + overdrive * 0.22f)).coerceIn(0.32f, 0.88f)
        }
        HsvColor(
            h = partnerH,
            s = (baseHsv.s * 0.88f + overdrive * 0.22f).coerceIn(0.26f, 1f),
            v = (baseHsv.v + (1f - baseHsv.v) * (0.42f + overdrive * 0.45f)).coerceIn(0.45f, 1f),
        ).toComposeColor(alpha = if (enabled) effectiveAlpha else effectiveAlpha * 0.45f)
    }

    val midColor = remember(baseHsv, style, secAlphaBase, overdrive, enabled) {
        val midH = when (style) {
            AppearanceIconStyle.DUOTONE -> baseHsv.h - 3f
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> (baseHsv.h + classicWarmHarmonyHue(baseHsv.h)) * 0.5f
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> baseHsv.h - 5f
        }
        val effectiveMidAlpha = (secAlphaBase * 1.42f + overdrive * 0.22f).coerceIn(0.40f, 0.92f)
        HsvColor(
            h = midH,
            s = (baseHsv.s * 0.92f + overdrive * 0.20f).coerceIn(0.30f, 1f),
            v = (baseHsv.v + (1f - baseHsv.v) * (0.34f + overdrive * 0.44f)).coerceIn(0.42f, 1f),
        ).toComposeColor(alpha = if (enabled) effectiveMidAlpha else effectiveMidAlpha * 0.45f)
    }

    // 接触阴影色：深邃半透明主色暗影（绝不使用脏灰黑，保持色彩纯净通透）
    val shadowColor = remember(baseHsv, style, enabled) {
        val shadowAlpha = when (style) {
            AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> 0.26f
            AppearanceIconStyle.CLASSIC_WARM_HARMONY -> 0.18f
            AppearanceIconStyle.DUOTONE -> 0.16f
        }
        HsvColor(
            h = baseHsv.h + 10f,
            s = (baseHsv.s * 0.95f).coerceIn(0.4f, 1f),
            v = (baseHsv.v * 0.48f).coerceIn(0.18f, 0.55f),
        ).toComposeColor(alpha = if (enabled) shadowAlpha else shadowAlpha * 0.35f)
    }

    val rimHighlightAlpha = when (style) {
        AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> 0.52f
        AppearanceIconStyle.CLASSIC_WARM_HARMONY -> 0.36f
        AppearanceIconStyle.DUOTONE -> 0.32f
    } * if (enabled) 1f else 0.4f

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val primaryBrush = Brush.linearGradient(
            colors = listOf(topAccent, midStopAccent, bottomAccent),
            start = Offset(w * 0.22f, h * 0.08f),
            end = Offset(w * 0.78f, h * 0.92f),
        )
        val rimBrush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = rimHighlightAlpha),
                Color.White.copy(alpha = rimHighlightAlpha * 0.15f),
                Color.Transparent,
            ),
            startY = h * 0.08f,
            endY = h * 0.78f,
        )

        drawArchetype(
            archetype = archetype,
            w = w,
            h = h,
            primaryBrush = primaryBrush,
            rimBrush = rimBrush,
            midColor = midColor,
            secondaryColor = secondaryColor,
            shadowColor = shadowColor,
            cutoutColor = cutoutColor,
        )
    }
}

private fun DrawScope.drawArchetype(
    archetype: DuotoneArchetype,
    w: Float,
    h: Float,
    primaryBrush: Brush,
    rimBrush: Brush,
    midColor: Color,
    secondaryColor: Color,
    shadowColor: Color,
    cutoutColor: Color,
) {
    when (archetype) {
        DuotoneArchetype.PERSONALIZATION_PHONE -> drawPersonalizationPhone(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.SUN_BRIGHTNESS -> drawSunBrightness(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.MOON_DARK -> drawMoonDark(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.SPEAKER_SOUND -> drawSpeakerSound(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.BELL_NOTIFICATION -> drawBellNotification(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.LOCK_SECURITY -> drawLockSecurity(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.SHIELD_PRIVACY -> drawShieldPrivacy(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.GRID_APPS -> drawGridApps(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.WIFI_SIGNAL -> drawWifiSignal(w, h, primaryBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.GLOBE_NETWORK -> drawGlobeNetwork(w, h, primaryBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.ORBIT_INTERCONNECT -> drawOrbitInterconnect(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.ARROWS_TRANSFER -> drawArrowsTransfer(w, h, primaryBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.LAYERS_MEMORY -> drawLayersMemory(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.PERSON_WELLBEING -> drawPersonWellbeing(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.SPARKLE_LEARNING -> drawSparkleLearning(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.CLOCK_SCHEDULE -> drawClockSchedule(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.BOLT_AUTOMATION -> drawBoltAutomation(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.DOCUMENT_SKILL -> drawDocumentSkill(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.TERMINAL_CODE -> drawTerminalCode(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.CHIP_MODEL -> drawChipModel(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.SEARCH_ANALYTICS -> drawSearchAnalytics(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.WARNING_SOS -> drawWarningSos(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.SLIDERS_SETTINGS -> drawSlidersSettings(w, h, primaryBrush, midColor, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.CLOUD_BACKUP -> drawCloudBackup(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor)
        DuotoneArchetype.FOLDER_PROJECT -> drawFolderProject(w, h, primaryBrush, rimBrush, midColor, secondaryColor, shadowColor, cutoutColor)
        DuotoneArchetype.CHAT_MESSAGE -> drawChatMessage(w, h, primaryBrush, rimBrush, secondaryColor, shadowColor, cutoutColor)
    }
}

/** 辅助原语：绘制带圆角的四芒星（Cubic Bezier 柔滑内凹弧面）。 */
private fun buildSmoothFourPointStar(cx: Float, cy: Float, r: Float, waistRatio: Float = 0.24f): Path = Path().apply {
    val k = r * waistRatio
    moveTo(cx, cy - r)
    cubicTo(cx + k * 0.45f, cy - k, cx + k, cy - k * 0.45f, cx + r, cy)
    cubicTo(cx + k, cy + k * 0.45f, cx + k * 0.45f, cy + k, cx, cy + r)
    cubicTo(cx - k * 0.45f, cy + k, cx - k, cy + k * 0.45f, cx - r, cy)
    cubicTo(cx - k, cy - k * 0.45f, cx - k * 0.45f, cy - k, cx, cy - r)
    close()
}

/** 1. 精雕「桌面、锁屏与个性化」：左右微倾悬浮副屏 + 接触投影 + 中心圆润全面屏 + 灵动岛与底部横条。 */
private fun DrawScope.drawPersonalizationPhone(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val sideCr = CornerRadius(w * 0.075f)
    withTransform({ rotate(degrees = -7f, pivot = Offset(w * 0.22f, h * 0.55f)) }) {
        drawRoundRect(
            color = secondary,
            topLeft = Offset(w * 0.08f, h * 0.20f),
            size = Size(w * 0.22f, h * 0.58f),
            cornerRadius = sideCr,
        )
    }
    withTransform({ rotate(degrees = 7f, pivot = Offset(w * 0.78f, h * 0.55f)) }) {
        drawRoundRect(
            color = secondary,
            topLeft = Offset(w * 0.70f, h * 0.20f),
            size = Size(w * 0.22f, h * 0.58f),
            cornerRadius = sideCr,
        )
    }
    // 主屏底层柔和接触阴影
    val mainCr = CornerRadius(w * 0.125f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.26f, h * 0.135f),
        size = Size(w * 0.48f, h * 0.77f),
        cornerRadius = mainCr,
    )
    // 主屏机身
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.26f, h * 0.11f),
        size = Size(w * 0.48f, h * 0.77f),
        cornerRadius = mainCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.26f, h * 0.11f),
        size = Size(w * 0.48f, h * 0.77f),
        cornerRadius = mainCr,
        style = Stroke(width = w * 0.025f),
    )
    // 顶部灵动岛胶囊
    drawRoundRect(
        color = cutout.copy(alpha = 0.92f),
        topLeft = Offset(w * 0.42f, h * 0.185f),
        size = Size(w * 0.16f, h * 0.048f),
        cornerRadius = CornerRadius(w * 0.024f),
    )
    // 底部手势导航小横条
    drawRoundRect(
        color = cutout.copy(alpha = 0.58f),
        topLeft = Offset(w * 0.41f, h * 0.79f),
        size = Size(w * 0.18f, h * 0.032f),
        cornerRadius = CornerRadius(w * 0.016f),
    )
}

/** 2. 精雕「显示与亮度」：长短交替水滴光芒 + 柔光日冕内环 + 立体高光太阳圆核。 */
private fun DrawScope.drawSunBrightness(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    // 柔和日冕光晕底环
    drawCircle(color = secondary.copy(alpha = secondary.alpha * 0.42f), radius = w * 0.30f, center = Offset(cx, cy))
    for (i in 0 until 8) {
        val isMajor = i % 2 == 0
        val angle = Math.toRadians((i * 45).toDouble())
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        val innerR = w * 0.295f
        val outerR = if (isMajor) w * 0.445f else w * 0.405f
        val strokeW = if (isMajor) w * 0.084f else w * 0.072f
        drawLine(
            color = if (isMajor) mid else secondary,
            start = Offset(cx + cosA * innerR, cy + sinA * innerR),
            end = Offset(cx + cosA * outerR, cy + sinA * outerR),
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
    }
    drawCircle(color = shadow, radius = w * 0.22f, center = Offset(cx, cy + h * 0.025f))
    drawCircle(brush = primary, radius = w * 0.22f, center = Offset(cx, cy))
    drawCircle(brush = rim, radius = w * 0.22f, center = Offset(cx, cy), style = Stroke(width = w * 0.025f))
}

/** 3. 精雕「深色模式新月」：饱满三次贝塞尔弯月 + 接触暗影 + 两颗弧面四芒伴星。 */
private fun DrawScope.drawMoonDark(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val moon = Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(w * 0.13f, h * 0.14f, w * 0.85f, h * 0.86f))
        addOval(Rect(w * 0.34f, h * 0.06f, w * 0.96f, h * 0.68f))
    }
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(moon, color = shadow)
    }
    drawPath(moon, brush = primary)
    drawPath(moon, brush = rim, style = Stroke(width = w * 0.022f))
    drawPath(buildSmoothFourPointStar(w * 0.73f, h * 0.27f, w * 0.115f), color = mid)
    drawPath(buildSmoothFourPointStar(w * 0.86f, h * 0.46f, w * 0.075f), color = secondary)
}

/** 4. 精雕「声音与振动」：双腔体流线型声学喇叭 + 接触阴影 + 阶梯弧度双声波。 */
private fun DrawScope.drawSpeakerSound(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    // 后置磁路底座（副层）
    drawRoundRect(
        color = secondary,
        topLeft = Offset(w * 0.08f, h * 0.37f),
        size = Size(w * 0.18f, h * 0.26f),
        cornerRadius = CornerRadius(w * 0.06f),
    )
    // 流线型前腔号角（三次贝塞尔平滑过渡）
    val horn = Path().apply {
        moveTo(w * 0.21f, h * 0.38f)
        cubicTo(w * 0.28f, h * 0.37f, w * 0.38f, h * 0.26f, w * 0.46f, h * 0.19f)
        cubicTo(w * 0.51f, h * 0.15f, w * 0.55f, h * 0.18f, w * 0.55f, h * 0.25f)
        lineTo(w * 0.55f, h * 0.75f)
        cubicTo(w * 0.55f, h * 0.82f, w * 0.51f, h * 0.85f, w * 0.46f, h * 0.81f)
        cubicTo(w * 0.38f, h * 0.74f, w * 0.28f, h * 0.63f, w * 0.21f, h * 0.62f)
        cubicTo(w * 0.17f, h * 0.61f, w * 0.16f, h * 0.57f, w * 0.16f, h * 0.50f)
        cubicTo(w * 0.16f, h * 0.43f, w * 0.17f, h * 0.39f, w * 0.21f, h * 0.38f)
        close()
    }
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(horn, color = shadow)
    }
    drawPath(horn, brush = primary)
    drawPath(horn, brush = rim, style = Stroke(width = w * 0.022f))

    drawArc(
        color = mid,
        startAngle = -40f,
        sweepAngle = 80f,
        useCenter = false,
        topLeft = Offset(w * 0.41f, h * 0.29f),
        size = Size(w * 0.31f, h * 0.42f),
        style = Stroke(width = w * 0.082f, cap = StrokeCap.Round),
    )
    drawArc(
        color = secondary,
        startAngle = -45f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(w * 0.47f, h * 0.16f),
        size = Size(w * 0.43f, h * 0.68f),
        style = Stroke(width = w * 0.076f, cap = StrokeCap.Round),
    )
}

/** 5. 精雕「通知与控制中心」：S 曲线流线钟身 + 立体吊环与下悬钟舌 + 唇边高光。 */
private fun DrawScope.drawBellNotification(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    // 顶部吊环与底部钟舌
    drawRoundRect(
        color = mid,
        topLeft = Offset(w * 0.43f, h * 0.09f),
        size = Size(w * 0.14f, h * 0.13f),
        cornerRadius = CornerRadius(w * 0.07f),
    )
    drawCircle(color = secondary, radius = w * 0.115f, center = Offset(w * 0.50f, h * 0.81f))
    // 钟舌与钟底之间的接触阴影
    drawArc(
        color = shadow,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(w * 0.39f, h * 0.69f),
        size = Size(w * 0.22f, h * 0.13f),
    )
    val bell = Path().apply {
        moveTo(w * 0.50f, h * 0.17f)
        cubicTo(w * 0.31f, h * 0.17f, w * 0.23f, h * 0.31f, w * 0.22f, h * 0.51f)
        cubicTo(w * 0.215f, h * 0.60f, w * 0.18f, h * 0.64f, w * 0.145f, h * 0.675f)
        cubicTo(w * 0.115f, h * 0.705f, w * 0.135f, h * 0.745f, w * 0.19f, h * 0.745f)
        lineTo(w * 0.81f, h * 0.745f)
        cubicTo(w * 0.865f, h * 0.745f, w * 0.885f, h * 0.705f, w * 0.855f, h * 0.675f)
        cubicTo(w * 0.82f, h * 0.64f, w * 0.785f, h * 0.60f, w * 0.78f, h * 0.51f)
        cubicTo(w * 0.77f, h * 0.31f, w * 0.69f, h * 0.17f, w * 0.50f, h * 0.17f)
        close()
    }
    withTransform({ translate(left = 0f, top = h * 0.022f) }) {
        drawPath(bell, color = shadow)
    }
    drawPath(bell, brush = primary)
    drawPath(bell, brush = rim, style = Stroke(width = w * 0.024f))
}

/** 6. 精雕「安全与密码锁」：U 型精钢锁梁 + 插入槽暗影 + 饱满圆角锁体 + 钥匙孔。 */
private fun DrawScope.drawLockSecurity(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val shackle = Path().apply {
        moveTo(w * 0.32f, h * 0.46f)
        lineTo(w * 0.32f, h * 0.29f)
        cubicTo(w * 0.32f, h * 0.13f, w * 0.68f, h * 0.13f, w * 0.68f, h * 0.29f)
        lineTo(w * 0.68f, h * 0.46f)
    }
    drawPath(
        path = shackle,
        color = secondary,
        style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    val bodyCr = CornerRadius(w * 0.16f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.17f, h * 0.445f),
        size = Size(w * 0.66f, h * 0.45f),
        cornerRadius = bodyCr,
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.17f, h * 0.42f),
        size = Size(w * 0.66f, h * 0.45f),
        cornerRadius = bodyCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.17f, h * 0.42f),
        size = Size(w * 0.66f, h * 0.45f),
        cornerRadius = bodyCr,
        style = Stroke(width = w * 0.024f),
    )
    // 立体钥匙孔（带微暗影衬底）
    drawCircle(color = shadow, radius = w * 0.062f, center = Offset(w * 0.50f, h * 0.61f))
    drawCircle(color = cutout.copy(alpha = 0.95f), radius = w * 0.058f, center = Offset(w * 0.50f, h * 0.595f))
    drawLine(
        color = cutout.copy(alpha = 0.95f),
        start = Offset(w * 0.50f, h * 0.625f),
        end = Offset(w * 0.50f, h * 0.73f),
        strokeWidth = w * 0.062f,
        cap = StrokeCap.Round,
    )
}

/** 7. 精雕「隐私与权限盾牌」：三次贝塞尔皇家曲面盾 + 内嵌副色徽章层 + 负空间人像核心。 */
private fun DrawScope.drawShieldPrivacy(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    fun buildShieldPath(inset: Float): Path = Path().apply {
        val topY = h * (0.10f + inset)
        val sideX = w * (0.82f - inset)
        val leftX = w * (0.18f + inset)
        val shoulderY = h * (0.21f + inset * 0.7f)
        val midY = h * 0.49f
        val botY = h * (0.90f - inset)
        moveTo(w * 0.50f, topY)
        cubicTo(w * 0.61f, topY + h * 0.04f, w * 0.73f, shoulderY - h * 0.02f, sideX, shoulderY)
        lineTo(sideX, midY)
        cubicTo(sideX, h * 0.70f, w * 0.67f, h * 0.83f, w * 0.50f, botY)
        cubicTo(w * 0.33f, h * 0.83f, leftX, h * 0.70f, leftX, midY)
        lineTo(leftX, shoulderY)
        cubicTo(w * 0.27f, shoulderY - h * 0.02f, w * 0.39f, topY + h * 0.04f, w * 0.50f, topY)
        close()
    }
    val outerShield = buildShieldPath(0f)
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(outerShield, color = shadow)
    }
    drawPath(outerShield, brush = primary)
    drawPath(outerShield, brush = rim, style = Stroke(width = w * 0.024f))

    // 盾心人像（带微暗影）
    drawCircle(color = shadow, radius = w * 0.095f, center = Offset(w * 0.50f, h * 0.425f))
    drawCircle(color = cutout.copy(alpha = 0.95f), radius = w * 0.092f, center = Offset(w * 0.50f, h * 0.41f))
    val shoulders = Path().apply {
        moveTo(w * 0.33f, h * 0.68f)
        cubicTo(w * 0.35f, h * 0.55f, w * 0.65f, h * 0.55f, w * 0.67f, h * 0.68f)
        cubicTo(w * 0.58f, h * 0.74f, w * 0.42f, h * 0.74f, w * 0.33f, h * 0.68f)
        close()
    }
    drawPath(shoulders, color = cutout.copy(alpha = 0.92f))
    drawCircle(color = secondary, radius = w * 0.042f, center = Offset(w * 0.50f, h * 0.41f))
}

/** 8. 精雕「应用与组件网格」：3 枚圆润琉璃主方块 + 右上角 12° 灵动微旋悬浮副方块。 */
private fun DrawScope.drawGridApps(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cell = w * 0.335f
    val cr = CornerRadius(w * 0.10f)
    val left = w * 0.125f
    val right = w * 0.54f
    val top = h * 0.125f
    val bottom = h * 0.54f

    for (pos in listOf(Offset(left, top), Offset(left, bottom), Offset(right, bottom))) {
        drawRoundRect(color = shadow, topLeft = Offset(pos.x, pos.y + h * 0.02f), size = Size(cell, cell), cornerRadius = cr)
        drawRoundRect(brush = primary, topLeft = pos, size = Size(cell, cell), cornerRadius = cr)
        drawRoundRect(brush = rim, topLeft = pos, size = Size(cell, cell), cornerRadius = cr, style = Stroke(width = w * 0.02f))
    }
    withTransform({ rotate(degrees = 12f, pivot = Offset(right + cell * 0.5f, top + cell * 0.5f)) }) {
        drawRoundRect(color = mid.copy(alpha = 0.35f), topLeft = Offset(right, top + h * 0.02f), size = Size(cell, cell), cornerRadius = cr)
        drawRoundRect(color = secondary, topLeft = Offset(right, top), size = Size(cell, cell), cornerRadius = cr)
    }
}

/** 9. 精雕「WLAN 与信号」：三层黄金曲率扇形信号弧 + 接触层阴影 + 立体发射源圆核。 */
private fun DrawScope.drawWifiSignal(
    w: Float,
    h: Float,
    primary: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val strokeW = w * 0.094f
    drawArc(
        color = shadow,
        startAngle = -135f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(w * 0.10f, h * 0.215f),
        size = Size(w * 0.80f, h * 0.80f),
        style = Stroke(width = strokeW, cap = StrokeCap.Round),
    )
    drawArc(
        brush = primary,
        startAngle = -135f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(w * 0.10f, h * 0.19f),
        size = Size(w * 0.80f, h * 0.80f),
        style = Stroke(width = strokeW, cap = StrokeCap.Round),
    )
    drawArc(
        color = mid,
        startAngle = -135f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(w * 0.23f, h * 0.345f),
        size = Size(w * 0.54f, h * 0.54f),
        style = Stroke(width = strokeW * 0.94f, cap = StrokeCap.Round),
    )
    drawArc(
        color = secondary,
        startAngle = -135f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(w * 0.355f, h * 0.495f),
        size = Size(w * 0.29f, h * 0.29f),
        style = Stroke(width = strokeW * 0.88f, cap = StrokeCap.Round),
    )
    drawCircle(color = shadow, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.79f))
    drawCircle(brush = primary, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.77f))
}

/** 10. 精雕「全球网络与多语言」：清透球体底衬 + 双经纬弧线 + 立体外环。 */
private fun DrawScope.drawGlobeNetwork(
    w: Float,
    h: Float,
    primary: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val r = w * 0.37f
    drawCircle(color = secondary.copy(alpha = secondary.alpha * 0.34f), radius = r, center = Offset(cx, cy))
    drawOval(
        color = mid,
        topLeft = Offset(cx - r * 0.52f, cy - r),
        size = Size(r * 1.04f, r * 2f),
        style = Stroke(width = w * 0.072f),
    )
    // 上下纬线弧
    val latArcTop = Path().apply {
        moveTo(cx - r * 0.84f, cy - r * 0.38f)
        quadraticTo(cx, cy - r * 0.22f, cx + r * 0.84f, cy - r * 0.38f)
    }
    val latArcBot = Path().apply {
        moveTo(cx - r * 0.84f, cy + r * 0.38f)
        quadraticTo(cx, cy + r * 0.22f, cx + r * 0.84f, cy + r * 0.38f)
    }
    drawPath(latArcTop, color = secondary, style = Stroke(width = w * 0.062f, cap = StrokeCap.Round))
    drawPath(latArcBot, color = secondary, style = Stroke(width = w * 0.062f, cap = StrokeCap.Round))
    drawLine(
        brush = primary,
        start = Offset(cx - r * 0.94f, cy),
        end = Offset(cx + r * 0.94f, cy),
        strokeWidth = w * 0.076f,
        cap = StrokeCap.Round,
    )
    drawCircle(color = shadow, radius = r, center = Offset(cx, cy + h * 0.02f), style = Stroke(width = w * 0.082f))
    drawCircle(brush = primary, radius = r, center = Offset(cx, cy), style = Stroke(width = w * 0.082f))
}

/** 11. 精雕「设备互联与 Subagent 协同」：交叉双倾斜星轨 + 立体中心核 + 3 颗环绕行星。 */
private fun DrawScope.drawOrbitInterconnect(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    drawCircle(
        color = secondary,
        radius = w * 0.37f,
        center = Offset(cx, cy),
        style = Stroke(width = w * 0.072f),
    )
    withTransform({ rotate(degrees = -28f, pivot = Offset(cx, cy)) }) {
        drawOval(
            color = mid,
            topLeft = Offset(w * 0.14f, h * 0.29f),
            size = Size(w * 0.72f, h * 0.42f),
            style = Stroke(width = w * 0.066f),
        )
    }
    drawCircle(color = shadow, radius = w * 0.135f, center = Offset(cx, cy + h * 0.02f))
    drawCircle(brush = primary, radius = w * 0.135f, center = Offset(cx, cy))
    drawCircle(brush = rim, radius = w * 0.135f, center = Offset(cx, cy), style = Stroke(width = w * 0.02f))

    drawCircle(brush = primary, radius = w * 0.068f, center = Offset(w * 0.20f, h * 0.26f))
    drawCircle(brush = primary, radius = w * 0.062f, center = Offset(w * 0.81f, h * 0.67f))
    drawCircle(color = mid, radius = w * 0.052f, center = Offset(w * 0.76f, h * 0.22f))
}

/** 12. 精雕「数据传输与同步」：双翼饱满圆角流线箭头 + 接触阴影。 */
private fun DrawScope.drawArrowsTransfer(
    w: Float,
    h: Float,
    primary: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val strokeW = w * 0.102f
    val upShaft = Path().apply {
        moveTo(w * 0.34f, h * 0.79f)
        lineTo(w * 0.34f, h * 0.21f)
        moveTo(w * 0.17f, h * 0.38f)
        lineTo(w * 0.34f, h * 0.20f)
        lineTo(w * 0.51f, h * 0.38f)
    }
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(upShaft, color = shadow, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(upShaft, brush = primary, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

    val downShaft = Path().apply {
        moveTo(w * 0.66f, h * 0.21f)
        lineTo(w * 0.66f, h * 0.79f)
        moveTo(w * 0.49f, h * 0.62f)
        lineTo(w * 0.66f, h * 0.80f)
        lineTo(w * 0.83f, h * 0.62f)
    }
    drawPath(downShaft, color = secondary, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(color = mid, radius = w * 0.045f, center = Offset(w * 0.66f, h * 0.21f))
}

/** 13. 精雕「Hermes 分层记忆」：三层带圆角顶点的三次贝塞尔悬浮菱形晶板 + 层间接触阴影。 */
private fun DrawScope.drawLayersMemory(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    fun roundedIsoPlate(cy: Float, hw: Float, hh: Float): Path = Path().apply {
        val cx = w * 0.50f
        val r = 0.18f
        // 上顶点圆角
        moveTo(cx - hw * r, cy - hh * (1f - r))
        quadraticTo(cx, cy - hh, cx + hw * r, cy - hh * (1f - r))
        // 右顶点圆角
        lineTo(cx + hw * (1f - r), cy - hh * r)
        quadraticTo(cx + hw, cy, cx + hw * (1f - r), cy + hh * r)
        // 下顶点圆角
        lineTo(cx + hw * r, cy + hh * (1f - r))
        quadraticTo(cx, cy + hh, cx - hw * r, cy + hh * (1f - r))
        // 左顶点圆角
        lineTo(cx - hw * (1f - r), cy + hh * r)
        quadraticTo(cx - hw, cy, cx - hw * (1f - r), cy - hh * r)
        close()
    }
    val hw = w * 0.39f
    val hh = h * 0.185f
    val botPlate = roundedIsoPlate(h * 0.69f, hw, hh)
    val midPlate = roundedIsoPlate(h * 0.51f, hw, hh)
    val topPlate = roundedIsoPlate(h * 0.32f, hw, hh)

    drawPath(botPlate, color = secondary)
    drawPath(roundedIsoPlate(h * 0.535f, hw * 0.96f, hh * 0.96f), color = shadow)
    drawPath(midPlate, color = mid)
    drawPath(roundedIsoPlate(h * 0.348f, hw * 0.96f, hh * 0.96f), color = shadow)
    drawPath(topPlate, brush = primary)
    drawPath(topPlate, brush = rim, style = Stroke(width = w * 0.022f))
}

/** 14. 精雕「角色与守护」：柔和守护环 + 立体人像与心形胸章。 */
private fun DrawScope.drawPersonWellbeing(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cx = w * 0.5f
    drawArc(
        color = secondary,
        startAngle = -58f,
        sweepAngle = 296f,
        useCenter = false,
        topLeft = Offset(w * 0.12f, h * 0.12f),
        size = Size(w * 0.76f, h * 0.76f),
        style = Stroke(width = w * 0.082f, cap = StrokeCap.Round),
    )
    drawCircle(color = mid, radius = w * 0.048f, center = Offset(w * 0.77f, h * 0.22f))
    drawCircle(color = shadow, radius = w * 0.115f, center = Offset(cx, h * 0.365f))
    drawCircle(brush = primary, radius = w * 0.115f, center = Offset(cx, h * 0.345f))
    val body = Path().apply {
        moveTo(w * 0.30f, h * 0.67f)
        cubicTo(w * 0.32f, h * 0.50f, w * 0.68f, h * 0.50f, w * 0.70f, h * 0.67f)
        cubicTo(w * 0.62f, h * 0.76f, w * 0.38f, h * 0.76f, w * 0.30f, h * 0.67f)
        close()
    }
    withTransform({ translate(left = 0f, top = h * 0.022f) }) {
        drawPath(body, color = shadow)
    }
    drawPath(body, brush = primary)
    drawPath(body, brush = rim, style = Stroke(width = w * 0.02f))
}

/** 15. 精雕「自学习与 AI 星芒」：三次贝塞尔内凹弧面主星 + 内核晶钻高光 + 双伴星。 */
private fun DrawScope.drawSparkleLearning(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val mainStar = buildSmoothFourPointStar(w * 0.43f, h * 0.54f, w * 0.35f, waistRatio = 0.25f)
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(mainStar, color = shadow)
    }
    drawPath(mainStar, brush = primary)
    drawPath(mainStar, brush = rim, style = Stroke(width = w * 0.022f))
    // 星核微高光
    drawPath(
        buildSmoothFourPointStar(w * 0.43f, h * 0.54f, w * 0.12f, waistRatio = 0.28f),
        color = Color.White.copy(alpha = 0.32f),
    )
    drawPath(buildSmoothFourPointStar(w * 0.78f, h * 0.25f, w * 0.16f, waistRatio = 0.26f), color = mid)
    drawPath(buildSmoothFourPointStar(w * 0.21f, h * 0.22f, w * 0.105f, waistRatio = 0.28f), color = secondary)
}

/** 16. 精雕「定时任务与时钟」：立体双层表壳 + 四象限刻度点 + 带中心轴帽的精密指针。 */
private fun DrawScope.drawClockSchedule(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    drawCircle(color = secondary, radius = w * 0.42f, center = Offset(cx, cy))
    drawCircle(color = shadow, radius = w * 0.32f, center = Offset(cx, cy + h * 0.022f))
    drawCircle(brush = primary, radius = w * 0.32f, center = Offset(cx, cy))
    drawCircle(brush = rim, radius = w * 0.32f, center = Offset(cx, cy), style = Stroke(width = w * 0.022f))

    // 4 颗精致表盘刻度微点
    for (ang in listOf(0.0, 90.0, 180.0, 270.0)) {
        val rad = Math.toRadians(ang)
        val tx = cx + cos(rad).toFloat() * w * 0.245f
        val ty = cy + sin(rad).toFloat() * h * 0.245f
        drawCircle(color = cutout.copy(alpha = 0.48f), radius = w * 0.022f, center = Offset(tx, ty))
    }

    val handPath = Path().apply {
        moveTo(cx, cy - h * 0.155f)
        lineTo(cx, cy)
        lineTo(cx + w * 0.125f, cy + h * 0.075f)
    }
    drawPath(
        path = handPath,
        color = cutout.copy(alpha = 0.96f),
        style = Stroke(width = w * 0.072f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawCircle(color = cutout, radius = w * 0.045f, center = Offset(cx, cy))
}

/** 17. 精雕「自动执行与闪电」：双层能量光环底盘 + 圆润拐角立体闪电 + 高光切边。 */
private fun DrawScope.drawBoltAutomation(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    drawCircle(color = secondary, radius = w * 0.37f, center = Offset(w * 0.50f, h * 0.51f))
    drawCircle(
        color = mid.copy(alpha = mid.alpha * 0.55f),
        radius = w * 0.37f,
        center = Offset(w * 0.50f, h * 0.51f),
        style = Stroke(width = w * 0.035f),
    )
    val bolt = Path().apply {
        moveTo(w * 0.57f, h * 0.11f)
        lineTo(w * 0.25f, h * 0.52f)
        lineTo(w * 0.47f, h * 0.52f)
        lineTo(w * 0.41f, h * 0.89f)
        lineTo(w * 0.75f, h * 0.45f)
        lineTo(w * 0.53f, h * 0.45f)
        close()
    }
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawPath(bolt, color = shadow)
    }
    drawPath(bolt, brush = primary)
    drawPath(bolt, brush = rim, style = Stroke(width = w * 0.022f, join = StrokeJoin.Round))
}

/** 18. 精雕「Skill 文档与指令页」：微倾后置副页 + 接触阴影 + 前景圆角文档页 + 立体折角与段落线。 */
private fun DrawScope.drawDocumentSkill(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val pageCr = CornerRadius(w * 0.115f)
    withTransform({ rotate(degrees = 6f, pivot = Offset(w * 0.56f, h * 0.45f)) }) {
        drawRoundRect(
            color = secondary,
            topLeft = Offset(w * 0.31f, h * 0.11f),
            size = Size(w * 0.53f, h * 0.67f),
            cornerRadius = pageCr,
        )
    }
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.16f, h * 0.225f),
        size = Size(w * 0.56f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.125f),
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.16f, h * 0.20f),
        size = Size(w * 0.56f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.125f),
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.16f, h * 0.20f),
        size = Size(w * 0.56f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.125f),
        style = Stroke(width = w * 0.022f),
    )
    // 顶部精致小标题胶囊与三道正文线
    drawRoundRect(
        color = mid.copy(alpha = 0.45f),
        topLeft = Offset(w * 0.27f, h * 0.31f),
        size = Size(w * 0.16f, h * 0.055f),
        cornerRadius = CornerRadius(w * 0.028f),
    )
    val lineStroke = w * 0.060f
    drawLine(cutout.copy(alpha = 0.94f), Offset(w * 0.27f, h * 0.45f), Offset(w * 0.59f, h * 0.45f), strokeWidth = lineStroke, cap = StrokeCap.Round)
    drawLine(cutout.copy(alpha = 0.90f), Offset(w * 0.27f, h * 0.58f), Offset(w * 0.59f, h * 0.58f), strokeWidth = lineStroke, cap = StrokeCap.Round)
    drawLine(cutout.copy(alpha = 0.74f), Offset(w * 0.27f, h * 0.71f), Offset(w * 0.46f, h * 0.71f), strokeWidth = lineStroke, cap = StrokeCap.Round)
}

/** 19. 精雕「Linux 终端与代码」：带窗口控制圆点的立体顶栏 + 接触阴影 + 控制台主体 + `>_` 提示符。 */
private fun DrawScope.drawTerminalCode(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    drawRoundRect(
        color = secondary,
        topLeft = Offset(w * 0.12f, h * 0.14f),
        size = Size(w * 0.76f, h * 0.26f),
        cornerRadius = CornerRadius(w * 0.11f),
    )
    // 窗口顶栏两颗微控圆点
    drawCircle(color = cutout.copy(alpha = 0.65f), radius = w * 0.024f, center = Offset(w * 0.22f, h * 0.21f))
    drawCircle(color = cutout.copy(alpha = 0.45f), radius = w * 0.024f, center = Offset(w * 0.30f, h * 0.21f))

    val bodyCr = CornerRadius(w * 0.125f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.12f, h * 0.295f),
        size = Size(w * 0.76f, h * 0.57f),
        cornerRadius = bodyCr,
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.12f, h * 0.27f),
        size = Size(w * 0.76f, h * 0.57f),
        cornerRadius = bodyCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.12f, h * 0.27f),
        size = Size(w * 0.76f, h * 0.57f),
        cornerRadius = bodyCr,
        style = Stroke(width = w * 0.022f),
    )
    val chevron = Path().apply {
        moveTo(w * 0.27f, h * 0.46f)
        lineTo(w * 0.40f, h * 0.56f)
        lineTo(w * 0.27f, h * 0.66f)
    }
    drawPath(
        path = chevron,
        color = cutout.copy(alpha = 0.96f),
        style = Stroke(width = w * 0.068f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawLine(
        color = cutout.copy(alpha = 0.92f),
        start = Offset(w * 0.48f, h * 0.66f),
        end = Offset(w * 0.68f, h * 0.66f),
        strokeWidth = w * 0.068f,
        cap = StrokeCap.Round,
    )
}

/** 20. 精雕「本地与云端模型芯片」：对称圆头金手指引脚 + 立体封装基板 + 双层算力晶核。 */
private fun DrawScope.drawChipModel(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val pinW = w * 0.078f
    for (offset in listOf(0.35f, 0.65f)) {
        drawLine(secondary, Offset(w * offset, h * 0.09f), Offset(w * offset, h * 0.91f), strokeWidth = pinW, cap = StrokeCap.Round)
        drawLine(secondary, Offset(w * 0.09f, h * offset), Offset(w * 0.91f, h * offset), strokeWidth = pinW, cap = StrokeCap.Round)
    }
    val pkgCr = CornerRadius(w * 0.145f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.21f, h * 0.235f),
        size = Size(w * 0.58f, h * 0.58f),
        cornerRadius = pkgCr,
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.21f, h * 0.21f),
        size = Size(w * 0.58f, h * 0.58f),
        cornerRadius = pkgCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.21f, h * 0.21f),
        size = Size(w * 0.58f, h * 0.58f),
        cornerRadius = pkgCr,
        style = Stroke(width = w * 0.022f),
    )
    drawRoundRect(
        color = cutout.copy(alpha = 0.92f),
        topLeft = Offset(w * 0.36f, h * 0.36f),
        size = Size(w * 0.28f, h * 0.28f),
        cornerRadius = CornerRadius(w * 0.07f),
    )
    drawRoundRect(
        color = mid,
        topLeft = Offset(w * 0.42f, h * 0.42f),
        size = Size(w * 0.16f, h * 0.16f),
        cornerRadius = CornerRadius(w * 0.04f),
    )
}

/** 21. 精雕「搜索与运行统计」：光学玻璃镜片 + 镜面反光眉弧 + 立体镜框与握柄。 */
private fun DrawScope.drawSearchAnalytics(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    val cx = w * 0.43f
    val cy = h * 0.43f
    val r = w * 0.265f
    drawCircle(color = secondary, radius = r * 0.80f, center = Offset(cx, cy))
    // 镜片左上高光反光弧
    drawArc(
        color = Color.White.copy(alpha = 0.55f),
        startAngle = -155f,
        sweepAngle = 65f,
        useCenter = false,
        topLeft = Offset(cx - r * 0.56f, cy - r * 0.56f),
        size = Size(r * 1.12f, r * 1.12f),
        style = Stroke(width = w * 0.045f, cap = StrokeCap.Round),
    )
    // 握柄连接套环与手柄
    drawLine(
        color = mid,
        start = Offset(cx + r * 0.68f, cy + r * 0.68f),
        end = Offset(w * 0.85f, h * 0.85f),
        strokeWidth = w * 0.125f,
        cap = StrokeCap.Round,
    )
    drawLine(
        brush = primary,
        start = Offset(cx + r * 0.72f, cy + r * 0.72f),
        end = Offset(w * 0.85f, h * 0.85f),
        strokeWidth = w * 0.102f,
        cap = StrokeCap.Round,
    )
    drawCircle(color = shadow, radius = r, center = Offset(cx, cy + h * 0.02f), style = Stroke(width = w * 0.095f))
    drawCircle(brush = primary, radius = r, center = Offset(cx, cy), style = Stroke(width = w * 0.095f))
    drawCircle(brush = rim, radius = r, center = Offset(cx, cy), style = Stroke(width = w * 0.02f))
}

/** 22. 精雕「SOS 与风险告警」：外围柔光胶囊环 + 接触阴影 + 饱满胶囊主盾 + 感叹号。 */
private fun DrawScope.drawWarningSos(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    drawRoundRect(
        color = secondary,
        topLeft = Offset(w * 0.08f, h * 0.21f),
        size = Size(w * 0.84f, h * 0.58f),
        cornerRadius = CornerRadius(w * 0.29f),
    )
    val innerCr = CornerRadius(w * 0.23f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.16f, h * 0.295f),
        size = Size(w * 0.68f, h * 0.45f),
        cornerRadius = innerCr,
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.16f, h * 0.275f),
        size = Size(w * 0.68f, h * 0.45f),
        cornerRadius = innerCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.16f, h * 0.275f),
        size = Size(w * 0.68f, h * 0.45f),
        cornerRadius = innerCr,
        style = Stroke(width = w * 0.022f),
    )
    drawLine(
        color = cutout.copy(alpha = 0.96f),
        start = Offset(w * 0.50f, h * 0.38f),
        end = Offset(w * 0.50f, h * 0.525f),
        strokeWidth = w * 0.074f,
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = cutout.copy(alpha = 0.96f),
        radius = w * 0.040f,
        center = Offset(w * 0.50f, h * 0.62f),
    )
}

/** 23. 精雕「设置与精调滑杆」：双层圆角滑槽 + 进度填充轨 + 带立体投影的双圆旋钮。 */
private fun DrawScope.drawSlidersSettings(
    w: Float,
    h: Float,
    primary: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    val trackW = w * 0.088f
    // 上轨
    drawLine(secondary, Offset(w * 0.15f, h * 0.33f), Offset(w * 0.85f, h * 0.33f), strokeWidth = trackW, cap = StrokeCap.Round)
    drawLine(primary, Offset(w * 0.15f, h * 0.33f), Offset(w * 0.63f, h * 0.33f), strokeWidth = trackW, cap = StrokeCap.Round)
    drawCircle(color = shadow, radius = w * 0.125f, center = Offset(w * 0.63f, h * 0.352f))
    drawCircle(brush = primary, radius = w * 0.12f, center = Offset(w * 0.63f, h * 0.33f))
    drawCircle(color = cutout.copy(alpha = 0.94f), radius = w * 0.048f, center = Offset(w * 0.63f, h * 0.33f))

    // 下轨
    drawLine(secondary, Offset(w * 0.15f, h * 0.67f), Offset(w * 0.85f, h * 0.67f), strokeWidth = trackW, cap = StrokeCap.Round)
    drawLine(mid, Offset(w * 0.37f, h * 0.67f), Offset(w * 0.85f, h * 0.67f), strokeWidth = trackW, cap = StrokeCap.Round)
    drawCircle(color = shadow, radius = w * 0.125f, center = Offset(w * 0.37f, h * 0.692f))
    drawCircle(brush = primary, radius = w * 0.12f, center = Offset(w * 0.37f, h * 0.67f))
    drawCircle(color = cutout.copy(alpha = 0.94f), radius = w * 0.048f, center = Offset(w * 0.37f, h * 0.67f))
}

/** 24. 精雕「云端服务与备份」：后置双团副云 + 接触阴影 + 饱满三次贝塞尔前景主云朵。 */
private fun DrawScope.drawCloudBackup(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
) {
    // 后景副云团
    drawCircle(color = secondary, radius = w * 0.19f, center = Offset(w * 0.70f, h * 0.37f))
    drawCircle(color = mid.copy(alpha = mid.alpha * 0.75f), radius = w * 0.14f, center = Offset(w * 0.25f, h * 0.42f))

    val cloud = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(w * 0.13f, h * 0.46f, w * 0.85f, h * 0.77f),
                cornerRadius = CornerRadius(w * 0.16f),
            ),
        )
        addOval(Rect(w * 0.23f, h * 0.26f, w * 0.65f, h * 0.68f))
        addOval(Rect(w * 0.48f, h * 0.36f, w * 0.80f, h * 0.68f))
    }
    withTransform({ translate(left = 0f, top = h * 0.024f) }) {
        drawPath(cloud, color = shadow)
    }
    drawPath(cloud, brush = primary)
    drawPath(cloud, brush = rim, style = Stroke(width = w * 0.02f))
}

/** 25. 精雕「工作区与文件夹」：S 曲线耳片后背板 + 夹层露出白色文稿纸 + 前景立体文件夹袋。 */
private fun DrawScope.drawFolderProject(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    mid: Color,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    // 后层带 S 曲线平滑过渡的文件夹背板
    val backTab = Path().apply {
        moveTo(w * 0.13f, h * 0.45f)
        lineTo(w * 0.13f, h * 0.24f)
        quadraticTo(w * 0.13f, h * 0.17f, w * 0.20f, h * 0.17f)
        lineTo(w * 0.39f, h * 0.17f)
        cubicTo(w * 0.44f, h * 0.17f, w * 0.46f, h * 0.24f, w * 0.52f, h * 0.24f)
        lineTo(w * 0.78f, h * 0.24f)
        quadraticTo(w * 0.85f, h * 0.24f, w * 0.85f, h * 0.31f)
        lineTo(w * 0.85f, h * 0.45f)
        close()
    }
    drawPath(backTab, color = secondary)

    // 夹层微露出的文稿纸片
    drawRoundRect(
        color = cutout.copy(alpha = 0.86f),
        topLeft = Offset(w * 0.20f, h * 0.26f),
        size = Size(w * 0.60f, h * 0.16f),
        cornerRadius = CornerRadius(w * 0.05f),
    )
    drawLine(
        color = mid.copy(alpha = 0.55f),
        start = Offset(w * 0.27f, h * 0.31f),
        end = Offset(w * 0.58f, h * 0.31f),
        strokeWidth = w * 0.032f,
        cap = StrokeCap.Round,
    )

    // 前景立体文件夹主袋
    val pocketCr = CornerRadius(w * 0.135f)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(w * 0.11f, h * 0.355f),
        size = Size(w * 0.78f, h * 0.49f),
        cornerRadius = pocketCr,
    )
    drawRoundRect(
        brush = primary,
        topLeft = Offset(w * 0.11f, h * 0.33f),
        size = Size(w * 0.78f, h * 0.49f),
        cornerRadius = pocketCr,
    )
    drawRoundRect(
        brush = rim,
        topLeft = Offset(w * 0.11f, h * 0.33f),
        size = Size(w * 0.78f, h * 0.49f),
        cornerRadius = pocketCr,
        style = Stroke(width = w * 0.024f),
    )
}

/** 26. 精雕「会话与消息」：右上带尾角副气泡 + 接触阴影 + 前景圆润带尾角主气泡 + 3 颗呼吸圆点。 */
private fun DrawScope.drawChatMessage(
    w: Float,
    h: Float,
    primary: Brush,
    rim: Brush,
    secondary: Color,
    shadow: Color,
    cutout: Color,
) {
    // 后层副对话气泡（带右下微尾角）
    drawRoundRect(
        color = secondary,
        topLeft = Offset(w * 0.34f, h * 0.13f),
        size = Size(w * 0.54f, h * 0.43f),
        cornerRadius = CornerRadius(w * 0.145f),
    )
    val backTail = Path().apply {
        moveTo(w * 0.72f, h * 0.52f)
        lineTo(w * 0.85f, h * 0.63f)
        lineTo(w * 0.82f, h * 0.48f)
        close()
    }
    drawPath(backTail, color = secondary)

    // 前景主对话气泡（带左下流线尾角与接触阴影）
    val mainCr = CornerRadius(w * 0.165f)
    val frontTail = Path().apply {
        moveTo(w * 0.26f, h * 0.74f)
        cubicTo(w * 0.21f, h * 0.82f, w * 0.15f, h * 0.86f, w * 0.13f, h * 0.86f)
        cubicTo(w * 0.14f, h * 0.79f, w * 0.16f, h * 0.73f, w * 0.18f, h * 0.68f)
        close()
    }
    withTransform({ translate(left = 0f, top = h * 0.025f) }) {
        drawRoundRect(color = shadow, topLeft = Offset(w * 0.11f, h * 0.28f), size = Size(w * 0.63f, h * 0.49f), cornerRadius = mainCr)
        drawPath(frontTail, color = shadow)
    }
    drawRoundRect(brush = primary, topLeft = Offset(w * 0.11f, h * 0.28f), size = Size(w * 0.63f, h * 0.49f), cornerRadius = mainCr)
    drawPath(frontTail, brush = primary)
    drawRoundRect(brush = rim, topLeft = Offset(w * 0.11f, h * 0.28f), size = Size(w * 0.63f, h * 0.49f), cornerRadius = mainCr, style = Stroke(width = w * 0.022f))

    for (x in listOf(0.29f, 0.425f, 0.56f)) {
        drawCircle(color = cutout.copy(alpha = 0.94f), radius = w * 0.038f, center = Offset(w * x, h * 0.525f))
    }
}
