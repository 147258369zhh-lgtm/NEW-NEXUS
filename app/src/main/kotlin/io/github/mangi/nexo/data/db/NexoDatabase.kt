package io.github.mangi.nexo.data.db

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import io.github.mangi.nexo.data.repository.ProviderApiKeyCipher

internal const val NEXO_DATABASE_VERSION = 34

@Database(
    entities = [
        AgentTextChunkEntity::class,
        ConversationEntity::class,
        ConversationContextCheckpointEntity::class,
        ConversationMessageEntity::class,
        ConversationStateEntity::class,
        ConversationBranchEntity::class,
        ConversationMessageOriginEntity::class,
        ConversationBranchSetupEntity::class,
        ProviderEntity::class,
        ProviderModelEntity::class,
        RuntimeResultEntity::class,
        RuntimeArchiveRunEntity::class,
        RuntimeArchiveEventEntity::class,
        RuntimeInFlightRunEntity::class,
        RuntimeInFlightEventEntity::class,
        SkillRegistryEntity::class,
        McpServerEntity::class,
        CharacterEntity::class,
        UserPersonaEntity::class,
    ],
    version = NEXO_DATABASE_VERSION,
    exportSchema = true,
)
internal abstract class NexoDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun providerDao(): ProviderDao
    abstract fun runtimeRunDao(): RuntimeRunDao
    abstract fun skillDao(): SkillDao
    abstract fun mcpServerDao(): McpServerDao
    abstract fun characterDao(): CharacterDao

    companion object {
        @Volatile
        private var instance: NexoDatabase? = null

        fun get(context: Context): NexoDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexoDatabase::class.java,
                    "nexo.db",
                )
                    .addMigrations(
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24,
                        MIGRATION_24_25,
                        MIGRATION_25_26,
                        MIGRATION_26_27,
                        MIGRATION_27_28,
                        MIGRATION_28_29,
                        MIGRATION_29_30,
                        MIGRATION_30_31,
                        MIGRATION_31_32,
                        migration32To33(ProviderApiKeyCipher(context)::encrypt),
                        MIGRATION_33_34,
                    )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) { createTextChunkCleanup(db) }
                        override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) { createTextChunkCleanup(db) }
                    })
                    .build()
                    .also { instance = it }
            }

        @VisibleForTesting
        internal fun closeForTests() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        internal val MIGRATION_19_20 = Migration(19, 20) { database ->
            database.execSQL("ALTER TABLE conversation_context_checkpoints ADD COLUMN journal_json TEXT NOT NULL DEFAULT ''")
            database.execSQL("ALTER TABLE runtime_inflight_runs ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'")
            database.execSQL("CREATE TABLE IF NOT EXISTS agent_text_chunks (" +
                "owner_table TEXT NOT NULL, owner_id TEXT NOT NULL, field TEXT NOT NULL, " +
                "chunk_index INTEGER NOT NULL, content TEXT NOT NULL, " +
                "PRIMARY KEY(owner_table, owner_id, field, chunk_index))")
            database.execSQL("UPDATE conversation_context_checkpoints SET journal_json = history_json")
            HistoryPayloadMigration.migrate(database)
            createTextChunkCleanup(database)
        }

        /** Old MCP connections remain explicitly Android; all other tables are unchanged. */
        internal val MIGRATION_30_31 = Migration(30, 31) { database ->
            database.execSQL("ALTER TABLE provider_models ADD COLUMN try_unknown_capabilities INTEGER NOT NULL DEFAULT 0")
        }

        internal val MIGRATION_31_32 = Migration(31, 32) { database ->
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN prompt_optimized_content TEXT")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN prompt_optimization_attempted INTEGER NOT NULL DEFAULT 0")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN prompt_optimization_pending_run_id TEXT")
        }

        internal val MIGRATION_33_34 = Migration(33, 34) { database ->
            database.execSQL("ALTER TABLE runtime_results ADD COLUMN failure_code TEXT")
            database.execSQL("ALTER TABLE runtime_results ADD COLUMN on_device_only INTEGER")
        }

        internal fun migration32To33(encrypt: (String, String) -> String) = Migration(32, 33) { database ->
            database.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
            val columns = database.query("PRAGMA table_info(model_providers)").use { rows ->
                buildSet { while (rows.moveToNext()) add(rows.getString(1)) }
            }
            if ("api_key" in columns) {
                val encrypted = database.query("SELECT id, auth_mode, api_key FROM model_providers WHERE api_key != ''")
                    .use { rows ->
                        buildList {
                            while (rows.moveToNext()) {
                                val id = rows.getString(0)
                                val key = if (rows.getString(1) == "api_key") encrypt(id, rows.getString(2)) else ""
                                add(id to key)
                            }
                        }
                    }
                database.execSQL("ALTER TABLE model_providers RENAME COLUMN api_key TO api_key_ciphertext")
                encrypted.forEach { (id, key) ->
                    database.execSQL("UPDATE model_providers SET api_key_ciphertext = ? WHERE id = ?", arrayOf(key, id))
                }
            } else if ("api_key_ciphertext" !in columns) {
                // Some valid Nexo branches never had an API-key column. Add the target field without
                // querying or rewriting unrelated provider rows, rather than aborting the whole DB upgrade.
                database.execSQL("ALTER TABLE model_providers ADD COLUMN api_key_ciphertext TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_29_30 = Migration(29, 30) { database ->
            database.execSQL("ALTER TABLE mcp_servers ADD COLUMN execution_target TEXT NOT NULL DEFAULT 'android'")
            database.execSQL("ALTER TABLE mcp_servers ADD COLUMN linux_backend TEXT NOT NULL DEFAULT 'chroot'")
        }

        internal val MIGRATION_27_28 = Migration(27, 28) { database ->
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN content_parts_json TEXT NOT NULL DEFAULT '[]'")
        }

        /** 终态 outbox 保存有界暂停摘要，断连后的 drain 才能恢复待答/待批详情。 */
        internal val MIGRATION_28_29 = Migration(28, 29) { database ->
            database.execSQL("ALTER TABLE runtime_results ADD COLUMN pause_json TEXT")
        }

        internal val MIGRATION_20_21 = Migration(20, 21) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN roleplay_json TEXT NOT NULL DEFAULT ''")
            database.execSQL("ALTER TABLE conversations ADD COLUMN revisions_json TEXT NOT NULL DEFAULT ''")
            listOf("runtime_results", "runtime_archive_runs", "runtime_inflight_runs").forEach { table ->
                database.execSQL("ALTER TABLE $table ADD COLUMN rewrite_target_message_id TEXT")
            }
            database.execSQL("CREATE TABLE IF NOT EXISTS roleplay_characters (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, card_json TEXT NOT NULL, " +
                "avatar_path TEXT, archived INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
            database.execSQL("CREATE TABLE IF NOT EXISTS roleplay_user_persona (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL)")
            createTextChunkCleanup(database)
        }

        internal val MIGRATION_21_22 = Migration(21, 22) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN model_id TEXT")
        }

        internal val MIGRATION_22_23 = Migration(22, 23) { database ->
            database.execSQL("ALTER TABLE model_providers ADD COLUMN auth_mode TEXT NOT NULL DEFAULT 'api_key'")
        }

        internal val MIGRATION_23_24 = Migration(23, 24) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0")
        }

        internal val MIGRATION_25_26 = Migration(25, 26) { database ->
            database.execSQL("CREATE TABLE conversation_branch_setups (conversation_id TEXT NOT NULL PRIMARY KEY, setup_id TEXT NOT NULL, " +
                "folder_id TEXT, context_window INTEGER, project_id TEXT, created_at INTEGER NOT NULL, completed_at INTEGER, " +
                "completion_mode TEXT, error_code TEXT, FOREIGN KEY(conversation_id) REFERENCES conversation_branches(conversation_id) ON DELETE CASCADE)")
            database.execSQL("CREATE UNIQUE INDEX index_conversation_branch_setups_setup_id ON conversation_branch_setups(setup_id)")
        }

        internal val MIGRATION_26_27 = Migration(26, 27) { database ->
            database.addColumnIfMissing("mcp_servers", "transport_type", "TEXT NOT NULL DEFAULT 'http'")
            database.addColumnIfMissing("mcp_servers", "stdio_command", "TEXT NOT NULL DEFAULT ''")
            database.addColumnIfMissing("mcp_servers", "stdio_arguments_json", "TEXT NOT NULL DEFAULT '[]'")
            database.addColumnIfMissing("mcp_servers", "launch_command", "TEXT NOT NULL DEFAULT ''")
            database.addColumnIfMissing("mcp_servers", "working_directory", "TEXT NOT NULL DEFAULT ''")
            database.addColumnIfMissing("mcp_servers", "last_checked_at", "INTEGER")
            database.addColumnIfMissing("mcp_servers", "last_healthy_at", "INTEGER")
            database.addColumnIfMissing("mcp_servers", "last_error", "TEXT")
        }

        private fun androidx.sqlite.db.SupportSQLiteDatabase.addColumnIfMissing(
            table: String,
            column: String,
            definition: String,
        ) {
            val exists = query("PRAGMA table_info($table)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                generateSequence { if (cursor.moveToNext()) cursor.getString(nameIndex) else null }
                    .any { it == column }
            }
            if (!exists) execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
        }

        internal val MIGRATION_24_25 = Migration(24, 25) { database ->
            database.execSQL("CREATE TABLE conversation_branches (conversation_id TEXT NOT NULL PRIMARY KEY, " +
                "family_id TEXT NOT NULL, parent_conversation_id TEXT, source_conversation_id TEXT, source_message_id TEXT, " +
                "source_sort_index INTEGER, history_mode TEXT NOT NULL, created_at INTEGER NOT NULL, " +
                "FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE, " +
                "FOREIGN KEY(parent_conversation_id) REFERENCES conversations(id) ON DELETE SET NULL)")
            database.execSQL("CREATE INDEX index_conversation_branches_family_id ON conversation_branches(family_id)")
            database.execSQL("CREATE INDEX index_conversation_branches_parent_conversation_id ON conversation_branches(parent_conversation_id)")
            database.execSQL("CREATE TABLE conversation_message_origins (message_id TEXT NOT NULL PRIMARY KEY, " +
                "conversation_id TEXT NOT NULL, source_conversation_id TEXT NOT NULL, source_message_id TEXT NOT NULL, " +
                "source_sort_index INTEGER NOT NULL, " +
                "FOREIGN KEY(message_id) REFERENCES conversation_messages(id) ON DELETE CASCADE, " +
                "FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE)")
            database.execSQL("CREATE INDEX index_conversation_message_origins_conversation_id ON conversation_message_origins(conversation_id)")
        }

        private fun createTextChunkCleanup(database: androidx.sqlite.db.SupportSQLiteDatabase) {
            mapOf("runtime_results" to "run_id", "runtime_archive_runs" to "archive_run_id",
                "runtime_inflight_runs" to "run_id", "conversation_context_checkpoints" to "conversation_id",
                "conversation_messages" to "id", "conversations" to "id")
                .plus(if (database.version >= 21 || database.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'roleplay_characters'"
                ).use { it.moveToFirst() }) mapOf("roleplay_characters" to "id", "roleplay_user_persona" to "id") else emptyMap())
                .forEach { (table, key) ->
                    database.execSQL("CREATE TRIGGER IF NOT EXISTS ${table}_text_cleanup AFTER DELETE ON $table " +
                        "BEGIN DELETE FROM agent_text_chunks WHERE owner_table = '$table' AND owner_id = OLD.$key; END")
                }
        }

        internal val MIGRATION_18_19 = Migration(18, 19) { database ->
            listOf("runtime_results", "runtime_archive_runs", "runtime_inflight_runs").forEach { table ->
                database.execSQL("ALTER TABLE $table ADD COLUMN context_snapshot_json TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE $table ADD COLUMN operation TEXT NOT NULL DEFAULT 'chat'")
            }
        }

        internal val MIGRATION_6_7 = Migration(6, 7) { database ->
            database.execSQL(
                "ALTER TABLE runtime_results ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'"
            )
            database.execSQL(
                "ALTER TABLE runtime_archive_runs ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_16_17 = Migration(16, 17) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS mcp_servers (" +
                    "id TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "url TEXT NOT NULL, " +
                    "enabled INTEGER NOT NULL, " +
                    "protocol_mode TEXT NOT NULL, " +
                    "authorization_type TEXT NOT NULL, " +
                    "tools_json TEXT NOT NULL, " +
                    "enabled_tool_names_json TEXT NOT NULL, " +
                    "created_at INTEGER NOT NULL, " +
                    "sort_order INTEGER NOT NULL, " +
                    "last_refreshed_at INTEGER, " +
                    "last_protocol_version TEXT, " +
                    "PRIMARY KEY(id))"
            )
        }

        internal val MIGRATION_17_18 = Migration(17, 18) { database ->
            database.execSQL("ALTER TABLE mcp_servers ADD COLUMN tools_expire_at INTEGER")
        }

        internal val MIGRATION_7_8 = Migration(7, 8) { database ->
            database.execSQL(
                "ALTER TABLE conversations ADD COLUMN " +
                    "applied_runtime_run_ids_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_8_9 = Migration(8, 9) { database ->
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'"
            )
            database.execSQL(
                "UPDATE provider_models SET source = 'catalog' WHERE is_built_in = 1"
            )
            // 旧版“添加自定义模型”会在打开编辑框时提前落下一条空记录。
            database.execSQL("DELETE FROM provider_models WHERE TRIM(model_id) = ''")
            // 只清理由旧版“新建对话”产生、且用户从未真正使用或命名过的占位记录。
            database.execSQL(
                "DELETE FROM conversations " +
                    "WHERE title = '新对话' " +
                    "AND TRIM(history_json) = '[]' " +
                    "AND TRIM(applied_runtime_run_ids_json) = '[]' " +
                    "AND NOT EXISTS (" +
                    "SELECT 1 FROM conversation_messages " +
                    "WHERE conversation_messages.conversation_id = conversations.id)"
            )
            database.execSQL(
                "DELETE FROM conversation_state WHERE selected_conversation_id NOT IN " +
                    "(SELECT id FROM conversations)"
            )
        }

        internal val MIGRATION_9_10 = Migration(9, 10) { database ->
            database.execSQL(
                "ALTER TABLE conversations ADD COLUMN " +
                    "reasoning_effort TEXT NOT NULL DEFAULT 'default'"
            )
            database.execSQL(
                "UPDATE conversations SET reasoning_effort = " +
                    "CASE WHEN thinking_enabled = 1 THEN 'default' ELSE 'off' END"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN " +
                    "reasoning_capabilities_json TEXT NOT NULL DEFAULT 'null'"
            )
        }

        internal val MIGRATION_10_11 = Migration(10, 11) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS conversation_context_checkpoints (" +
                    "conversation_id TEXT NOT NULL, " +
                    "history_json TEXT NOT NULL, " +
                    "PRIMARY KEY(conversation_id), " +
                    "FOREIGN KEY(conversation_id) REFERENCES conversations(id) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            database.execSQL(
                "INSERT INTO conversation_context_checkpoints (conversation_id, history_json) " +
                    "SELECT id, history_json FROM conversations"
            )
            // SQL 内搬移完整正文；后续分块迁移负责行大小，不能因旧字段过大丢弃历史。
            database.execSQL("UPDATE conversations SET history_json = '[]'")
        }

        internal val MIGRATION_11_12 = Migration(11, 12) { database ->
            database.execSQL(
                "ALTER TABLE conversation_messages ADD COLUMN " +
                    "is_edited INTEGER NOT NULL DEFAULT 0"
            )
        }

        internal val MIGRATION_12_13 = Migration(12, 13) { database ->
            database.execSQL(
                "ALTER TABLE model_providers ADD COLUMN " +
                    "hosted_web_search_enabled INTEGER NOT NULL DEFAULT 0"
            )
        }

        internal val MIGRATION_13_14 = Migration(13, 14) { database ->
            database.execSQL(
                "ALTER TABLE runtime_archive_runs ADD COLUMN " +
                    "user_image_previews_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_14_15 = Migration(14, 15) { database ->
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN context_window_override INTEGER"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN reasoning_override INTEGER"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN " +
                    "reasoning_capabilities_override_json TEXT NOT NULL DEFAULT 'null'"
            )
        }

        internal val MIGRATION_15_16 = Migration(15, 16) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS runtime_inflight_runs (" +
                    "run_id TEXT NOT NULL, " +
                    "owner_instance_id TEXT NOT NULL, " +
                    "handoff_id TEXT NOT NULL, " +
                    "handoff_source TEXT NOT NULL, " +
                    "handoff_payload TEXT NOT NULL, " +
                    "dismiss_entry_surface INTEGER NOT NULL, " +
                    "created_at INTEGER NOT NULL, " +
                    "updated_at INTEGER NOT NULL, " +
                    "PRIMARY KEY(run_id))"
            )
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS runtime_inflight_events (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "run_id TEXT NOT NULL, " +
                    "sort_index INTEGER NOT NULL, " +
                    "event_json TEXT NOT NULL, " +
                    "FOREIGN KEY(run_id) REFERENCES runtime_inflight_runs(run_id) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            database.execSQL(
                "CREATE INDEX IF NOT EXISTS index_runtime_inflight_events_run_id " +
                    "ON runtime_inflight_events(run_id)"
            )
            database.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                    "index_runtime_inflight_events_run_id_sort_index " +
                    "ON runtime_inflight_events(run_id, sort_index)"
            )
        }
    }
}
