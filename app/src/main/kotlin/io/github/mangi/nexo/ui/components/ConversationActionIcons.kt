package io.github.mangi.nexo.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 对话输入栏专属高精度微雕矢量图标集：
 * 统一 24x24 视口、圆润端帽与黄金几何留白，配合 Q 弹旋转与形变动画使用。
 */
internal object ConversationActionIcons {
    /** 附件与工具：利落均衡的圆角十字，展开菜单时可丝滑旋转 45° 化作关闭叉号。 */
    val AttachAndTools = icon("AttachAndTools", strokeWidth = 2.05f) {
        moveTo(12f, 5.4f)
        lineTo(12f, 18.6f)
        moveTo(5.4f, 12f)
        lineTo(18.6f, 12f)
    }

    /** 会话控制：双轨对称精密推子。 */
    val Controls = icon("ConversationControls", strokeWidth = 1.9f) {
        moveTo(4.2f, 8f)
        lineTo(7.8f, 8f)
        moveTo(12.6f, 8f)
        lineTo(19.8f, 8f)
        moveTo(10.2f, 5.7f)
        curveTo(11.47f, 5.7f, 12.5f, 6.73f, 12.5f, 8f)
        curveTo(12.5f, 9.27f, 11.47f, 10.3f, 10.2f, 10.3f)
        curveTo(8.93f, 10.3f, 7.9f, 9.27f, 7.9f, 8f)
        curveTo(7.9f, 6.73f, 8.93f, 5.7f, 10.2f, 5.7f)
        close()

        moveTo(4.2f, 16f)
        lineTo(11.4f, 16f)
        moveTo(16.2f, 16f)
        lineTo(19.8f, 16f)
        moveTo(13.8f, 13.7f)
        curveTo(15.07f, 13.7f, 16.1f, 14.73f, 16.1f, 16f)
        curveTo(16.1f, 17.27f, 15.07f, 18.3f, 13.8f, 18.3f)
        curveTo(12.53f, 18.3f, 11.5f, 17.27f, 11.5f, 16f)
        curveTo(11.5f, 14.73f, 12.53f, 13.7f, 13.8f, 13.7f)
        close()
    }

    /** 上下文压缩：上下向心聚拢箭头。 */
    val CompactContext = icon("CompactContext", strokeWidth = 1.85f) {
        moveTo(5.5f, 12f)
        lineTo(18.5f, 12f)
        moveTo(8.8f, 5.2f)
        lineTo(12f, 8.6f)
        lineTo(15.2f, 5.2f)
        moveTo(8.8f, 18.8f)
        lineTo(12f, 15.4f)
        lineTo(15.2f, 18.8f)
    }

    /** 新建对话：圆融气泡嵌微雕加号与右上星芒点缀。 */
    val NewChat = icon("NewConversation", strokeWidth = 1.9f) {
        moveTo(14.6f, 4.6f)
        lineTo(7.6f, 4.6f)
        quadTo(4.2f, 4.6f, 4.2f, 8.0f)
        lineTo(4.2f, 13.8f)
        quadTo(4.2f, 16.8f, 6.8f, 17.1f)
        lineTo(6.2f, 19.9f)
        lineTo(10.2f, 17.2f)
        lineTo(16.4f, 17.2f)
        quadTo(19.8f, 17.2f, 19.8f, 13.8f)
        lineTo(19.8f, 9.8f)

        moveTo(9.4f, 10.9f)
        lineTo(14.2f, 10.9f)
        moveTo(11.8f, 8.5f)
        lineTo(11.8f, 13.3f)

        moveTo(18.2f, 3.8f)
        lineTo(18.2f, 7.4f)
        moveTo(16.4f, 5.6f)
        lineTo(20.0f, 5.6f)
    }

    /** 破风发送上箭头。 */
    val SendArrow = icon("SendArrow", strokeWidth = 2.25f) {
        moveTo(12f, 18.5f)
        lineTo(12f, 5.8f)
        moveTo(6.6f, 11.0f)
        lineTo(12f, 5.5f)
        lineTo(17.4f, 11.0f)
    }

    /** 录音棚电容麦克风。 */
    val StudioMic = icon("StudioMic", strokeWidth = 1.9f) {
        moveTo(12f, 3.8f)
        quadTo(14.8f, 3.8f, 14.8f, 6.6f)
        lineTo(14.8f, 11.2f)
        quadTo(14.8f, 14.0f, 12f, 14.0f)
        quadTo(9.2f, 14.0f, 9.2f, 11.2f)
        lineTo(9.2f, 6.6f)
        quadTo(9.2f, 3.8f, 12f, 3.8f)
        close()

        moveTo(6.2f, 11.0f)
        quadTo(6.2f, 16.8f, 12f, 16.8f)
        quadTo(17.8f, 16.8f, 17.8f, 11.0f)
        moveTo(12f, 16.8f)
        lineTo(12f, 20.2f)
        moveTo(9.0f, 20.2f)
        lineTo(15.0f, 20.2f)
    }

    private fun icon(
        name: String,
        strokeWidth: Float = 1.85f,
        geometry: PathBuilder.() -> Unit,
    ) = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = geometry,
    ).build()
}
