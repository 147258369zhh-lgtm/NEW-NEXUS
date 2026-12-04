package io.github.mangi.nexo.data.db

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import io.github.mangi.nexo.data.model.ModelSource
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.repository.ProviderApiKeyCipher
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoDatabaseMigrationTest {
    private val providerCipher = ProviderApiKeyCipher { javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES") }

    @Test
    fun failedCredentialEncryptionDoesNotCommitSchemaOrRows() {
        val context = RuntimeEnvironment.getApplication() as Context
        val name = "migration-${UUID.randomUUID()}.db"
        createVersion6Database(context, name)
        val database = Room.databaseBuilder(context, NexoDatabase::class.java, name)
            .addMigrations(*nexoMigrations { _, _ -> error("Test Keystore unavailable") }.toTypedArray())
            .build()
        try {
            assertThrows(IllegalStateException::class.java) { database.openHelper.writableDatabase }
        } finally {
            database.close()
        }
        try {
            android.database.sqlite.SQLiteDatabase.openDatabase(
                context.getDatabasePath(name).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY,
            ).use { previous ->
                assertEquals(6, previous.version)
                previous.rawQuery("SELECT api_key FROM model_providers WHERE id = 'provider-1'", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals("fixture-existing-api-key", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migration32To33AddsCiphertextColumnWhenProviderTableNeverHadPlaintextKeys() {
        val context = RuntimeEnvironment.getApplication() as Context
        val name = "migration-${UUID.randomUUID()}.db"
        val callback = object : SupportSQLiteOpenHelper.Callback(32) {
            override fun onCreate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE model_providers (id TEXT NOT NULL PRIMARY KEY, auth_mode TEXT NOT NULL DEFAULT 'api_key', name TEXT NOT NULL)")
                database.execSQL("INSERT INTO model_providers (id, auth_mode, name) VALUES ('fixture-provider', 'oauth', 'Fixture')")
            }
            override fun onUpgrade(database: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build(),
        )
        try {
            val database = helper.writableDatabase
            NexoDatabase.migration32To33 { _, _ -> error("No plaintext API key is present") }.migrate(database)
            database.query("SELECT id, name, api_key_ciphertext FROM model_providers").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("fixture-provider", row.getString(0))
                assertEquals("Fixture", row.getString(1))
                assertEquals("", row.getString(2))
            }
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migration31To32AddsPromptOptimizationStateAndPreservesExistingMessages() {
        val context = RuntimeEnvironment.getApplication() as Context
        val databaseName = "migration-${UUID.randomUUID()}.db"
        val callback = object : SupportSQLiteOpenHelper.Callback(31) {
            override fun onCreate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE conversation_messages (id TEXT NOT NULL PRIMARY KEY, content TEXT NOT NULL)")
                database.execSQL("INSERT INTO conversation_messages (id, content) VALUES ('old-message', '原始消息')")
            }

            override fun onUpgrade(database: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseName)
                .callback(callback)
                .build(),
        )
        try {
            val database = helper.writableDatabase
            NexoDatabase.MIGRATION_31_32.migrate(database)
            database.query("SELECT content, prompt_optimized_content, prompt_optimization_attempted, prompt_optimization_pending_run_id FROM conversation_messages")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("原始消息", cursor.getString(0))
                    assertTrue(cursor.isNull(1))
                    assertEquals(0, cursor.getInt(2))
                    assertTrue(cursor.isNull(3))
                }
        } finally {
            helper.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun roomUpgradesVersion8DatabaseWithMessagesIntact() {
        val context = RuntimeEnvironment.getApplication() as Context
        val targetName = "migration-${UUID.randomUUID()}.db"
        createVersion6Database(context, targetName)
        upgradeLegacyDatabaseToVersion8(context, targetName)

        val database = Room.databaseBuilder(context, NexoDatabase::class.java, targetName)
            .addMigrations(*nexoMigrations().toTypedArray())
            .build()
        try {
            val conversation = runBlocking(Dispatchers.IO) {
                database.conversationDao().conversations().single { it.id == "conv-1" }
            }
            val message = runBlocking(Dispatchers.IO) {
                database.conversationDao().messages().single { it.id == "message-1" }
            }
            assertEquals("保留的对话", conversation.title)
            assertEquals("旧消息", message.content)
            assertEquals(NEXO_DATABASE_VERSION, currentVersion(database))
        } finally {
            database.close()
            context.deleteDatabase(targetName)
        }
    }

    @Test
    fun migration6To23PreservesDataAndMovesCompleteConversationContext() {
        val context = RuntimeEnvironment.getApplication() as Context
        val databaseName = "migration-${UUID.randomUUID()}.db"
        createVersion6Database(context, databaseName)

        val migration16To17WithMcpData = Migration(16, 17) { database ->
            NexoDatabase.MIGRATION_16_17.migrate(database)
            database.execSQL(
                "INSERT INTO mcp_servers (id, name, url, enabled, protocol_mode, " +
                    "authorization_type, tools_json, enabled_tool_names_json, created_at, " +
                    "sort_order, last_refreshed_at, last_protocol_version) VALUES " +
                    "('mcp-1', 'MCP', 'http://127.0.0.1:8787/mcp', 1, 'auto', 'none', " +
                    "'[]', '[]', 1, 0, 2, '2026-07-28')"
            )
        }

        val database = Room.databaseBuilder(context, NexoDatabase::class.java, databaseName)
            .addMigrations(
                NexoDatabase.MIGRATION_6_7,
                NexoDatabase.MIGRATION_7_8,
                NexoDatabase.MIGRATION_8_9,
                NexoDatabase.MIGRATION_9_10,
                NexoDatabase.MIGRATION_10_11,
                NexoDatabase.MIGRATION_11_12,
                NexoDatabase.MIGRATION_12_13,
                NexoDatabase.MIGRATION_13_14,
                NexoDatabase.MIGRATION_14_15,
                NexoDatabase.MIGRATION_15_16,
                migration16To17WithMcpData,
                NexoDatabase.MIGRATION_17_18,
                NexoDatabase.MIGRATION_18_19,
                NexoDatabase.MIGRATION_19_20,
                NexoDatabase.MIGRATION_20_21,
                NexoDatabase.MIGRATION_21_22,
                NexoDatabase.MIGRATION_22_23,
                NexoDatabase.MIGRATION_23_24,
                NexoDatabase.MIGRATION_24_25,
                NexoDatabase.MIGRATION_25_26,
                NexoDatabase.MIGRATION_26_27,
                NexoDatabase.MIGRATION_27_28,
                NexoDatabase.MIGRATION_28_29,
                NexoDatabase.MIGRATION_29_30,
                NexoDatabase.MIGRATION_30_31,
                NexoDatabase.MIGRATION_31_32,
                NexoDatabase.migration32To33(providerCipher::encrypt),
                NexoDatabase.MIGRATION_33_34,
            )
            .build()
        try {
            val result = runBlocking(Dispatchers.IO) {
                database.runtimeRunDao().runtimeResults().single()
            }
            assertEquals("", result.contextSnapshotJson)
            assertEquals("chat", result.operation)
            val archive = runBlocking(Dispatchers.IO) {
                database.runtimeRunDao().archivedRuns().single().run
            }
            val conversations = runBlocking(Dispatchers.IO) {
                database.conversationDao().conversations()
            }
            val retainedCheckpoint = runBlocking(Dispatchers.IO) {
                database.conversationDao().contextCheckpoint("conv-1")
            }
            val oversizedCheckpoint = runBlocking(Dispatchers.IO) {
                database.conversationDao().contextCheckpoint("conv-oversized")
            }
            val clearedLegacyHistory = database.openHelper.readableDatabase
                .query("SELECT history_json FROM conversations WHERE id = 'conv-oversized'")
                .use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getString(0)
                }
            val provider = runBlocking(Dispatchers.IO) {
                val row = requireNotNull(database.providerDao().providerById("provider-1"))
                assertEquals("", row.provider.apiKey)
                assertFalse(row.provider.apiKeyCiphertext.contains("fixture-existing-api-key"))
                row.toDomain(providerCipher.decrypt(row.provider.id, row.provider.apiKeyCiphertext))
            }
            val migratedMessage = runBlocking(Dispatchers.IO) {
                database.conversationDao().messages().single()
            }
            val inFlightRuns = runBlocking(Dispatchers.IO) {
                database.runtimeRunDao().inFlightRuns()
            }
            val mcpServers = runBlocking(Dispatchers.IO) {
                database.mcpServerDao().servers()
            }
            assertEquals("android", mcpServers.single().executionTarget)
            assertEquals("chroot", mcpServers.single().linuxBackend)

            assertEquals("保留的结果", result.content)
            assertEquals("[]", result.transcriptJson)
            assertEquals("保留的归档", archive.content)
            assertEquals("[]", archive.transcriptJson)
            assertEquals("[]", archive.userImagePreviewsJson)
            assertEquals(
                setOf("conv-1", "conv-enabled", "conv-custom-empty", "conv-oversized"),
                conversations.mapTo(mutableSetOf()) { it.id },
            )
            assertEquals(
                "[{\"role\":\"user\",\"content\":\"保留上下文\"}]",
                retainedCheckpoint?.historyJson,
            )
            assertEquals("[\"${"x".repeat(140_000)}\"]", oversizedCheckpoint?.historyJson)
            assertEquals(oversizedCheckpoint?.historyJson, oversizedCheckpoint?.journalJson)
            assertEquals("[]", clearedLegacyHistory)
            assertEquals("[]", conversations.first { it.id == "conv-1" }.appliedRuntimeRunIdsJson)
            assertEquals("", conversations.first { it.id == "conv-1" }.roleplayJson)
            assertEquals("", conversations.first { it.id == "conv-1" }.revisionsJson)
            assertEquals(emptyList<CharacterEntity>(), runBlocking(Dispatchers.IO) { database.characterDao().characters() })
            assertEquals("off", conversations.first { it.id == "conv-1" }.reasoningEffort)
            assertEquals(null, conversations.first { it.id == "conv-1" }.modelId)
            assertEquals(false, conversations.first { it.id == "conv-1" }.isPinned)
            assertEquals("default", conversations.first { it.id == "conv-enabled" }.reasoningEffort)
            assertEquals(null, runBlocking(Dispatchers.IO) { database.conversationDao().state() })
            assertEquals(listOf("built-in", "manual"), provider.models.map { it.modelId })
            assertTrue(provider.models.none { it.tryUnknownCapabilities })
            assertEquals(false, provider.hostedWebSearchEnabled)
            assertEquals(ProviderAuthModes.API_KEY, provider.authMode)
            assertEquals("fixture-existing-api-key", provider.apiKey)
            assertEquals(false, migratedMessage.isEdited)
            assertEquals(emptyList<RuntimeInFlightRunWithEvents>(), inFlightRuns)
            assertEquals(listOf("mcp-1"), mcpServers.map { it.id })
            assertEquals(null, mcpServers.single().toolsExpireAt)
            assertEquals(null, provider.models.first().contextWindowOverride)
            assertEquals(null, provider.models.first().reasoningOverride)
            assertEquals(null, provider.models.first().reasoningCapabilitiesOverride)
            assertEquals(
                listOf(ModelSource.CATALOG, ModelSource.MANUAL),
                provider.models.map { it.source },
            )
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    private fun createVersion6Database(
        context: Context,
        databaseName: String,
    ) {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        VERSION_6_SCHEMA.forEach(db::execSQL)
                        db.execSQL(
                            "INSERT INTO conversations " +
                                "(id, title, thinking_enabled, history_json, created_at, updated_at) " +
                                "VALUES ('conv-enabled', '启用推理', 1, '[]', 4, 4)"
                        )
                        db.execSQL(
                            "INSERT INTO conversations " +
                                "(id, title, thinking_enabled, history_json, created_at, updated_at) " +
                                "VALUES ('conv-1', '保留的对话', 0, " +
                                "'[{\"role\":\"user\",\"content\":\"保留上下文\"}]', 1, 1)"
                        )
                        db.execSQL(
                            "INSERT INTO conversations " +
                                "(id, title, thinking_enabled, history_json, created_at, updated_at) " +
                                "VALUES ('conv-bug-empty', '新对话', 0, '[]', 2, 2)"
                        )
                        db.execSQL(
                            "INSERT INTO conversations " +
                                "(id, title, thinking_enabled, history_json, created_at, updated_at) " +
                                "VALUES ('conv-custom-empty', '用户命名', 0, '[]', 3, 3)"
                        )
                        db.execSQL(
                            "INSERT INTO conversations " +
                                "(id, title, thinking_enabled, history_json, created_at, updated_at) " +
                                "VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any>(
                                "conv-oversized",
                                "超长上下文",
                                0,
                                "[\"${"x".repeat(140_000)}\"]",
                                5,
                                5,
                            ),
                        )
                        db.execSQL(
                            "INSERT INTO conversation_state (id, selected_conversation_id) " +
                                "VALUES ('main', 'conv-bug-empty')"
                        )
                        db.execSQL(
                            "INSERT INTO conversation_messages " +
                                "(id, conversation_id, sort_index, type, content, images_json, " +
                                "image_count, tools_json) VALUES " +
                                "('message-1', 'conv-1', 0, 'user', '旧消息', '[]', 0, '[]')"
                        )
                        db.execSQL(
                            "INSERT INTO model_providers " +
                                "(id, type, name, base_url, api_key, is_enabled, is_built_in, sort_order, " +
                                "system_prompt, custom_headers_json, custom_body_json, created_at, endpoint_mode, anthropic_version) " +
                                "VALUES ('provider-1', 'openai_compatible', 'Provider', 'https://example.com/v1', 'fixture-existing-api-key', 1, 0, 0, " +
                                "NULL, '[]', '[]', 1, 'chat_completions', '2023-06-01')"
                        )
                        db.execSQL(providerModelInsert("built-in-id", "built-in", 1, 0))
                        db.execSQL(providerModelInsert("manual-id", "manual", 0, 1))
                        db.execSQL(providerModelInsert("blank-id", "", 0, 2))
                        db.execSQL(
                            "INSERT INTO runtime_results " +
                                "(run_id, handoff_id, handoff_source, handoff_payload, " +
                                "dismiss_entry_surface, ok, content, error, reasoning_content, created_at) " +
                                "VALUES ('run-1', 'handoff-1', 'test', '{}', 0, 1, '保留的结果', NULL, '', 1)"
                        )
                        db.execSQL(
                            "INSERT INTO runtime_archive_runs " +
                                "(archive_run_id, run_id, handoff_id, handoff_source, handoff_payload, " +
                                "dismiss_entry_surface, ok, content, error, reasoning_content, created_at) " +
                                "VALUES ('archive-1', 'run-1', 'handoff-1', 'test', '{}', 0, 1, " +
                                "'保留的归档', NULL, '', 1)"
                        )
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int,
                    ) = Unit
                }
            )
            .build()
        FrameworkSQLiteOpenHelperFactory()
            .create(configuration)
            .also { helper ->
                helper.writableDatabase
                helper.close()
            }
    }

    private fun upgradeLegacyDatabaseToVersion8(context: Context, databaseName: String) {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(8) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int,
                    ) {
                        if (oldVersion < 7) {
                            db.execSQL(
                                "ALTER TABLE runtime_results ADD COLUMN " +
                                    "transcript_json TEXT NOT NULL DEFAULT '[]'",
                            )
                            db.execSQL(
                                "ALTER TABLE runtime_archive_runs ADD COLUMN " +
                                    "transcript_json TEXT NOT NULL DEFAULT '[]'",
                            )
                        }
                        if (oldVersion < 8) {
                            db.execSQL(
                                "ALTER TABLE conversations ADD COLUMN " +
                                    "applied_runtime_run_ids_json TEXT NOT NULL DEFAULT '[]'",
                            )
                        }
                    }
                },
            )
            .build()
        FrameworkSQLiteOpenHelperFactory()
            .create(configuration)
            .also { helper ->
                helper.writableDatabase
                helper.close()
            }
    }

    private fun nexoMigrations(encrypt: (String, String) -> String = providerCipher::encrypt): List<Migration> = listOf(
        NexoDatabase.MIGRATION_6_7,
        NexoDatabase.MIGRATION_7_8,
        NexoDatabase.MIGRATION_8_9,
        NexoDatabase.MIGRATION_9_10,
        NexoDatabase.MIGRATION_10_11,
        NexoDatabase.MIGRATION_11_12,
        NexoDatabase.MIGRATION_12_13,
        NexoDatabase.MIGRATION_13_14,
        NexoDatabase.MIGRATION_14_15,
        NexoDatabase.MIGRATION_15_16,
        NexoDatabase.MIGRATION_16_17,
        NexoDatabase.MIGRATION_17_18,
        NexoDatabase.MIGRATION_18_19,
        NexoDatabase.MIGRATION_19_20,
        NexoDatabase.MIGRATION_20_21,
        NexoDatabase.MIGRATION_21_22,
        NexoDatabase.MIGRATION_22_23,
        NexoDatabase.MIGRATION_23_24,
        NexoDatabase.MIGRATION_24_25,
        NexoDatabase.MIGRATION_25_26,
        NexoDatabase.MIGRATION_26_27,
        NexoDatabase.MIGRATION_27_28,
        NexoDatabase.MIGRATION_28_29,
        NexoDatabase.MIGRATION_29_30,
        NexoDatabase.MIGRATION_30_31,
        NexoDatabase.MIGRATION_31_32,
        NexoDatabase.migration32To33(encrypt),
        NexoDatabase.MIGRATION_33_34,
    )

    private fun currentVersion(database: NexoDatabase): Int =
        database.openHelper.writableDatabase.version

    private companion object {
        fun providerModelInsert(id: String, modelId: String, builtIn: Int, sortOrder: Int): String =
            "INSERT INTO provider_models " +
                "(id, provider_id, model_id, display_name, is_enabled, is_built_in, sort_order, owned_by, " +
                "context_window, input_modalities_json, output_modalities_json, attachment, tool_call, reasoning, " +
                "structured_output, supports_temperature, custom_headers_json, custom_body_json, created_at) " +
                "VALUES ('$id', 'provider-1', '$modelId', 'Model', 1, $builtIn, $sortOrder, NULL, NULL, " +
                "'[\"text\"]', '[\"text\"]', NULL, NULL, NULL, NULL, NULL, '[]', '[]', 1)"

        val VERSION_6_SCHEMA = listOf(
            "CREATE TABLE conversations (id TEXT NOT NULL, title TEXT NOT NULL, thinking_enabled INTEGER NOT NULL, history_json TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(id))",
            "CREATE TABLE conversation_messages (id TEXT NOT NULL, conversation_id TEXT NOT NULL, sort_index INTEGER NOT NULL, type TEXT NOT NULL, content TEXT NOT NULL, images_json TEXT NOT NULL, render_markdown INTEGER, context_tokens INTEGER, input_tokens INTEGER, output_tokens INTEGER, reasoning_tokens INTEGER, cached_tokens INTEGER, elapsed_seconds INTEGER, tool_name TEXT, tool_status TEXT, arguments_summary TEXT, result_summary TEXT, image_count INTEGER NOT NULL, tools_json TEXT NOT NULL, PRIMARY KEY(id), FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX index_conversation_messages_conversation_id ON conversation_messages(conversation_id)",
            "CREATE UNIQUE INDEX index_conversation_messages_conversation_id_sort_index ON conversation_messages(conversation_id, sort_index)",
            "CREATE TABLE conversation_state (id TEXT NOT NULL, selected_conversation_id TEXT NOT NULL, PRIMARY KEY(id))",
            "CREATE TABLE model_providers (id TEXT NOT NULL, type TEXT NOT NULL, name TEXT NOT NULL, base_url TEXT NOT NULL, api_key TEXT NOT NULL, is_enabled INTEGER NOT NULL, is_built_in INTEGER NOT NULL, sort_order INTEGER NOT NULL, system_prompt TEXT, custom_headers_json TEXT NOT NULL, custom_body_json TEXT NOT NULL, created_at INTEGER NOT NULL, endpoint_mode TEXT NOT NULL, anthropic_version TEXT NOT NULL, PRIMARY KEY(id))",
            "CREATE TABLE provider_models (id TEXT NOT NULL, provider_id TEXT NOT NULL, model_id TEXT NOT NULL, display_name TEXT NOT NULL, is_enabled INTEGER NOT NULL, is_built_in INTEGER NOT NULL, sort_order INTEGER NOT NULL, owned_by TEXT, context_window INTEGER, input_modalities_json TEXT NOT NULL, output_modalities_json TEXT NOT NULL, attachment INTEGER, tool_call INTEGER, reasoning INTEGER, structured_output INTEGER, supports_temperature INTEGER, custom_headers_json TEXT NOT NULL, custom_body_json TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(id), FOREIGN KEY(provider_id) REFERENCES model_providers(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX index_provider_models_provider_id ON provider_models(provider_id)",
            "CREATE INDEX index_provider_models_provider_id_sort_order ON provider_models(provider_id, sort_order)",
            "CREATE TABLE runtime_results (run_id TEXT NOT NULL, handoff_id TEXT NOT NULL, handoff_source TEXT NOT NULL, handoff_payload TEXT NOT NULL, dismiss_entry_surface INTEGER NOT NULL, ok INTEGER NOT NULL, content TEXT NOT NULL, error TEXT, reasoning_content TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(run_id))",
            "CREATE TABLE runtime_archive_runs (archive_run_id TEXT NOT NULL, run_id TEXT NOT NULL, handoff_id TEXT NOT NULL, handoff_source TEXT NOT NULL, handoff_payload TEXT NOT NULL, dismiss_entry_surface INTEGER NOT NULL, ok INTEGER NOT NULL, content TEXT NOT NULL, error TEXT, reasoning_content TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(archive_run_id))",
            "CREATE TABLE runtime_archive_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, archive_run_id TEXT NOT NULL, sort_index INTEGER NOT NULL, event_json TEXT NOT NULL, FOREIGN KEY(archive_run_id) REFERENCES runtime_archive_runs(archive_run_id) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX index_runtime_archive_events_archive_run_id ON runtime_archive_events(archive_run_id)",
            "CREATE UNIQUE INDEX index_runtime_archive_events_archive_run_id_sort_index ON runtime_archive_events(archive_run_id, sort_index)",
            "CREATE TABLE skill_registry (skill_id TEXT NOT NULL, enabled INTEGER NOT NULL, source TEXT NOT NULL, install_state TEXT NOT NULL, PRIMARY KEY(skill_id))",
            "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)",
            "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'bd87dd0053b011246cba304c35316f07')",
        )
    }
}
