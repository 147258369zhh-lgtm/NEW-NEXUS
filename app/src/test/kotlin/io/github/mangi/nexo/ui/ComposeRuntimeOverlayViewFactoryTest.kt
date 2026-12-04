package io.github.mangi.nexo.ui

import android.app.Application
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import io.github.mangi.nexo.ui.app.ComposeRuntimeOverlayViewFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ComposeRuntimeOverlayViewFactoryTest {
    @Test
    fun viewsUseTheWindowContextAndShareStateOwnersWithoutReadingRunBeforeComposition() {
        val context = RuntimeEnvironment.getApplication()
        val owner = object : SavedStateRegistryOwner {
            override val lifecycle = LifecycleRegistry(this)
            override val savedStateRegistry = SavedStateRegistryController.create(this).savedStateRegistry
        }
        var contentReads = 0
        val glow = ComposeRuntimeOverlayViewFactory.createGlow(context, owner) {
            contentReads++
            error("Glow state must only be read inside composition")
        }
        val card = ComposeRuntimeOverlayViewFactory.createResultCard(context, owner) {
            contentReads++
            error("Result callbacks must capture the displayed run inside composition")
        }

        listOf(glow, card).forEach { view ->
            assertTrue(view is ComposeView)
            assertSame(context, view.context)
            assertSame(owner, view.findViewTreeLifecycleOwner())
            assertSame(owner, view.findViewTreeSavedStateRegistryOwner())
        }
        assertEquals(0, contentReads)
    }
}
