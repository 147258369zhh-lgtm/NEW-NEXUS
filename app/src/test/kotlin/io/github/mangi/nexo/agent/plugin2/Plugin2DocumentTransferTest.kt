package io.github.mangi.nexo.agent.plugin2

import android.app.Application
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class Plugin2DocumentTransferTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun pickerGrantIsBoundToOperationAndCannotBeReused() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = Plugin2RuntimeManager.get(context)
        val record = install(manager)
        val resolver = context.contentResolver
        val uri = Uri.parse("content://fixture/selected")
        shadowOf(resolver).registerInputStream(uri, ByteArrayInputStream("fixture".toByteArray()))
        val output = ByteArrayOutputStream()
        shadowOf(resolver).registerOutputStream(uri, output)
        manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_IMPORT, true)
        manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_EXPORT, true)

        val import = manager.capabilityBroker.authorizeDocumentTransfer(record, Plugin2DocumentTransfer.Operation.IMPORT)
        assertDenied("PLUGIN2_FILE_GRANT_INVALID") {
            import.exportDocument(resolver, uri, "fixture", false) {}
        }
        val imported = import.importDocument(resolver, uri) {}
        assertEquals("fixture", imported.getString("content"))
        assertEquals("Zml4dHVyZQ==", imported.getString("base64"))
        assertDenied("PLUGIN2_FILE_GRANT_INVALID") { import.importDocument(resolver, uri) {} }

        val export = manager.capabilityBroker.authorizeDocumentTransfer(record, Plugin2DocumentTransfer.Operation.EXPORT)
        assertTrue(export.exportDocument(resolver, uri, "fixture", false) {}.getBoolean("exported"))
        assertEquals("fixture", output.toString(Charsets.UTF_8.name()))
    }

    @Test fun revokedAndRegrantedAccessCannotUseAnOldPickerResult() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = Plugin2RuntimeManager.get(context)
        val record = install(manager)
        val resolver = context.contentResolver
        val uri = Uri.parse("content://fixture/revoked")
        val output = ByteArrayOutputStream()
        shadowOf(resolver).registerInputStream(uri, object : InputStream() {
            override fun read(): Int = error("Stale authorization must not read")
        })
        shadowOf(resolver).registerOutputStream(uri, output)
        manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_IMPORT, true)
        manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_EXPORT, true)
        val import = manager.capabilityBroker.authorizeDocumentTransfer(record, Plugin2DocumentTransfer.Operation.IMPORT)
        val export = manager.capabilityBroker.authorizeDocumentTransfer(record, Plugin2DocumentTransfer.Operation.EXPORT)
        for (capability in listOf(MiniAppPermissions.FILES_IMPORT, MiniAppPermissions.FILES_EXPORT)) {
            manager.permissionStore.setGrant(record.id, capability, false)
            manager.permissionStore.setGrant(record.id, capability, true)
        }

        assertDenied("PLUGIN2_FILE_GRANT_CHANGED") { import.importDocument(resolver, uri) {} }
        assertDenied("PLUGIN2_FILE_GRANT_CHANGED") { export.exportDocument(resolver, uri, "fixture", false) {} }
        assertEquals(0, output.size())
    }

    @Test fun importChecksAuthorizationAgainBeforeRelease() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = Plugin2RuntimeManager.get(context)
        val record = install(manager)
        val resolver = context.contentResolver
        val uri = Uri.parse("content://fixture/closing")
        shadowOf(resolver).registerInputStream(uri, object : ByteArrayInputStream("fixture".toByteArray()) {
            override fun close() {
                manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_IMPORT, false)
                super.close()
            }
        })
        manager.permissionStore.setGrant(record.id, MiniAppPermissions.FILES_IMPORT, true)
        val import = manager.capabilityBroker.authorizeDocumentTransfer(record, Plugin2DocumentTransfer.Operation.IMPORT)
        assertDenied("PLUGIN2_FILE_GRANT_CHANGED") { import.importDocument(resolver, uri) {} }
    }

    @Test fun oversizedImportStopsReadingAtLimitPlusOne() = runBlocking {
        val input = object : InputStream() {
            var bytesRead = 0
            override fun read(): Int {
                bytesRead++
                return 0
            }
        }
        assertDenied("PLUGIN2_FILE_TOO_LARGE") { Plugin2DocumentTransfer.readDocument(input) }
        assertEquals(4 * 1024 * 1024 + 1, input.bytesRead)
    }

    private suspend fun assertDenied(code: String, call: suspend () -> Any) {
        val failure = runCatching { call() }.exceptionOrNull() as? Plugin2InvocationDenied
        assertEquals(code, failure?.code)
    }

    private suspend fun install(manager: Plugin2RuntimeManager): Plugin2Record {
        val source = temp.newFolder()
        File(source, "plugin.json").writeText(
            """{"manifestVersion":1,"id":"fixture.document-transfer","name":"Fixture","version":"1.0.0",
                "miniApp":{"entry":"index.html","permissions":["files.import","files.export"]},"contributes":{}}""",
        )
        File(source, "index.html").writeText("<!doctype html><title>Fixture</title>")
        return manager.store.recordPrivilegedApproval(manager.store.installFromDirectory(source), true)
    }
}
