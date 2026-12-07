package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val WALLPAPER_PRESET_SCHEME = "preset://"

@Immutable
internal data class GalleryWallpaperPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val lightBase: List<Color>,
    val lightWashA: Color,
    val lightWashB: Color,
    val darkBase: List<Color>,
    val darkWashA: Color,
    val darkWashB: Color,
) {
    val uri: String get() = "$WALLPAPER_PRESET_SCHEME$id"
}

/**
 * Curated gallery-grade static wallpapers designed for long reading sessions and
 * authentic Liquid Glass refraction: restrained low-saturation tonal elegance,
 * soft multi-point atmospheric depth, and automatic light/dark harmony.
 */
internal val GalleryWallpaperPresets: List<GalleryWallpaperPreset> = listOf(
    GalleryWallpaperPreset(
        id = "morning_mist",
        title = "晨雾青岚",
        subtitle = "清雅青瓷 · 通透耐看",
        lightBase = listOf(Color(0xFFF3F6F8), Color(0xFFE9F0F3), Color(0xFFF5F6F4)),
        lightWashA = Color(0xFFB8D4DC).copy(alpha = 0.42f),
        lightWashB = Color(0xFFD5E1D8).copy(alpha = 0.36f),
        darkBase = listOf(Color(0xFF0E1419), Color(0xFF131D24), Color(0xFF0D1216)),
        darkWashA = Color(0xFF2B5868).copy(alpha = 0.34f),
        darkWashB = Color(0xFF284847).copy(alpha = 0.28f),
    ),
    GalleryWallpaperPreset(
        id = "warm_porcelain",
        title = "暖瓷流沙",
        subtitle = "美术馆象牙 · 温润舒目",
        lightBase = listOf(Color(0xFFF8F5F0), Color(0xFFF2ECE3), Color(0xFFF7F4EE)),
        lightWashA = Color(0xFFE6D5BE).copy(alpha = 0.42f),
        lightWashB = Color(0xFFDCD3C8).copy(alpha = 0.34f),
        darkBase = listOf(Color(0xFF151311), Color(0xFF1E1A16), Color(0xFF12100E)),
        darkWashA = Color(0xFF5D4834).copy(alpha = 0.32f),
        darkWashB = Color(0xFF3E352D).copy(alpha = 0.26f),
    ),
    GalleryWallpaperPreset(
        id = "morandi_cloud",
        title = "莫兰迪云霞",
        subtitle = "暮雾藕粉 · 柔和克制",
        lightBase = listOf(Color(0xFFF6F2F4), Color(0xFFEEE8EE), Color(0xFFF4F1F0)),
        lightWashA = Color(0xFFDFC4CE).copy(alpha = 0.40f),
        lightWashB = Color(0xFFC9CBE0).copy(alpha = 0.36f),
        darkBase = listOf(Color(0xFF151117), Color(0xFF1E1822), Color(0xFF131015)),
        darkWashA = Color(0xFF5F3A4D).copy(alpha = 0.32f),
        darkWashB = Color(0xFF3A3C63).copy(alpha = 0.30f),
    ),
    GalleryWallpaperPreset(
        id = "pine_ink",
        title = "松烟黛蓝",
        subtitle = "水墨远山 · 静谧沉稳",
        lightBase = listOf(Color(0xFFEEF2F7), Color(0xFFE4EBF4), Color(0xFFF0F2F6)),
        lightWashA = Color(0xFFAEBED8).copy(alpha = 0.44f),
        lightWashB = Color(0xFFC0CBD6).copy(alpha = 0.34f),
        darkBase = listOf(Color(0xFF0C1018), Color(0xFF131B2A), Color(0xFF0B0E15)),
        darkWashA = Color(0xFF2C446E).copy(alpha = 0.38f),
        darkWashB = Color(0xFF21334A).copy(alpha = 0.30f),
    ),
    GalleryWallpaperPreset(
        id = "celadon_silk",
        title = "天青素绢",
        subtitle = "汝窑薄釉 · 典雅清宁",
        lightBase = listOf(Color(0xFFF1F5F3), Color(0xFFE7EFEA), Color(0xFFF4F6F2)),
        lightWashA = Color(0xFFBDD5C8).copy(alpha = 0.42f),
        lightWashB = Color(0xFFC6D8DD).copy(alpha = 0.34f),
        darkBase = listOf(Color(0xFF0E1513), Color(0xFF14201C), Color(0xFF0C1210)),
        darkWashA = Color(0xFF2B5446).copy(alpha = 0.34f),
        darkWashB = Color(0xFF24434B).copy(alpha = 0.28f),
    ),
    GalleryWallpaperPreset(
        id = "obsidian_velvet",
        title = "极夜丝绒",
        subtitle = "曜石微光 · 玻璃绝配",
        lightBase = listOf(Color(0xFFEBEFF5), Color(0xFFDFE5EE), Color(0xFFEAECEF)),
        lightWashA = Color(0xFFADB8CE).copy(alpha = 0.46f),
        lightWashB = Color(0xFFC2BDD4).copy(alpha = 0.36f),
        darkBase = listOf(Color(0xFF090B10), Color(0xFF111520), Color(0xFF0A0C12)),
        darkWashA = Color(0xFF333E5C).copy(alpha = 0.36f),
        darkWashB = Color(0xFF3D3054).copy(alpha = 0.28f),
    ),
)

internal fun findGalleryWallpaperPreset(uri: String?): GalleryWallpaperPreset? {
    val raw = uri?.trim().orEmpty()
    if (!raw.startsWith(WALLPAPER_PRESET_SCHEME)) return null
    val id = raw.removePrefix(WALLPAPER_PRESET_SCHEME)
    return GalleryWallpaperPresets.firstOrNull { it.id.equals(id, ignoreCase = true) }
}

@Composable
internal fun GalleryPresetWallpaperCanvas(
    preset: GalleryWallpaperPreset,
    blurDp: Float,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val drawMod = remember(preset, dark) {
        val base = if (dark) preset.darkBase else preset.lightBase
        val washA = if (dark) preset.darkWashA else preset.lightWashA
        val washB = if (dark) preset.darkWashB else preset.lightWashB
        val highlight = if (dark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.42f)
        Modifier.drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val linear = Brush.linearGradient(
                colors = base,
                start = Offset(0f, 0f),
                end = Offset(w * 0.85f, h),
            )
            val radialA = Brush.radialGradient(
                colors = listOf(washA, Color.Transparent),
                center = Offset(w * 0.18f, h * 0.22f),
                radius = size.maxDimension * 0.72f,
            )
            val radialB = Brush.radialGradient(
                colors = listOf(washB, Color.Transparent),
                center = Offset(w * 0.84f, h * 0.74f),
                radius = size.maxDimension * 0.68f,
            )
            val radialHighlight = Brush.radialGradient(
                colors = listOf(highlight, Color.Transparent),
                center = Offset(w * 0.52f, h * 0.10f),
                radius = size.maxDimension * 0.55f,
            )
            onDrawBehind {
                drawRect(brush = linear)
                drawRect(brush = radialA)
                drawRect(brush = radialB)
                drawRect(brush = radialHighlight)
            }
        }
    }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .then(if (blurDp > 0.25f) Modifier.blur(blurDp.dp) else Modifier)
            .then(drawMod),
    )
}
