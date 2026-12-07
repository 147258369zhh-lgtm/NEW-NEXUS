package io.github.mangi.nexo.ui.components

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import io.github.mangi.nexo.ui.model.ConversationModeUi
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest.Panel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w390dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationSwipeDeleteTest {
    @Test fun deletesOnceOnFullReleaseAndNeverOnShortSwipeRetreatOrCancel() {
        lateinit var host: View
        var bounds = Rect.Zero
        var swiped = 0
        var menuDeletes = 0
        val row = ConversationSummaryUi("target", "Target", "", "", mode = ConversationModeUi.Chat)
        Panel {
            host = LocalView.current
            ConversationTextRow(row, selected = true, onClick = {}, onTogglePin = {}, onRename = {},
                onExport = {}, onDelete = { menuDeletes++ }, onSwipeDelete = { swiped++ }, onArchive = {},
                onRestore = {}, onMoveToFolder = {}, archived = false,
                modifier = Modifier.onGloballyPositioned { bounds = it.boundsInRoot() })
        }.use { panel ->
            panel.await { bounds.width > 0 && "Target" in panel.texts() }
            val density = host.resources.displayMetrics.density
            fun drag(vararg offsetsDp: Int, cancel: Boolean = false) {
                val down = SystemClock.uptimeMillis()
                val start = bounds.right - 32f * density
                fun send(action: Int, offset: Int) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        start + offset * density, bounds.center.y, 0)
                    try { host.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, 0)
                offsetsDp.forEach { send(MotionEvent.ACTION_MOVE, it) }
                assertEquals(0, swiped)
                send(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, offsetsDp.last())
            }
            drag(-24, -70)
            drag(-24, -110, -65)
            drag(-24, -110, cancel = true)
            assertEquals(0, swiped)
            drag(-24, -110)
            assertEquals(1, swiped)
            assertEquals(0, menuDeletes)
        }
    }
}
