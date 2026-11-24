package io.github.mangi.nexo.ui.screens.artwork

import android.app.Application
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoWebArtworkStorageTest {
    @Test fun newIdentityUsesOnlyItsNexoArtworkRoot() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val legacyId = "b".repeat(64)
        val legacy = File(context.filesDir, "nexa-web-artworks/$legacyId").apply { check(mkdirs()) }
        File(legacy, "bundle.json").writeText("{\"entry\":\"index.html\",\"title\":\"Old\"}")
        File(legacy, "index.html").writeText("<html>Existing</html>")
        org.junit.Assert.assertNull(NexoWebArtworkStore.load(context, legacyId))
        val source = "<html>${UUID.randomUUID()}</html>"
        val current = NexoWebArtworkStore.prepareSource(context, source, "html")
        assertEquals("nexo-web-artworks", current.root.parentFile?.name)
        assertEquals("${current.id}.nexo-artwork.invalid", current.webOriginHost)
        assertEquals(source, NexoWebArtworkStore.load(context, current.id)?.source?.readText())
        assertTrue(File(legacy, "index.html").isFile)
    }
}
