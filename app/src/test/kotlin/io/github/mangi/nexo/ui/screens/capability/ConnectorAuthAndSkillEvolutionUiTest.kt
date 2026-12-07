package io.github.mangi.nexo.ui.screens.capability

import android.app.Application
import io.github.mangi.nexo.agent.connector.MailAccountStatus
import io.github.mangi.nexo.agent.connector.MailLogin
import io.github.mangi.nexo.agent.skill.SkillEvolutionOverviewItem
import io.github.mangi.nexo.ui.screens.skills.filterEvolvedInstalledSkills
import io.github.zhh_lgtm.nexo.kernel.api.SkillEvolutionTriggerKind
import io.github.zhh_lgtm.nexo.kernel.api.SkillImmutableVersion
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ConnectorAuthAndSkillEvolutionUiTest {
    @Test
    fun cloudDriveAuthStateHandlesConnectedExpiredRefreshAndMalformed() {
        val now = 1_700_000_000_000L
        assertEquals(
            ConnectorServiceAuthState.DISCONNECTED,
            resolveCloudDriveAuthState(null, is115 = true, nowEpochMs = now),
        )
        val valid123 = JSONObject().put("token", "abc").put("expires", now + 60_000L).toString()
        assertEquals(
            ConnectorServiceAuthState.CONNECTED,
            resolveCloudDriveAuthState(valid123, is115 = false, nowEpochMs = now),
        )
        val expired123 = JSONObject().put("token", "abc").put("expires", now - 60_000L).toString()
        assertEquals(
            ConnectorServiceAuthState.NEEDS_REAUTH,
            resolveCloudDriveAuthState(expired123, is115 = false, nowEpochMs = now),
        )
        val expired115WithRefresh = JSONObject()
            .put("token", "abc")
            .put("expires", now - 60_000L)
            .put("refresh", "refresh-token-valid")
            .toString()
        assertEquals(
            ConnectorServiceAuthState.CONNECTED,
            resolveCloudDriveAuthState(expired115WithRefresh, is115 = true, nowEpochMs = now),
        )
        assertEquals(
            ConnectorServiceAuthState.NEEDS_REAUTH,
            resolveCloudDriveAuthState("{not-json", is115 = true, nowEpochMs = now),
        )
    }

    @Test
    fun mailAuthStateDetectsConnectedDisconnectedAndOutlookReauth() {
        assertEquals(
            ConnectorServiceAuthState.DISCONNECTED,
            resolveMailAuthState("qq_mail", account = null).state,
        )
        val qq = MailAccountStatus("user@qq.com", MailLogin.CODE)
        val qqStatus = resolveMailAuthState("qq_mail", account = qq)
        assertEquals(ConnectorServiceAuthState.CONNECTED, qqStatus.state)
        assertEquals("user@qq.com", qqStatus.detail)

        val outlookNoClient = MailAccountStatus("u@outlook.com", MailLogin.APP_PASSWORD, outlookClientId = null)
        assertEquals(
            ConnectorServiceAuthState.NEEDS_REAUTH,
            resolveMailAuthState("outlook_mail", account = outlookNoClient).state,
        )
        assertEquals(
            ConnectorServiceAuthState.NEEDS_REAUTH,
            resolveMailAuthState("qq_mail", account = null, readFailed = true).state,
        )
    }

    @Test
    fun evolvedInstalledSkillsRemainVisibleOutsideRecipes() {
        val version = SkillImmutableVersion(
            skillId = "github-pdf-helper",
            version = 2,
            parentVersion = 1,
            title = "PDF Helper",
            description = "Desc",
            body = "Body",
            tools = emptyList(),
            contentSha256 = "a".repeat(64),
            triggerKind = SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION,
            evidenceRunId = "run-1",
            createdAtMs = 1_700_000_000_000L,
        )
        val tracked = listOf(
            SkillEvolutionOverviewItem("auto-recipe-1", "Recipe", "", "recipe", true, 1, 0, listOf(version.copy(skillId = "auto-recipe-1"))),
            SkillEvolutionOverviewItem("github-pdf-helper", "PDF Helper", "Desc", "user", true, 2, 0, listOf(version)),
            SkillEvolutionOverviewItem("untouched-skill", "Untouched", "", "user", true, 0, 0, emptyList()),
        )
        val filtered = filterEvolvedInstalledSkills(tracked, recipeIds = setOf("auto-recipe-1"))
        assertEquals(listOf("github-pdf-helper"), filtered.map { it.skillId })
    }
}
