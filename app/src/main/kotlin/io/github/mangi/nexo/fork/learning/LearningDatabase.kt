package io.github.mangi.nexo.fork.learning

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.mangi.nexo.agent.memory.MemoryAutomationDao
import io.github.mangi.nexo.agent.memory.MemoryEmbeddingRow
import io.github.mangi.nexo.agent.memory.MemoryEntityEdge
import io.github.mangi.nexo.agent.memory.MemoryEntityNode
import io.github.mangi.nexo.agent.memory.MemoryEntry
import io.github.mangi.nexo.agent.memory.MemoryJob

internal const val LEARNING_DATABASE_VERSION = 7

@Database(
    entities = [
        LearningCandidateEntity::class,
        LearningEvidenceEntity::class,
        LearningRuleEntity::class,
        LearningRuleVersionEntity::class,
        LearningRuleChangeEntity::class,
        LearningFeedbackEntity::class,
        MemoryEntry::class,
        MemoryJob::class,
        io.github.mangi.nexo.agent.memory.MemorySearchToken::class,
        MemoryEntityNode::class,
        MemoryEntityEdge::class,
        MemoryEmbeddingRow::class,
        io.github.mangi.nexo.agent.skill.SkillExperience::class,
        io.github.mangi.nexo.agent.skill.SkillRecipe::class,
        io.github.mangi.nexo.agent.skill.SkillRecipeVersion::class,
    ],
    version = LEARNING_DATABASE_VERSION,
    exportSchema = true,
)
internal abstract class LearningDatabase : RoomDatabase() {
    abstract fun learningDao(): LearningDao
    abstract fun memoryDao(): MemoryAutomationDao
    val memoryIndexGate = kotlinx.coroutines.sync.Mutex()
    @Volatile var memoryIndexReady: Boolean = false
    abstract fun skillEvolutionDao(): io.github.mangi.nexo.agent.skill.SkillEvolutionDao

    companion object {
        @Volatile
        private var instance: LearningDatabase? = null

        fun get(context: Context): LearningDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LearningDatabase::class.java,
                    "nexo_learning.db",
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                ).build().also { instance = it }
            }

        @VisibleForTesting
        internal fun closeForTests() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN tier TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN domain TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN importance REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN stability REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN accessCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN lastAccessedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN validFrom INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN validTo INTEGER")
                db.execSQL("ALTER TABLE memory_entries ADD COLUMN sourceRef TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS memory_entities (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "canonicalName TEXT NOT NULL, " +
                        "displayName TEXT NOT NULL, " +
                        "kind TEXT NOT NULL, " +
                        "scope TEXT NOT NULL, " +
                        "mentionCount INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_memory_entities_canonicalName ON memory_entities(canonicalName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_entities_scope ON memory_entities(scope)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS memory_edges (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "sourceEntityId TEXT NOT NULL, " +
                        "targetEntityId TEXT NOT NULL, " +
                        "relation TEXT NOT NULL, " +
                        "weight REAL NOT NULL, " +
                        "entryId TEXT NOT NULL, " +
                        "scope TEXT NOT NULL, " +
                        "validFrom INTEGER NOT NULL, " +
                        "validTo INTEGER, " +
                        "createdAt INTEGER NOT NULL, " +
                        "FOREIGN KEY(entryId) REFERENCES memory_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_edges_sourceEntityId ON memory_edges(sourceEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_edges_targetEntityId ON memory_edges(targetEntityId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_edges_entryId ON memory_edges(entryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_edges_scope ON memory_edges(scope)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS memory_embeddings (" +
                        "entryId TEXT NOT NULL PRIMARY KEY, " +
                        "modelId TEXT NOT NULL, " +
                        "dimension INTEGER NOT NULL, " +
                        "vectorBlob BLOB NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "FOREIGN KEY(entryId) REFERENCES memory_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS memory_search_tokens (token TEXT NOT NULL, entryId TEXT NOT NULL, PRIMARY KEY(token, entryId), FOREIGN KEY(entryId) REFERENCES memory_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_search_tokens_entryId ON memory_search_tokens(entryId)")
            }
        }

        // Never infer ownership from legacy prose/source_ref. Preserve every row and version.
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE learning_candidates ADD COLUMN scope TEXT NOT NULL DEFAULT 'global'")
                db.execSQL("ALTER TABLE learning_rules ADD COLUMN scope TEXT NOT NULL DEFAULT 'global'")
                db.execSQL("DROP INDEX IF EXISTS index_learning_candidates_content_hash")
                db.execSQL("CREATE UNIQUE INDEX index_learning_candidates_scope_content_hash ON learning_candidates(scope,content_hash)")
                db.execSQL("DROP INDEX IF EXISTS index_learning_rules_kind_title")
                db.execSQL("CREATE UNIQUE INDEX index_learning_rules_scope_kind_title ON learning_rules(scope,kind,title)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE skill_experiences (runId TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, digest TEXT NOT NULL, tools TEXT NOT NULL, createdAt INTEGER NOT NULL, state TEXT NOT NULL, recipeId TEXT NOT NULL, detail TEXT NOT NULL)")
                db.execSQL("CREATE TABLE skill_recipes (id TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, body TEXT NOT NULL, tools TEXT NOT NULL, state TEXT NOT NULL, version INTEGER NOT NULL, revision TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE skill_recipe_versions (recipeId TEXT NOT NULL, version INTEGER NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, body TEXT NOT NULL, tools TEXT NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(recipeId, version))")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS learning_rule_changes (id TEXT NOT NULL PRIMARY KEY, rule_id TEXT NOT NULL, rule_version INTEGER NOT NULL, change_type TEXT NOT NULL, source_ref TEXT NOT NULL, previous_content TEXT NOT NULL, archived_rules TEXT NOT NULL, created_at INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_learning_rule_changes_rule_id ON learning_rule_changes(rule_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_learning_rule_changes_created_at ON learning_rule_changes(created_at)")
                db.execSQL("ALTER TABLE learning_rule_versions ADD COLUMN source_ref TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS memory_entries (id TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, layer TEXT NOT NULL, topic TEXT NOT NULL, content TEXT NOT NULL, evidence TEXT NOT NULL, source TEXT NOT NULL, fingerprint TEXT NOT NULL, status TEXT NOT NULL, confidence REAL NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, expiresAt INTEGER, conflictIds TEXT NOT NULL, supersedes TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_entries_scope ON memory_entries(scope)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_entries_status ON memory_entries(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_entries_fingerprint ON memory_entries(fingerprint)")
                db.execSQL("CREATE TABLE IF NOT EXISTS memory_jobs (id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, scopes TEXT NOT NULL, text TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL, updatedAt INTEGER NOT NULL, detail TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_jobs_status ON memory_jobs(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_jobs_createdAt ON memory_jobs(createdAt)")
            }
        }
    }
}
