package io.github.mangi.nexo.ui

import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.navigation.SettingsNavigationHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchCatalogTest {

    private val entries = defaultSettingsSearchEntries()

    @Test
    fun plugin2CenterBelongsToExtensionsGroupNotDataGroup() {
        val pluginMatches = filterSettingsSearchEntries(entries, "plugin")
        val plugin2 = pluginMatches.firstOrNull {
            (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.Plugin2Center
        }
        assertTrue("Plugin2Center must be searchable", plugin2 != null)
        assertEquals("智能体与扩展 / 扩展中心", plugin2!!.group)
        assertEquals("插件与微应用", plugin2.title)
    }

    @Test
    fun searchCoversSpeechConnectorsInboxLanguageArchiveAboutAndWaveR2Entries() {
        assertTrue(
            filterSettingsSearchEntries(entries, "语音 tts").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.SpeechSettings
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "115 邮箱").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.ConnectorCenter
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "待审批 收件箱").any {
                it.target == SettingsSearchTarget.PendingApprovalInbox
            },
        )
        val approvalRoute = filterSettingsSearchEntries(entries, "审批 红线")
            .mapNotNull { it.target as? SettingsSearchTarget.Route }
            .firstOrNull { it.route == AppRoute.Permissions }
        assertTrue("Approval search must target Permissions", approvalRoute != null)
        assertEquals(SettingsNavigationHints.PERMISSIONS_TAB_APPROVAL, approvalRoute!!.permissionsTab)

        val systemChannelRoute = filterSettingsSearchEntries(entries, "无线adb 无障碍")
            .mapNotNull { it.target as? SettingsSearchTarget.Route }
            .firstOrNull { it.route == AppRoute.Permissions }
        assertTrue("System channel search must target Permissions", systemChannelRoute != null)
        assertEquals(SettingsNavigationHints.PERMISSIONS_TAB_SYSTEM, systemChannelRoute!!.permissionsTab)

        assertTrue(
            filterSettingsSearchEntries(entries, "主动建议 早晚报").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.ProactiveAssistant
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "远程开发 ssh webdav").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.LinuxEnvironment
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "微应用 插件").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.Plugin2Center
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "a2a agent").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.A2AAgents
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "会议室设置").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.MeetingSettings
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "语言 手势").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.LanguageAndGestures
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "归档 清理").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.ConversationArchiveSettings
            },
        )
        assertTrue(
            filterSettingsSearchEntries(entries, "关于 更新 诊断").any {
                (it.target as? SettingsSearchTarget.Route)?.route == AppRoute.About
            },
        )
    }

    @Test
    fun blankQueryReturnsEmptyResults() {
        assertTrue(filterSettingsSearchEntries(entries, "").isEmpty())
        assertTrue(filterSettingsSearchEntries(entries, "   ").isEmpty())
    }
}
