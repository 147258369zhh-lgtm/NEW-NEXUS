package io.github.mangi.nexo.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import android.app.Application
import com.google.ai.edge.litertlm.Backend
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LocalEmbeddingRuntimeTest {
    @Test fun fakeEngineComputesVectorAndStopsWithMetrics() = runBlocking<Unit> {
        val file = File.createTempFile("embedding-fixture", ".litertlm")
        var closed = false
        val fake = object : LocalEmbeddingRuntime.Engine {
            override fun initialize() = Unit
            override fun compute(text: String) = floatArrayOf(.1f, .2f)
            override fun close() { closed = true }
        }
        val context = RuntimeEnvironment.getApplication()
        val record = testRecord(file)
        LocalEmbeddingRuntime.withTestEngine({ _, _, _: Backend -> fake }, { 
            LocalEmbeddingRuntime.warmUp(context, record)
            val result = LocalEmbeddingRuntime.embed(context, record, "hello")
            assertArrayEquals(floatArrayOf(.1f, .2f), result.vector, 0f)
            assertEquals(2, result.dimension)
            assertEquals(2, LocalEmbeddingRuntime.state.value.metrics?.vectorDimension)
            LocalEmbeddingRuntime.stop(record.id)
        }, inspect = { 2 }, resolve = { _, _ -> file })
        assertTrue(closed)
        file.delete()
    }

    @Test fun stopCancelsInFlightEmbeddingAndClosesOwner() = runBlocking<Unit> {
        val file = File.createTempFile("embedding-fixture", ".litertlm")
        val entered = CompletableDeferred<Unit>()
        val allowComputeToFinish = CountDownLatch(1)
        var closed = false
        val fake = object : LocalEmbeddingRuntime.Engine {
            override fun initialize() = Unit
            override fun compute(text: String): FloatArray {
                entered.complete(Unit)
                check(allowComputeToFinish.await(5, TimeUnit.SECONDS))
                return floatArrayOf(1f)
            }
            override fun close() { closed = true }
        }
        val context = RuntimeEnvironment.getApplication()
        val record = testRecord(file)
        LocalEmbeddingRuntime.withTestEngine({ _, _, _: Backend -> fake }, {
            val work = async { LocalEmbeddingRuntime.embed(context, record, "cancel") }
            withTimeout(5_000) { entered.await() }
            // Stop marks the owner cancelled before suspending on the runtime lock.
            val stopped = async(start = CoroutineStart.UNDISPATCHED) { LocalEmbeddingRuntime.stop(record.id) }
            allowComputeToFinish.countDown()
            withTimeout(5_000) {
                stopped.await()
                work.join()
            }
            assertTrue(work.isCancelled)
            assertTrue(closed)
        }, inspect = { 1 }, resolve = { _, _ -> file })
        file.delete()
    }

    @Test fun statusJsonExcludesVectorData() {
        val json = LocalEmbeddingRuntimeSnapshot(recordId = "embedding", phase = LocalEmbeddingRuntimePhase.READY, activeBackend = "CPU", dimension = 384).json()
        assertEquals("embedding", json.getString("recordId"))
        assertEquals(384, json.getInt("dimension"))
        assertFalse(json.has("vector"))
        assertFalse(json.has("input"))
    }

    private fun testRecord(file: File) = LocalModelRecord(
        id = "embedding-test", displayName = "Embedding test", fileName = file.absolutePath,
        format = LocalModelFormat.LITERT_LM, sizeBytes = 1, sha256 = "a".repeat(64),
        inputModalities = listOf(Model.TEXT_MODALITY), outputModalities = listOf("embedding"),
    )
}
