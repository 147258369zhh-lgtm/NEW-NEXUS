package io.github.mangi.nexo.ui.components

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 无限循环视觉动画（脉冲、骨架扫光、输入等待圆点等）的统一前台门控：
 * 仅在 Activity/页面处于 `RESUMED` 前台可见态且系统未关闭动画缩放时激活帧时钟，
 * 避免后台挂起执行长任务时持续产生无效 UI 渲染唤醒。
 */
@Composable
fun rememberIsForegroundAnimationActive(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val animatorEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }
    return foregroundAnimationActive(resumed, animatorEnabled)
}

internal fun foregroundAnimationActive(resumed: Boolean, animatorEnabled: Boolean): Boolean =
    resumed && animatorEnabled
