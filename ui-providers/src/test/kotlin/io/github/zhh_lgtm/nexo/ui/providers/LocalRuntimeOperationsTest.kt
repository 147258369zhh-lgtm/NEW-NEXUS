package io.github.zhh_lgtm.nexo.ui.providers

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.github.zhh_lgtm.nexo.ui.providers.LocalRuntimeOperations.Notice
import io.github.zhh_lgtm.nexo.ui.providers.LocalRuntimeOperations.Route

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LocalRuntimeOperationsTest {
    private class Host : LocalRuntimeOperations.Host<Route> {
        val events = mutableListOf<String>()
        var gate = CompletableDeferred<Unit>().apply { complete(Unit) }
        override fun id(record: Route) = record.name
        override fun name(record: Route) = record.name
        override fun route(record: Route) = record
        override fun canRegister(record: Route) = record == Route.TEXT
        override fun selectSpeechRecognitionModel(record: Route, keyword: Boolean) { events += "select-wake:$keyword" }
        override suspend fun startText(record: Route, automatic: Boolean) { events += "start:$automatic"; gate.await() }
        override suspend fun startSpeech(record: Route): String { events += "speech"; return "CPU" }
        override suspend fun startVector(record: Route) { events += "vector"; gate.await() }
        override suspend fun probeVector(record: Route) = Notice.VectorReady(32, 2, "CPU").also { events += "probe" }
        override suspend fun register(record: Route) { events += "register" }
        override suspend fun stop(record: Route) { events += "stop" }
        override suspend fun attach(record: Route): String { events += "attach"; gate.await(); return "service" }
        override suspend fun refresh() { events += "refresh" }
    }
    private class Page {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val host = Host()
        val operations = LocalRuntimeOperations(scope, host)
        val notices = mutableListOf<Notice>()
        val report: (Notice) -> String = { notices += it; host.events += "report"; "notice" }
        val select: (String) -> Unit = { host.events += "select:$it" }
        fun start(route: Route) = operations.start(route, true, select, report,
            openSpeechRecognition = { host.events += "recognition" }, openBinding = { host.events += "bind:$it" })
    }

    @Test fun busyLaunchCannotBeStoppedOrReplacedFromPageAndCancelIsSilent() {
        val p = Page()
        p.host.gate = CompletableDeferred()
        p.start(Route.TEXT)
        p.start(Route.VECTOR)
        p.operations.stop(Route.TEXT, p.report)
        assertTrue(p.operations.busy)
        p.scope.cancel()
        assertFalse(p.operations.busy)
        assertTrue(p.notices.isEmpty())
        assertEquals(listOf("select:TEXT", "start:true"), p.host.events)
    }

    @Test fun attachHasIndependentGateAndPublishesBeforeCallbackAndRefresh() {
        val p = Page()
        p.host.gate = CompletableDeferred()
        p.operations.attach(Route.EXTERNAL, p.report) { message, ok -> p.host.events += "$message:$ok" }
        p.start(Route.EXTERNAL)
        assertEquals("EXTERNAL", p.operations.attachingId)
        assertFalse(p.operations.busy)
        p.host.gate.complete(Unit)
        assertNull(p.operations.attachingId)
        assertEquals(listOf("attach", "report", "notice:true", "refresh"), p.host.events)
        p.scope.cancel()
    }

    @Test fun externalLaunchOffersManualBindingOnlyOnFailure() {
        val p = Page()
        p.host.gate = CompletableDeferred<Unit>().apply { completeExceptionally(IllegalStateException("missing")) }
        p.start(Route.EXTERNAL)
        assertEquals(listOf("attach", "report", "bind:notice"), p.host.events)
        assertEquals(Notice.Failed(LocalRuntimeOperations.Operation.ATTACH, "EXTERNAL", "missing"), p.notices.single())
        p.scope.cancel()
    }

    @Test fun registrationDoesNotStartAndVectorLaunchRequiresProbeBeforeSuccess() {
        val p = Page()
        p.operations.register(Route.SPEECH, p.select, p.report)
        p.operations.register(Route.TEXT, p.select, p.report)
        p.start(Route.VECTOR)
        p.start(Route.SPEAKER)
        assertEquals(listOf("select:TEXT", "register", "report", "refresh", "select:VECTOR", "vector", "probe", "report",
            "select-wake:false", "recognition"), p.host.events)
        assertEquals(listOf(Notice.Registered("TEXT"), Notice.VectorReady(32, 2, "CPU")), p.notices)
        p.scope.cancel()
    }
}
