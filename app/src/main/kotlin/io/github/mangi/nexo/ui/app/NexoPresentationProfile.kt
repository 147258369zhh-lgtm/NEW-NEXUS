package io.github.mangi.nexo.ui.app

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.zhh_lgtm.nexo.application.api.PresentationProfileResolver

internal val LocalNexoPresentationProfile = staticCompositionLocalOf {
    PresentationProfileResolver.forSkin("classic")
}
