package io.github.mangi.nexo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProcessPolicyTest {
    @Test fun pluginLoginUsesOnlyItsDedicatedProcess() {
        val app = "io.github.zhh_lgtm.nexo"
        assertTrue(AppProcessPolicy.isPluginLoginProcess("$app:plugin_login", app))
        assertTrue(AppProcessPolicy.isLightweightIsolatedProcess("$app:plugin_login", app))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("$app:plugin_login", app))
        assertFalse(AppProcessPolicy.isPluginLoginProcess(app, app))
        assertFalse(AppProcessPolicy.isPluginLoginProcess("$app:plugin_login_extra", app))
    }

    @Test fun ggufHostSkipsMainProcessInitialization() {
        val app = "io.github.zhh_lgtm.nexo"
        assertTrue(AppProcessPolicy.isLightweightIsolatedProcess("$app:gguf", app))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("$app:gguf", app))
        assertFalse(AppProcessPolicy.isLightweightIsolatedProcess(app, app))
    }
    @Test fun mnnHostSkipsMainProcessInitialization() {
        val app = "io.github.zhh_lgtm.nexo"
        assertTrue(AppProcessPolicy.isLightweightIsolatedProcess("$app:mnn", app))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("$app:mnn", app))
    }
    @Test fun embeddingHostSkipsMainProcessInitialization() {
        val app = "io.github.zhh_lgtm.nexo"
        assertTrue(AppProcessPolicy.isLightweightIsolatedProcess("$app:embedding", app))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("$app:embedding", app))
    }
    @Test fun packageSandboxDoesNotInitializeStorageOrAudioOwners() {
        val app = "io.github.zhh_lgtm.nexo"
        assertTrue(AppProcessPolicy.isPackageSandbox("$app:package_sandbox", app))
        assertTrue(AppProcessPolicy.isPackageSandbox("$app:package_sandbox:instance_1", app))
        assertFalse(AppProcessPolicy.isPackageSandbox(app, app))
        assertFalse(AppProcessPolicy.isPackageSandbox("$app:voice", app))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("$app:package_sandbox:instance_1", app))
    }
    @Test
    fun `仅主进程初始化完整 Runtime 依赖`() {
        assertTrue(AppProcessPolicy.shouldInitializeFullRuntime("io.github.zhh_lgtm.nexo", "io.github.zhh_lgtm.nexo"))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("io.github.zhh_lgtm.nexo:voice", "io.github.zhh_lgtm.nexo"))
        assertFalse(AppProcessPolicy.shouldInitializeFullRuntime("io.github.zhh_lgtm.nexo:voice_session", "io.github.zhh_lgtm.nexo"))
    }
}
