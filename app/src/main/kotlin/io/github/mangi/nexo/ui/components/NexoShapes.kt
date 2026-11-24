package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全软件统一的硬件加速连续圆角工厂：
 * 返回 [CornerBasedShape]（[RoundedCornerShape]）而非裸 [Shape]，以便 Miuix `BloomStroke` 高光
 * 准确读取真实四角弧度而不是退化为 `minDimension / 2` 椭圆形，彻底杜绝“方框套椭圆弧度”失真。
 */
internal fun NexoSmoothShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
): CornerBasedShape = RoundedCornerShape(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart,
)

internal fun smoothShape(radius: Dp): CornerBasedShape = RoundedCornerShape(radius)

internal object NexoShapes {
    val control = smoothShape(18.dp)
    val input = smoothShape(26.dp)
    val button = smoothShape(22.dp)
    val card = smoothShape(24.dp)
    val section = smoothShape(30.dp)
    val overlay = smoothShape(34.dp)
    val pill = smoothShape(999.dp)
}
