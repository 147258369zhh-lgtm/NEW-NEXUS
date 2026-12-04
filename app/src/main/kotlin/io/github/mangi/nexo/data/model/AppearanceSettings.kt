package io.github.mangi.nexo.data.model

const val MIN_INTERFACE_SCALE = io.github.zhh_lgtm.nexo.application.api.MIN_INTERFACE_SCALE
const val MAX_INTERFACE_SCALE = io.github.zhh_lgtm.nexo.application.api.MAX_INTERFACE_SCALE
const val DEFAULT_INTERFACE_SCALE = io.github.zhh_lgtm.nexo.application.api.DEFAULT_INTERFACE_SCALE

typealias AppearanceSettings = io.github.zhh_lgtm.nexo.application.api.AppearanceSettings
typealias AppearanceCanvasTint = io.github.zhh_lgtm.nexo.application.api.AppearanceCanvasTint
typealias AppearanceIconStyle = io.github.zhh_lgtm.nexo.application.api.AppearanceIconStyle
typealias AppearanceDividerInset = io.github.zhh_lgtm.nexo.application.api.AppearanceDividerInset
typealias AppearanceHapticStrength = io.github.zhh_lgtm.nexo.application.api.AppearanceHapticStrength
typealias AppearancePerformanceMode = io.github.zhh_lgtm.nexo.application.api.AppearancePerformanceMode
typealias AppearanceFontFamily = io.github.zhh_lgtm.nexo.application.api.AppearanceFontFamily
typealias AppearanceSkin = io.github.zhh_lgtm.nexo.application.api.AppearanceSkin
typealias AppearanceGlassStyle = io.github.zhh_lgtm.nexo.application.api.AppearanceGlassStyle
typealias AppearanceThemeMode = io.github.zhh_lgtm.nexo.application.api.AppearanceThemeMode
typealias AppearancePaletteStyle = io.github.zhh_lgtm.nexo.application.api.AppearancePaletteStyle
typealias AppearanceAccentColor = io.github.zhh_lgtm.nexo.application.api.AppearanceAccentColor
typealias AppearanceTopBarBlurStyle = io.github.zhh_lgtm.nexo.application.api.AppearanceTopBarBlurStyle

fun normalizeInterfaceScale(value: Float): Float =
    io.github.zhh_lgtm.nexo.application.api.normalizeInterfaceScale(value)
