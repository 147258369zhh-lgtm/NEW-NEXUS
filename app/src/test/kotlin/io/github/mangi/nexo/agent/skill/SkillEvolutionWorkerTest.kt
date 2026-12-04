package io.github.mangi.nexo.agent.skill

import android.app.Application
import android.content.ComponentName
import androidx.work.ListenableWorker.Result
import io.github.mangi.nexo.agent.cloud.CloudAtomicFileRenameShadow
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.model.ModelCandidateBinding
import io.github.mangi.nexo.data.model.ModelCandidateSettings
import io.github.mangi.nexo.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.fork.learning.LearningDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, shadows = [CloudAtomicFileRenameShadow::class])
class SkillEvolutionWorkerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val dao get() = LearningDatabase.get(app).skillEvolutionDao()
    private val driver by lazy { SkillWorkerTestDriver(app) }

    @Before fun setup() = runBlocking {
        shadowOf(app).declareComponentUnbindable(ComponentName(app, "androidx.room.MultiInstanceInvalidationService"))
        resetSkillTestLearningDatabase(app)
        resetSkillTestDatabase(app)
        SkillRuntime.resetForTests()
        SettingsDataStore.init(app)
        ProviderRepository.init(app, io.github.mangi.nexo.data.repository.testProviderApiKeyCipher())
        val model = Model(id = "review-test", modelId = "review-fixture", displayName = "预算复盘")
        val provider = OpenAiCompatibleProviderSetting(id = "worker-fixture", name = "Worker fixture",
            baseUrl = "https://example.invalid/v1", apiKey = "fixture", models = listOf(model))
        ProviderRepository.addProvider(provider)
        SettingsDataStore.setModelCandidateSettings(ModelCandidateSettings(globalOrder = true,
            candidates = listOf(ModelCandidateBinding(provider.id, model.id))))
        SkillEvolution.setAutoPublish(app, true)
    }

    @After fun close() {
        driver.close()
        SkillRuntime.resetForTests()
        LearningDatabase.closeForTests()
        NexoDatabase.closeForTests()
    }

    @Test fun timeoutRetriesAfterAnotherBudgetReviewAndPublishesTheSameSkill() = runBlocking {
        val first = experience("budget-a", 12)
        val second = experience("budget-b", 19)
        dao.insert(first)
        dao.insert(second)
        val owners = mutableListOf<String>()
        val host = driver.runtimeHost { request ->
            val handoff = checkNotNull(request.handoff)
            assertEquals("skill_evolution", handoff.source)
            assertEquals(AgentRuntimeWire.OP_MODEL_TASK, request.operation)
            assertEquals("review-fixture", request.config.model)
            val owner = JSONObject(handoff.payload).getString("owner_id")
            owners += owner
            val digest = JSONObject(request.prompt)
            val source = listOf(first, second).single { it.runId == owner }
            assertEquals(JSONObject(source.digest).getJSONArray("verified_tool_results").toString(),
                digest.getJSONArray("verified_tool_results").toString())
            when (owners.size) {
                1 -> AgentRuntimeWire.RunResult(request.runId, false, "", failureCode = "MODEL_TIMEOUT")
                2 -> AgentRuntimeWire.RunResult(request.runId, true, """{"reusable":false}""")
                3 -> AgentRuntimeWire.RunResult(request.runId, true, PROPOSAL)
                else -> error("Unexpected review request: $owners")
            }
        }

        assertEquals(Result.retry(), driver.runWorker(host, attempt = 0))
        assertEquals(listOf(first.runId, second.runId), owners)
        assertEquals(first.copy(state = "retry_timeout"), dao.next())
        assertEquals(1, dao.queued())
        val ignored = checkNotNull(dao.experience(second.runId))
        assertEquals("ignored", ignored.state)
        assertTrue(ignored.recipeId.isEmpty())
        assertTrue(dao.recipes().isEmpty())

        LearningDatabase.closeForTests()
        assertEquals(Result.success(), driver.runWorker(host, attempt = 1))
        assertEquals(listOf(first.runId, second.runId, first.runId), owners)
        assertEquals(0, dao.queued())
        assertEquals(ignored, dao.experience(second.runId))
        val published = dao.recipes().single()
        val accepted = checkNotNull(dao.experience(first.runId))
        assertEquals("accepted", accepted.state)
        assertEquals(published.id, accepted.recipeId)
        assertEquals(listOf(first.runId), dao.evidence(published.id).filter { it.state == "accepted" }.map { it.runId })
        assertEquals(JSONObject(first.digest).getJSONArray("verified_tool_results").toString(),
            JSONObject(accepted.digest).getJSONArray("verified_tool_results").toString())
        assertEquals(listOf(1), dao.versions(published.id).map { it.version })
        val active = checkNotNull(SkillEvolution.runtimeRecipe(app, published.id)) { SkillEvolution.notice(app).orEmpty() }
        assertTrue(SkillRuntime.createIndexService(app).enabledAtRevision(published.id, active.revision))
    }

    private fun experience(runId: String, points: Int): SkillExperience {
        val csv = "category,points\ntravel,$points\n"
        val receipts = JSONArray()
            .put(JSONObject().put("tool", "stat_file").put("result", "size_bytes=${csv.toByteArray().size}"))
            .put(JSONObject().put("tool", "read_file").put("result", csv))
        val digest = JSONObject().put("task", "核对虚构预算表的类别与点数")
            .put("on_device_only", false).put("verified_tool_results", receipts)
        return SkillExperience(runId, SkillEvolution.OWNER_WORKFLOW_SCOPE, digest.toString(), "stat_file\nread_file", 1L)
    }

    private companion object {
        const val PROPOSAL = """{"reusable":true,"key":"fictional-budget-review","title":"模拟预算表核对",
            "scenario":"核对模拟预算表，并按类别汇总测试点数","triggers":"收到同类模拟预算表核对请求",
            "inputs":"工作区内的虚构预算样本","steps":[{"instruction":"核对输入文件大小","tools":["stat_file"]},
            {"instruction":"读取样本并按类别汇总测试点数","tools":["read_file"]}],"outputs":"列出各类别的点数",
            "verification":"将各类小计之和与逐行累加的总点数对照，两者相等才通过","cautions":"仅读取样本，保留原始文件"}"""
    }
}
