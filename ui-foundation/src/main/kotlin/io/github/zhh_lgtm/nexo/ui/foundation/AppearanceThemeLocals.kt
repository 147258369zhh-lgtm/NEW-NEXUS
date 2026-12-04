package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Density
import io.github.zhh_lgtm.nexo.application.api.AppearanceSettings
import io.github.zhh_lgtm.nexo.application.api.AppearanceTopBarBlurStyle
import io.github.zhh_lgtm.nexo.application.api.PresentationProfileResolver

val LocalAppearanceSettings = staticCompositionLocalOf { AppearanceSettings() }
val LocalBlurEnabled = staticCompositionLocalOf { true }
val LocalTopBarBlurStyle = staticCompositionLocalOf { AppearanceTopBarBlurStyle.GAUSSIAN }
val LocalPlatformDensity = staticCompositionLocalOf<Density?> { null }
val LocalAppearanceLivePreviewSetter = staticCompositionLocalOf<((AppearanceSettings?) -> Unit)?> { null }
val LocalNexoPresentationProfile = staticCompositionLocalOf {
    PresentationProfileResolver.forSkin("classic")
}
