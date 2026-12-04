package io.github.mangi.nexo.ui.screens.skills

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class WorkshopDraftRestorationTest {
    private val learned = WorkshopEditBase("auto-budget", "published-revision", 42L)

    @Test
    fun freshActivityRestoresSelectionAndLongDraftFromSmallParcel() {
        val first = Robolectric.buildActivity(WorkshopActivity::class.java).setup().visible()
        val draft = WorkshopDraft(learned, null, "预算工作流程\n".repeat(60_000))
        first.get().workshop.apply {
            selectedId = learned.skillId
            edit(draft)
        }
        val saved = Bundle()
        first.pause().saveInstanceState(saved).stop().destroy()
        val parcel = Parcel.obtain()
        val restoredState = try {
            parcel.writeBundle(saved)
            assertTrue("Activity state contains the document", parcel.dataSize() < 64 * 1024)
            parcel.setDataPosition(0)
            requireNotNull(parcel.readBundle(javaClass.classLoader))
        } finally {
            parcel.recycle()
        }
        val next = Robolectric.buildActivity(WorkshopActivity::class.java)
            .create(restoredState).start().resume().visible()
        try {
            val state = next.get().workshop
            assertEquals(learned.skillId, state.selectedId)
            state.restoreEditor(learned)
            assertEquals(draft, state.draft)
            state.closePage()
            state.restoreEditor(learned)
            assertNull(state.draft)
            assertEquals(learned.skillId, state.selectedId)
        } finally {
            next.pause().stop().destroy()
        }
    }

    @Test
    fun oldInstalledRevisionOrRecipeStampCannotBeReplayed() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("drafts", Context.MODE_PRIVATE)
        val installed = WorkshopEditBase("notes", "first-revision", null)
        val local = WorkshopDraft(installed, "Edited title", "")
        val automatic = WorkshopDraft(learned, null, "Steps")
        val first = WorkshopDraftStore(prefs, "first")
        val second = WorkshopDraftStore(prefs, "second")
        first.write(local)
        second.write(automatic)
        assertEquals(local, WorkshopDraftStore(prefs, "first").restore(installed))
        assertNull(first.restore(installed.copy(revision = "later-revision")))
        assertNull(first.restore(installed))
        assertEquals(automatic, second.restore(learned))
        assertNull(second.restore(learned.copy(recipeUpdatedAt = 43L)))
        assertNull(second.restore(learned))
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun failedPublicationKeepsDraftAndSuccessfulPublicationClearsIt() {
        val activity = Robolectric.buildActivity(WorkshopActivity::class.java).setup().visible()
        try {
            val state = activity.get().workshop
            val draft = WorkshopDraft(learned, null, "Edited steps")
            state.selectedId = learned.skillId
            state.edit(draft)
            state.changeRecipe("Saved", closeEditor = true) { error("revision conflict") }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(draft, state.draft)
            state.changeRecipe("Saved", closeEditor = true) { "v2" }
            shadowOf(Looper.getMainLooper()).idle()
            state.restoreEditor(learned)
            assertNull(state.draft)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    class WorkshopActivity : ComponentActivity() {
        private lateinit var workshopState: CapabilitySkillWorkshopState
        internal val workshop: CapabilitySkillWorkshopState
            get() {
                content.createComposition()
                return workshopState
            }
        private lateinit var content: ComposeView

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            content = ComposeView(this).apply { id = android.R.id.custom }
            setContentView(content)
            content.setContent {
                workshopState = rememberCapabilitySkillWorkshop(active = false, onFind = {}, onUpdates = {}, onSources = {})
            }
        }

    }
}
