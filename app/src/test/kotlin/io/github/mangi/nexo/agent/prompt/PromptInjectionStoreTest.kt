package io.github.mangi.nexo.agent.prompt

import android.app.Application
import io.github.mangi.nexo.agent.runtime.AgentBoundaryStore
import io.github.mangi.nexo.config.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PromptInjectionStoreTest {
    @Before
    fun setUp() {
        Prefs.initLocal(RuntimeEnvironment.getApplication())
        Prefs.localAgentPreferences()!!.edit().clear().commit()
    }

    @Test
    fun legacyStoredSchemaIsMigratedAtomicallyWithoutLosingTemplatesOrBindings() {
        val template = PromptTemplate(
            id = "legacy-template",
            name = "Existing title",
            blocks = listOf(PromptBlock(id = "legacy-block", title = "Existing rule", content = "Preserve this text")),
        )
        val config = PromptInjectionConfig(listOf(template), listOf(PromptScopeBinding(template.id, PromptTarget.GLOBAL)))
        val legacy = config.toJson().put("schema", "eta.prompt-injection").toString()
        val prefs = Prefs.localAgentPreferences()!!
        prefs.edit().putString("agent_prompt_injection_v2", legacy).commit()

        val loaded = PromptInjectionStore.load()

        assertEquals(config.templates, loaded.templates)
        assertEquals(config.bindings, loaded.bindings)
        assertEquals(PromptInjectionConfig.SCHEMA, JSONObject(prefs.getString("agent_prompt_injection_v2", null)).getString("schema"))
        assertFalse(prefs.contains(PromptInjectionStore.CORRUPT_BACKUP_KEY))
    }

    @Test
    fun newConversationDefaultIsCopiedOnceWithoutChangingExistingBindings() {
        val first = PromptTemplate(name = "first", blocks = listOf(PromptBlock(title = "rule", content = "one")))
        val second = PromptTemplate(name = "second", blocks = listOf(PromptBlock(title = "rule", content = "two")))
        assertTrue(PromptInjectionStore.saveTemplate(first))
        assertTrue(PromptInjectionStore.saveTemplate(second))
        assertTrue(PromptInjectionStore.bind(first.id, PromptTarget.NEW_CONVERSATION, PromptInheritance.REPLACE))
        assertTrue(PromptInjectionStore.bindNewConversationDefault("new-a"))
        assertTrue(PromptInjectionStore.bind(second.id, PromptTarget.NEW_CONVERSATION))
        assertTrue(PromptInjectionStore.bindNewConversationDefault("new-a"))
        assertTrue(PromptInjectionStore.bindNewConversationDefault("new-b"))
        assertEquals(first.id, PromptInjectionStore.binding(PromptTarget.conversation("new-a"))?.templateId)
        assertEquals(PromptInheritance.REPLACE, PromptInjectionStore.binding(PromptTarget.conversation("new-a"))?.inheritance)
        assertEquals(second.id, PromptInjectionStore.binding(PromptTarget.conversation("new-b"))?.templateId)
        assertNull(PromptInjectionStore.binding(PromptTarget.conversation("old")))
    }

    @Test
    fun removingConversationBindingKeepsDefaultOtherConversationsAndTemplate() {
        val template = PromptTemplate(name = "default", blocks = listOf(PromptBlock(title = "rule", content = "one")))
        assertTrue(PromptInjectionStore.saveTemplate(template))
        assertTrue(PromptInjectionStore.bind(template.id, PromptTarget.NEW_CONVERSATION))
        assertTrue(PromptInjectionStore.bindNewConversationDefault("deleted"))
        assertTrue(PromptInjectionStore.bindNewConversationDefault("kept"))

        assertTrue(PromptInjectionStore.unbind(PromptTarget.conversation("deleted")))

        assertNull(PromptInjectionStore.binding(PromptTarget.conversation("deleted")))
        assertEquals(template.id, PromptInjectionStore.binding(PromptTarget.conversation("kept"))?.templateId)
        assertEquals(template.id, PromptInjectionStore.binding(PromptTarget.NEW_CONVERSATION)?.templateId)
        assertEquals(template.id, PromptInjectionStore.template(template.id)?.id)
    }

    @Test
    fun oneTemplateCanTargetSeveralIndependentScopesButOneScopeHasOneOwner() {
        val first = PromptTemplate(name = "first", blocks = listOf(PromptBlock(title = "rule", content = "one")))
        val second = PromptTemplate(name = "second", blocks = listOf(PromptBlock(title = "rule", content = "two")))
        assertTrue(PromptInjectionStore.saveTemplate(first))
        assertTrue(PromptInjectionStore.saveTemplate(second))

        val conversation = PromptTarget.conversation("conversation-a")
        val model = PromptTarget.model("provider-a", "deepseek-flash")
        assertTrue(PromptInjectionStore.bind(first.id, model))
        assertTrue(PromptInjectionStore.bind(first.id, conversation))
        assertTrue(PromptInjectionStore.bind(second.id, conversation))

        assertEquals(first.id, PromptInjectionStore.binding(model)?.templateId)
        assertEquals(second.id, PromptInjectionStore.binding(conversation)?.templateId)
        assertEquals(1, PromptInjectionStore.bindingsFor(first.id).size)
    }

    @Test
    fun deletingTemplateAlsoRemovesItsBindings() {
        val template = PromptTemplate(name = "temporary", blocks = listOf(PromptBlock(title = "rule", content = "content")))
        assertTrue(PromptInjectionStore.saveTemplate(template))
        assertTrue(PromptInjectionStore.bind(template.id, PromptTarget.GLOBAL))
        assertTrue(PromptInjectionStore.deleteTemplate(template.id))

        assertNull(PromptInjectionStore.binding(PromptTarget.GLOBAL))
        assertTrue(PromptInjectionStore.templates().isEmpty())
    }

    @Test
    fun nativeConfigurationRoundTripsBlocksAndBindings() {
        val template = PromptTemplate(
            name = "研究助手",
            description = "保持中文和引用",
            blocks = listOf(
                PromptBlock(id = "prefix", title = "工作规则", content = "先取证再回答", order = 10),
                PromptBlock(id = "post", title = "后置提醒", content = "标明不确定性", position = PromptBlockPosition.POST_HISTORY, order = 20),
            ),
            source = "imported",
        )
        val config = PromptInjectionConfig(
            templates = listOf(template),
            bindings = listOf(PromptScopeBinding(template.id, PromptTarget.model("provider-a", "deepseek-flash"))),
        )

        assertTrue(PromptInjectionStore.replace(config))
        val exported = PromptInjectionStore.exportConfig()
        Prefs.localAgentPreferences()!!.edit().remove("agent_prompt_injection_v2").commit()
        assertTrue(PromptInjectionStore.importConfig(exported))

        val restored = PromptInjectionStore.load()
        assertEquals(template.id, restored.templates.single().id)
        assertEquals(2, restored.templates.single().blocks.size)
        assertEquals(PromptBlockPosition.POST_HISTORY, restored.templates.single().blocks[1].position)
        assertEquals(PromptTarget.model("provider-a", "deepseek-flash"), restored.bindings.single().target)
    }

    @Test
    fun legacyBehaviorIsMigratedOnceIntoAGlobalTemplate() {
        assertTrue(AgentBoundaryStore.saveBehavior("回答简洁，先给结论。"))

        val first = PromptInjectionStore.load()
        val second = PromptInjectionStore.load()

        assertEquals("回答简洁，先给结论。", first.templates.single().blocks.single().content)
        assertEquals(PromptTarget.GLOBAL, first.bindings.single().target)
        assertEquals(first.templates.single().id, second.templates.single().id)
    }

    @Test
    fun corruptConfigurationFailsClosedWithoutClearingRawData() {
        Prefs.localAgentPreferences()!!.edit().putString("agent_prompt_injection_v2", "{broken").commit()

        assertTrue(PromptInjectionStore.load().templates.isEmpty())
        assertEquals("{broken", Prefs.localAgentPreferences()!!.getString("agent_prompt_injection_v2", null))
        assertFalse(PromptInjectionStore.importConfig("not json"))
        assertTrue(PromptInjectionStore.saveTemplate(PromptTemplate(
            name = "recovered",
            blocks = listOf(PromptBlock(title = "rule", content = "safe")),
        )))
        assertEquals(
            "{broken",
            Prefs.localAgentPreferences()!!.getString(PromptInjectionStore.CORRUPT_BACKUP_KEY, null),
        )
    }

    @Test
    fun duplicateTemplateIdsResolveDeterministicallyToTheFirstTemplate() {
        val first = PromptTemplate(
            id = "duplicate",
            name = "first",
            blocks = listOf(PromptBlock(title = "rule", content = "first-rule")),
        )
        val second = PromptTemplate(
            id = "duplicate",
            name = "second",
            blocks = listOf(PromptBlock(title = "rule", content = "second-rule")),
        )
        val config = PromptInjectionConfig(
            templates = listOf(first, second),
            bindings = listOf(PromptScopeBinding(first.id, PromptTarget.GLOBAL)),
        )

        assertTrue(PromptInjectionStore.replace(config))
        val restored = PromptInjectionStore.load()
        assertEquals(1, restored.templates.size)
        assertEquals("first-rule", restored.templates.single().blocks.single().content)
    }
}
