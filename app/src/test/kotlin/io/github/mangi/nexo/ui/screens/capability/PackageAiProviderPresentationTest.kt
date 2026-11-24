package io.github.mangi.nexo.ui.screens.capability

import android.app.Application
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.packages.PackageAiProviderTest
import io.github.mangi.nexo.agent.packages.PackageAiRegistry
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h840dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PackageAiProviderPresentationTest {
    @After fun close() { io.github.mangi.nexo.data.db.NexoDatabase.closeForTests() }
    @Test fun existingPackageDetailsExposeProviderConnectionAndPreserveTheOrdinaryTabs() = runBlocking {
        val fixture = PackageAiProviderTest(); fixture.setup()
        val (declaration, provider) = fixture.install()
        ProviderRepository.deleteProvider(provider.id)
        MemoryLearningPresentationTest.Panel(dark = true, fontScale = 1.3f) { PackageCenterScreen(onBack = {}) }.use { panel ->
            panel.await { panel.texts().contains(declaration.record.title) }
            panel.click(declaration.record.title)
            for (tab in listOf(R.string.settings_tab_overview, R.string.settings_tab_tools_permissions,
                R.string.settings_tab_runtime_events, R.string.settings_tab_configuration, R.string.settings_tab_extensions)) {
                panel.scrollTabsUntil(RuntimeEnvironment.getApplication().getString(tab))
            }
            panel.click(RuntimeEnvironment.getApplication().getString(R.string.settings_tab_extensions))
            panel.scrollUntil("接入模型")
            panel.click("接入模型")
            panel.await { panel.texts().contains("已接入") }
            panel.capture("package-ai-provider-connection-narrow-dark")
            assertTrue(PackageAiRegistry(RuntimeEnvironment.getApplication()).available(provider.id))
        }
    }
}
