package io.github.mangi.nexo.agent.runtime

import android.app.Application
import io.github.mangi.nexo.agent.workflow.WorkflowRevisionStore
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RecoveredRunInputSchemeMigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun upgradesPendingOutboxReferenceWithoutDroppingThePendingAnswer() {
        context.deleteDatabase("nexo_run_input_outbox.db")
        var store = RecoveredRunInputStore(context)
        store.writableDatabase.execSQL(
            "INSERT INTO input_outbox (request_id, original_run_id, run_id, answer_digest, payload_ref, state, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any?>("request", "original", "run", "digest", "nexus-workflow://scope/input/hash", "claimed", 10),
        )
        store.writableDatabase.version = 2
        store.close()

        store = RecoveredRunInputStore(context)
        try {
            store.readableDatabase.rawQuery("SELECT payload_ref, state FROM input_outbox WHERE request_id='request'", null).use { row ->
                assertEquals(true, row.moveToFirst())
                assertEquals("nexo-workflow://scope/input/hash", row.getString(0))
                assertEquals("claimed", row.getString(1))
            }
            assertEquals(3, store.readableDatabase.version)
        } finally {
            store.close()
            context.deleteDatabase("nexo_run_input_outbox.db")
        }
    }

    @Test fun oldSchemeGetsAnExplicitUnsupportedFormatDiagnostic() {
        val store = WorkflowRevisionStore(context)
        val failure = assertThrows(IllegalArgumentException::class.java) {
            store.readCommitted("plan", "nexus-workflow://" + "a".repeat(64) + "/plan/" + "b".repeat(64))
        }
        assertEquals("WORKFLOW_REVISION_UNSUPPORTED_LEGACY_FORMAT", failure.message)
    }
}

