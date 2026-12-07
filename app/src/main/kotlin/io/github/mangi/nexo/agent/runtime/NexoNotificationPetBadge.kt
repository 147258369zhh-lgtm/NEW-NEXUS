package io.github.mangi.nexo.agent.runtime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.annotation.DrawableRes
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.overlay.AgentOverlayStatus
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Notification-layer pet mood palette decoupled from Compose UI so runtime services and
 * approval notifiers can render crisp, luminous circular frosted medallions for every state.
 */
internal enum class NotificationPetMood(
    val assetPath: String,
    @param:DrawableRes val fallbackDrawableRes: Int,
    val innerColor: Int,
    val outerColor: Int,
    val ringAccentColor: Int,
) {
    WORKING(
        assetPath = "pet/pet_working.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_working,
        innerColor = 0xFFEEF6FF.toInt(),
        outerColor = 0xFFCBE3FF.toInt(),
        ringAccentColor = 0xFF3482FF.toInt(),
    ),
    THINKING(
        assetPath = "pet/pet_thinking.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_working,
        innerColor = 0xFFF0F4FF.toInt(),
        outerColor = 0xFFD2DFFF.toInt(),
        ringAccentColor = 0xFF5B7CFA.toInt(),
    ),
    APPROVAL(
        assetPath = "pet/pet_approval.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_approval,
        innerColor = 0xFFFFF6E6.toInt(),
        outerColor = 0xFFFFE0B2.toInt(),
        ringAccentColor = 0xFFF59E0B.toInt(),
    ),
    ERROR(
        assetPath = "pet/pet_error.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_error,
        innerColor = 0xFFFFECEF.toInt(),
        outerColor = 0xFFFFD0D8.toInt(),
        ringAccentColor = 0xFFE53935.toInt(),
    ),
    IDLE(
        assetPath = "pet/pet_idle.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_idle,
        innerColor = 0xFFECFAF2.toInt(),
        outerColor = 0xFFC9EED9.toInt(),
        ringAccentColor = 0xFF10B981.toInt(),
    ),
    SUCCESS(
        assetPath = "pet/pet_success.webp",
        fallbackDrawableRes = R.drawable.pet_avatar_idle,
        innerColor = 0xFFE9FBF2.toInt(),
        outerColor = 0xFFC2F0D8.toInt(),
        ringAccentColor = 0xFF10B981.toInt(),
    ),
}

/**
 * Renders and caches luminous circular frosted pastel medallion Bitmaps for Android
 * notification `largeIcon` (192x192) and Android 16 `ProgressStyle` tracker icons (64x64).
 *
 * Eliminates ColorOS / Android 16 opaque black-tile compositing ("大黑块") that occurs when
 * raw un-backed transparent RGBA PNG drawables are passed directly to `Notification.Builder`.
 */
internal object NexoNotificationPetBadge {
    const val LARGE_BADGE_PX = 192
    const val TRACKER_BADGE_PX = 64

    private val badgeCache = ConcurrentHashMap<String, Bitmap>()

    fun moodForOverlayStatus(status: AgentOverlayStatus?): NotificationPetMood = when (status) {
        AgentOverlayStatus.Reasoning -> NotificationPetMood.THINKING
        is AgentOverlayStatus.RunningTool,
        is AgentOverlayStatus.HostedToolRunning,
        AgentOverlayStatus.GeneratingAnswer,
        AgentOverlayStatus.Continuing,
        -> NotificationPetMood.WORKING
        AgentOverlayStatus.WaitingAccessibility,
        AgentOverlayStatus.Paused,
        -> NotificationPetMood.APPROVAL
        AgentOverlayStatus.RunFailed -> NotificationPetMood.ERROR
        else -> NotificationPetMood.IDLE
    }

    fun moodForApproval(isRedLine: Boolean): NotificationPetMood =
        if (isRedLine) NotificationPetMood.ERROR else NotificationPetMood.APPROVAL

    fun renderLargeBadge(context: Context, mood: NotificationPetMood): Bitmap =
        cachedBadge(context, mood, LARGE_BADGE_PX, isTracker = false)

    fun renderTrackerBadge(context: Context, mood: NotificationPetMood): Bitmap =
        cachedBadge(context, mood, TRACKER_BADGE_PX, isTracker = true)

    internal fun clearCacheForTests() {
        badgeCache.clear()
    }

    private fun cachedBadge(
        context: Context,
        mood: NotificationPetMood,
        sizePx: Int,
        isTracker: Boolean,
    ): Bitmap {
        val key = "${mood.name}:$sizePx:${if (isTracker) "tracker" else "large"}"
        badgeCache[key]?.takeIf { !it.isRecycled }?.let { return it }
        val appContext = context.applicationContext ?: context
        val source = decodePetPortrait(appContext, mood, targetPx = (sizePx * 1.4f).roundToInt())
        val rendered = renderBadgeBitmap(source = source, mood = mood, sizePx = sizePx, isTracker = isTracker)
        badgeCache[key] = rendered
        return rendered
    }

    internal fun renderBadgeBitmap(
        source: Bitmap?,
        mood: NotificationPetMood,
        sizePx: Int,
        isTracker: Boolean,
    ): Bitmap {
        val safeSize = sizePx.coerceAtLeast(16)
        val output = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.TRANSPARENT)

        val cx = safeSize / 2f
        val cy = safeSize / 2f
        val radius = safeSize * 0.485f
        val outerRingWidth = (safeSize * (if (isTracker) 0.045f else 0.028f)).coerceAtLeast(1.5f)
        val innerRimWidth = (safeSize * (if (isTracker) 0.036f else 0.024f)).coerceAtLeast(1.2f)
        val clipRadius = (radius - outerRingWidth * 0.5f).coerceAtLeast(4f)

        // 1. Luminous pastel radial medallion backdrop (bright & clean in both Light and Dark shade)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = RadialGradient(
                cx,
                cy - radius * 0.14f,
                radius * 1.15f,
                intArrayOf(Color.WHITE, mood.innerColor, mood.outerColor),
                floatArrayOf(0f, 0.36f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, radius, fillPaint)

        // 2. Circularly clipped pet portrait focused slightly upward on face + rainbow glass tail
        val clipPath = Path().apply {
            addCircle(cx, cy, clipRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Subtle upper frosted-glass sheen
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                cx,
                cy - radius,
                cx,
                cy + radius * 0.15f,
                0x66FFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, clipRadius, sheenPaint)

        if (source != null && !source.isRecycled && source.width > 0 && source.height > 0) {
            val zoom = if (isTracker) 1.32f else 1.24f
            val targetSpan = safeSize * zoom
            val scale = targetSpan / maxOf(source.width, source.height).toFloat()
            val drawW = source.width * scale
            val drawH = source.height * scale
            val left = cx - drawW / 2f
            val top = cy - drawH / 2f + safeSize * (if (isTracker) 0.01f else 0.015f)
            val srcRect = Rect(0, 0, source.width, source.height)
            val dstRect = RectF(left, top, left + drawW, top + drawH)
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, srcRect, dstRect, bitmapPaint)
        }
        canvas.restore()

        // 3. Crisp inner white glass rim + outer subtle mood accent ring
        val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = innerRimWidth
            color = 0xD9FFFFFF.toInt()
        }
        canvas.drawCircle(
            cx,
            cy,
            (radius - outerRingWidth - innerRimWidth * 0.35f).coerceAtLeast(2f),
            innerRimPaint,
        )

        val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = outerRingWidth
            color = withAlpha(mood.ringAccentColor, if (isTracker) 0x7A else 0x58)
        }
        canvas.drawCircle(
            cx,
            cy,
            (radius - outerRingWidth * 0.5f).coerceAtLeast(2f),
            outerRingPaint,
        )

        return output
    }

    private fun decodePetPortrait(
        appContext: Context,
        mood: NotificationPetMood,
        targetPx: Int,
    ): Bitmap? {
        val clampedPx = targetPx.coerceIn(64, 320)
        val fromAsset = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(appContext.assets, mood.assetPath)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSize(clampedPx, clampedPx)
                }
            } else {
                appContext.assets.open(mood.assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        }.getOrNull()
        if (fromAsset != null) return fromAsset

        return runCatching {
            BitmapFactory.decodeResource(appContext.resources, mood.fallbackDrawableRes)
        }.getOrNull()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
}
