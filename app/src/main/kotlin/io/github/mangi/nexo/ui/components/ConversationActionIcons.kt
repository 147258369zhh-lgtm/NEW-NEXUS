package io.github.mangi.nexo.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** One shared visual weight and rounded line treatment for the fixed composer buttons. */
internal object ConversationActionIcons {
    val AttachAndTools = icon("AttachAndTools") {
        moveTo(4.2f, 13f); lineTo(6.7f, 13f); lineTo(8.1f, 15.4f); lineTo(15.9f, 15.4f)
        lineTo(17.3f, 13f); lineTo(19.8f, 13f); lineTo(19.8f, 18.4f)
        quadTo(19.8f, 20f, 18.2f, 20f); lineTo(5.8f, 20f); quadTo(4.2f, 20f, 4.2f, 18.4f); close()
        moveTo(10.5f, 10.6f); lineTo(14.1f, 7f); quadTo(15.3f, 5.7f, 14.1f, 4.5f)
        quadTo(12.9f, 3.3f, 11.7f, 4.5f); lineTo(8.1f, 8.1f); quadTo(6.3f, 9.9f, 8.1f, 11.7f)
        quadTo(9.9f, 13.5f, 11.7f, 11.7f); lineTo(15.3f, 8.1f)
    }
    val Controls = icon("ConversationControls") {
        moveTo(4f, 7f); lineTo(8f, 7f); moveTo(12f, 7f); lineTo(20f, 7f)
        moveTo(4f, 17f); lineTo(13f, 17f); moveTo(17f, 17f); lineTo(20f, 17f)
        moveTo(12f, 7f); curveTo(12f, 9.65f, 8f, 9.65f, 8f, 7f); curveTo(8f, 4.35f, 12f, 4.35f, 12f, 7f); close()
        moveTo(17f, 17f); curveTo(17f, 19.65f, 13f, 19.65f, 13f, 17f); curveTo(13f, 14.35f, 17f, 14.35f, 17f, 17f); close()
    }
    val CompactContext = icon("CompactContext") {
        moveTo(4.5f, 5f); lineTo(19.5f, 5f)
        moveTo(4.5f, 19f); lineTo(19.5f, 19f)
        moveTo(4.5f, 12f); lineTo(19.5f, 12f)
        moveTo(9f, 8f); lineTo(12f, 10.5f); lineTo(15f, 8f)
        moveTo(9f, 16f); lineTo(12f, 13.5f); lineTo(15f, 16f)
    }
    val NewChat = icon("NewConversation") {
        moveTo(7.2f, 4.5f); lineTo(16.8f, 4.5f); quadTo(20f, 4.5f, 20f, 7.7f)
        lineTo(20f, 14f); quadTo(20f, 17.2f, 16.8f, 17.2f); lineTo(10f, 17.2f)
        lineTo(5.2f, 20.1f); lineTo(5.9f, 16.8f); quadTo(4f, 15.9f, 4f, 14f)
        lineTo(4f, 7.7f); quadTo(4f, 4.5f, 7.2f, 4.5f); close()
        moveTo(9f, 10.8f); lineTo(15f, 10.8f); moveTo(12f, 7.8f); lineTo(12f, 13.8f)
    }

    private fun icon(name: String, geometry: PathBuilder.() -> Unit) = ImageVector.Builder(
        name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round, pathBuilder = geometry).build()
}
