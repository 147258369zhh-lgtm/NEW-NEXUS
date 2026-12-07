package io.github.mangi.nexo.agent.workflow

import android.Manifest
import android.app.Application
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NotebookRecordingServiceTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        resetRecordingState()
        TestNotebookRecordingService.rejectPromotion = false
    }

    @After
    fun tearDown() {
        TestNotebookRecordingService.rejectPromotion = false
        resetRecordingState()
    }

    private fun resetRecordingState() {
        NotebookRecording.state.value.sessionId?.let { NotebookRecording.acknowledge(it) }
        val mutableField = NotebookRecording::class.java.getDeclaredField("mutable").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = mutableField.get(NotebookRecording) as kotlinx.coroutines.flow.MutableStateFlow<NotebookRecordingState>
        flow.value = NotebookRecordingState()
    }

    internal class TestNotebookRecordingService : NotebookRecordingService() {
        val events = mutableListOf<String>()

        override fun promoteRecording(sessionId: String) {
            events += "promote:$sessionId"
            if (rejectPromotion) throw SecurityException("microphone FGS denied")
            super.promoteRecording(sessionId)
        }

        override fun demoteRecording() {
            events += "stopForeground"
            super.demoteRecording()
        }

        override fun stopRecordingSelf(startId: Int) {
            events += "stopSelf:$startId"
            super.stopRecordingSelf(startId)
        }

        override fun stopRecordingSelfResult(startId: Int): Boolean {
            events += "stopSelfResult:$startId"
            return super.stopRecordingSelfResult(startId)
        }

        companion object {
            var rejectPromotion = false
        }
    }

    @Test
    fun staleStartIntentStillPromotesBeforeStoppingSelf() {
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildService(TestNotebookRecordingService::class.java).create()
        val service = controller.get()
        try {
            // NotebookRecording is IDLE, so this START intent is stale/mismatched.
            val staleIntent = NotebookRecordingService.startIntent(context, "stale-session", null)
            val result = service.onStartCommand(staleIntent, 0, 11)

            assertEquals(Service.START_NOT_STICKY, result)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(
                listOf("promote:stale-session", "stopForeground", "stopSelfResult:11"),
                service.events.take(3),
            )
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun startWithoutAudioPermissionFailsFastWithoutLaunchingForegroundService() {
        shadowOf(context).denyPermissions(Manifest.permission.RECORD_AUDIO)
        NotebookRecording.start(context, noteId = null, folderId = null)

        assertEquals(NotebookRecordingPhase.ERROR, NotebookRecording.state.value.phase)
        assertNull(shadowOf(context).nextStartedService)
    }

    @Test
    fun promotionFailureRecordsErrorAndStopsWithoutCrashing() {
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        TestNotebookRecordingService.rejectPromotion = true
        NotebookRecording.start(context, noteId = null, folderId = null)
        val sessionId = requireNotNull(NotebookRecording.state.value.sessionId)
        val intent = requireNotNull(shadowOf(context).nextStartedService)

        val controller = Robolectric.buildService(TestNotebookRecordingService::class.java).create()
        val service = controller.get()
        try {
            val result = service.onStartCommand(intent, 0, 19)
            assertEquals(Service.START_NOT_STICKY, result)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(NotebookRecordingPhase.ERROR, NotebookRecording.state.value.phase)
            assertEquals(sessionId, NotebookRecording.state.value.sessionId)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onTimeoutStopsForegroundAndSelfSynchronously() {
        val controller = Robolectric.buildService(TestNotebookRecordingService::class.java).create()
        val service = controller.get()
        try {
            service.onTimeout(startId = 25, fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(
                listOf("stopForeground", "stopSelf:25"),
                service.events.take(2),
            )
        } finally {
            controller.destroy()
        }
    }
}
