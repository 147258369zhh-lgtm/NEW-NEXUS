package io.github.mangi.nexo.fork.learning

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import io.github.mangi.nexo.agent.memory.MemoryJob
import io.github.mangi.nexo.agent.memory.MemoryReviewRepository
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LearningMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    @Before fun reset() { LearningDatabase.closeForTests(); context.deleteDatabase("nexo_learning.db") }
    @After fun close() { LearningDatabase.closeForTests() }

    @Test fun versionOneRetainsRulesEvidenceAndVersionsWhenMemoryTablesAreAdded() = runBlocking(Dispatchers.IO) {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name("nexo_learning.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE learning_candidates (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, content_hash TEXT NOT NULL, status TEXT NOT NULL, confidence REAL NOT NULL, source_ref TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, promoted_rule_id TEXT, confirmed_at INTEGER)")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_candidates_content_hash ON learning_candidates(content_hash)")
                    db.execSQL("CREATE INDEX index_learning_candidates_status ON learning_candidates(status)")
                    db.execSQL("CREATE INDEX index_learning_candidates_updated_at ON learning_candidates(updated_at)")
                    db.execSQL("CREATE TABLE learning_evidence (id TEXT NOT NULL PRIMARY KEY, candidate_id TEXT NOT NULL, source_ref TEXT NOT NULL, excerpt_hash TEXT NOT NULL, excerpt TEXT NOT NULL, observed_at INTEGER NOT NULL, FOREIGN KEY(candidate_id) REFERENCES learning_candidates(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_evidence_candidate_id ON learning_evidence(candidate_id)")
                    db.execSQL("CREATE INDEX index_learning_evidence_observed_at ON learning_evidence(observed_at)")
                    db.execSQL("CREATE TABLE learning_rules (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, current_version INTEGER NOT NULL, status TEXT NOT NULL, pinned INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_rules_kind_title ON learning_rules(kind,title)")
                    db.execSQL("CREATE INDEX index_learning_rules_status ON learning_rules(status)")
                    db.execSQL("CREATE TABLE learning_rule_versions (id TEXT NOT NULL PRIMARY KEY, rule_id TEXT NOT NULL, version INTEGER NOT NULL, content TEXT NOT NULL, candidate_id TEXT, reason TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(rule_id) REFERENCES learning_rules(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_rule_versions_rule_id ON learning_rule_versions(rule_id)")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_rule_versions_rule_id_version ON learning_rule_versions(rule_id,version)")
                    db.execSQL("CREATE TABLE learning_feedback (id TEXT NOT NULL PRIMARY KEY, candidate_id TEXT NOT NULL, action TEXT NOT NULL, note TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(candidate_id) REFERENCES learning_candidates(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_feedback_candidate_id ON learning_feedback(candidate_id)")
                    db.execSQL("CREATE INDEX index_learning_feedback_created_at ON learning_feedback(created_at)")
                    db.execSQL("INSERT INTO learning_candidates VALUES ('candidate','procedure','发布检查','发布前运行全部测试','legacy-hash','promoted',0.7,'conversation:a',1,2,'rule',2)")
                    db.execSQL("INSERT INTO learning_evidence VALUES ('evidence','candidate','conversation:a','evidence-hash','发布前运行全部测试',1)")
                    db.execSQL("INSERT INTO learning_rules VALUES ('rule','procedure','发布检查','发布前运行全部测试',1,'active',1,1,2)")
                    db.execSQL("INSERT INTO learning_rule_versions VALUES ('version','rule',1,'发布前运行全部测试','candidate','confirmed-promotion',2)")
                    db.execSQL("INSERT INTO learning_feedback VALUES ('feedback','candidate','confirm','user-confirmed',2)")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        FrameworkSQLiteOpenHelperFactory().create(configuration).use { it.writableDatabase }
        val db = LearningDatabase.get(context)
        val dao = db.learningDao()
        assertEquals("发布前运行全部测试", dao.activeRules().single().content)
        assertTrue(dao.activeRules().single().pinned)
        assertEquals("conversation:a", dao.evidence("candidate").single().sourceRef)
        assertEquals(1, dao.ruleVersions("rule").size)
        assertEquals("", dao.ruleVersions("rule").single().sourceRef)
        assertTrue(dao.ruleChanges("rule").isEmpty())
        assertEquals(1, dao.feedback("candidate").size)
        assertEquals(7, db.openHelper.readableDatabase.version)
        assertEquals("global", dao.activeRules().single().scope)
        assertEquals("global", dao.candidate("candidate")?.scope)
        assertEquals("rule", dao.activeRules().single().id)
        assertTrue(db.skillEvolutionDao().recipes().isEmpty())
        db.memoryDao().insertJob(MemoryJob("job", "conversation:a", "global", "text", 3))
        assertEquals("job", db.memoryDao().nextJob()?.id)
        assertTrue(db.memoryDao().entries().isEmpty())
    }

    @Test fun versionFiveReopensAndBackfillsAnExistingScopedMemory() = runBlocking(Dispatchers.IO) {
        val owner = SubjectMemory.access(conversationId = "migration-a")
        val other = SubjectMemory.access(conversationId = "migration-b")
        val original = LearningDatabase.get(context)
        val repository = MemoryReviewRepository(original) { 1000L }
        val entry = requireNotNull(repository.propose(owner.owner, "long_term", "会议纪要格式", "标题使用深蓝色字体",
            "标题使用深蓝色字体", "migration-source", explicitlyRequested = true))
        // Recreate the v5 shape: drop v6 token table and v7 graph/embedding tables while keeping memory_entries rows.
        original.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE memory_search_tokens")
            execSQL("DROP TABLE memory_edges")
            execSQL("DROP TABLE memory_entities")
            execSQL("DROP TABLE memory_embeddings")
            execSQL("CREATE TABLE memory_entries_v5 (id TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, layer TEXT NOT NULL, topic TEXT NOT NULL, content TEXT NOT NULL, evidence TEXT NOT NULL, source TEXT NOT NULL, fingerprint TEXT NOT NULL, status TEXT NOT NULL, confidence REAL NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, expiresAt INTEGER, conflictIds TEXT NOT NULL, supersedes TEXT NOT NULL)")
            execSQL("INSERT INTO memory_entries_v5 SELECT id, scope, layer, topic, content, evidence, source, fingerprint, status, confidence, createdAt, updatedAt, expiresAt, conflictIds, supersedes FROM memory_entries")
            execSQL("DROP TABLE memory_entries")
            execSQL("ALTER TABLE memory_entries_v5 RENAME TO memory_entries")
            execSQL("CREATE INDEX index_memory_entries_scope ON memory_entries(scope)")
            execSQL("CREATE INDEX index_memory_entries_status ON memory_entries(status)")
            execSQL("CREATE INDEX index_memory_entries_fingerprint ON memory_entries(fingerprint)")
            version = 5
        }
        LearningDatabase.closeForTests()
        val migrated = LearningDatabase.get(context)
        assertEquals(7, migrated.openHelper.readableDatabase.version)
        val loaded = requireNotNull(migrated.memoryDao().entry(entry.id))
        assertEquals(entry.id, loaded.id)
        assertEquals(entry.content, loaded.content)
        assertEquals(entry.scope, loaded.scope)
        assertEquals(entry.resolvedTier(), loaded.resolvedTier())
        assertEquals(listOf(entry.id), MemoryReviewRepository(migrated).search(owner.readable, "深蓝色").map { it.id })
        assertTrue(MemoryReviewRepository(migrated).search(other.readable, "深蓝色").isEmpty())
        assertTrue(migrated.memoryDao().unindexedEntries().isEmpty())
        LearningDatabase.closeForTests()
        assertEquals(listOf(entry.id), MemoryReviewRepository(LearningDatabase.get(context))
            .search(owner.readable, "深蓝色").map { it.id })
    }

    @Test fun versionSixMigratesLosslesslyToVersionSevenWithGraphAndEmbeddingTables() = runBlocking(Dispatchers.IO) {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name("nexo_learning.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE learning_candidates (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, content_hash TEXT NOT NULL, status TEXT NOT NULL, confidence REAL NOT NULL, source_ref TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, promoted_rule_id TEXT, confirmed_at INTEGER, scope TEXT NOT NULL DEFAULT 'global')")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_candidates_scope_content_hash ON learning_candidates(scope,content_hash)")
                    db.execSQL("CREATE INDEX index_learning_candidates_status ON learning_candidates(status)")
                    db.execSQL("CREATE INDEX index_learning_candidates_updated_at ON learning_candidates(updated_at)")
                    db.execSQL("CREATE TABLE learning_evidence (id TEXT NOT NULL PRIMARY KEY, candidate_id TEXT NOT NULL, source_ref TEXT NOT NULL, excerpt_hash TEXT NOT NULL, excerpt TEXT NOT NULL, observed_at INTEGER NOT NULL, FOREIGN KEY(candidate_id) REFERENCES learning_candidates(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_evidence_candidate_id ON learning_evidence(candidate_id)")
                    db.execSQL("CREATE INDEX index_learning_evidence_observed_at ON learning_evidence(observed_at)")
                    db.execSQL("CREATE TABLE learning_rules (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, current_version INTEGER NOT NULL, status TEXT NOT NULL, pinned INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, scope TEXT NOT NULL DEFAULT 'global')")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_rules_scope_kind_title ON learning_rules(scope,kind,title)")
                    db.execSQL("CREATE INDEX index_learning_rules_status ON learning_rules(status)")
                    db.execSQL("CREATE TABLE learning_rule_versions (id TEXT NOT NULL PRIMARY KEY, rule_id TEXT NOT NULL, version INTEGER NOT NULL, content TEXT NOT NULL, candidate_id TEXT, reason TEXT NOT NULL, created_at INTEGER NOT NULL, source_ref TEXT NOT NULL DEFAULT '', FOREIGN KEY(rule_id) REFERENCES learning_rules(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_rule_versions_rule_id ON learning_rule_versions(rule_id)")
                    db.execSQL("CREATE UNIQUE INDEX index_learning_rule_versions_rule_id_version ON learning_rule_versions(rule_id,version)")
                    db.execSQL("CREATE TABLE learning_rule_changes (id TEXT NOT NULL PRIMARY KEY, rule_id TEXT NOT NULL, rule_version INTEGER NOT NULL, change_type TEXT NOT NULL, source_ref TEXT NOT NULL, previous_content TEXT NOT NULL, archived_rules TEXT NOT NULL, created_at INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX index_learning_rule_changes_rule_id ON learning_rule_changes(rule_id)")
                    db.execSQL("CREATE INDEX index_learning_rule_changes_created_at ON learning_rule_changes(created_at)")
                    db.execSQL("CREATE TABLE learning_feedback (id TEXT NOT NULL PRIMARY KEY, candidate_id TEXT NOT NULL, action TEXT NOT NULL, note TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(candidate_id) REFERENCES learning_candidates(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_learning_feedback_candidate_id ON learning_feedback(candidate_id)")
                    db.execSQL("CREATE INDEX index_learning_feedback_created_at ON learning_feedback(created_at)")
                    db.execSQL("CREATE TABLE skill_experiences (runId TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, digest TEXT NOT NULL, tools TEXT NOT NULL, createdAt INTEGER NOT NULL, state TEXT NOT NULL, recipeId TEXT NOT NULL, detail TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE skill_recipes (id TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, body TEXT NOT NULL, tools TEXT NOT NULL, state TEXT NOT NULL, version INTEGER NOT NULL, revision TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE skill_recipe_versions (recipeId TEXT NOT NULL, version INTEGER NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, body TEXT NOT NULL, tools TEXT NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(recipeId, version))")
                    db.execSQL("CREATE TABLE memory_entries (id TEXT NOT NULL PRIMARY KEY, scope TEXT NOT NULL, layer TEXT NOT NULL, topic TEXT NOT NULL, content TEXT NOT NULL, evidence TEXT NOT NULL, source TEXT NOT NULL, fingerprint TEXT NOT NULL, status TEXT NOT NULL, confidence REAL NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, expiresAt INTEGER, conflictIds TEXT NOT NULL, supersedes TEXT NOT NULL)")
                    db.execSQL("CREATE INDEX index_memory_entries_scope ON memory_entries(scope)")
                    db.execSQL("CREATE INDEX index_memory_entries_status ON memory_entries(status)")
                    db.execSQL("CREATE INDEX index_memory_entries_fingerprint ON memory_entries(fingerprint)")
                    db.execSQL("CREATE TABLE memory_jobs (id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, scopes TEXT NOT NULL, text TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL, updatedAt INTEGER NOT NULL, detail TEXT NOT NULL)")
                    db.execSQL("CREATE INDEX index_memory_jobs_status ON memory_jobs(status)")
                    db.execSQL("CREATE INDEX index_memory_jobs_createdAt ON memory_jobs(createdAt)")
                    db.execSQL("CREATE TABLE memory_search_tokens (token TEXT NOT NULL, entryId TEXT NOT NULL, PRIMARY KEY(token, entryId), FOREIGN KEY(entryId) REFERENCES memory_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                    db.execSQL("CREATE INDEX index_memory_search_tokens_entryId ON memory_search_tokens(entryId)")
                    db.execSQL("INSERT INTO memory_entries VALUES ('v6-row','project:nexus','project','推理路线','Nexus -> 本地模型 -> Strata','Nexus -> 本地模型 -> Strata','project:nexus/msg:1','fp-v6','active',0.9,1000,1000,NULL,'','')")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        FrameworkSQLiteOpenHelperFactory().create(configuration).use { it.writableDatabase }
        val db = LearningDatabase.get(context)
        assertEquals(7, db.openHelper.readableDatabase.version)
        val row = requireNotNull(db.memoryDao().entry("v6-row"))
        assertEquals("Nexus -> 本地模型 -> Strata", row.content)
        assertEquals(io.github.zhh_lgtm.nexo.memory.MemoryTier.L2_SPECIALIZED, row.resolvedTier())
        assertEquals(1000L, row.effectiveValidFrom())
        val indexed = io.github.mangi.nexo.agent.memory.MemoryGraphRepository(db).backfillMissingGraphData()
        assertEquals(1, indexed)
        assertTrue(db.memoryDao().allActiveEdges().isNotEmpty())
    }
}
