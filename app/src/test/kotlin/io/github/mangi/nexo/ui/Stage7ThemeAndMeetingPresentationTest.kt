package io.github.mangi.nexo.ui

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.nexo.agent.plugin2.PluginThemeCssInjector
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.model.AppearanceSkin
import io.github.mangi.nexo.data.model.AppearanceThemeMode
import io.github.mangi.nexo.fork.meeting.MeetingAuthorType
import io.github.mangi.nexo.fork.meeting.MeetingMessageEntity
import io.github.mangi.nexo.fork.meeting.MeetingParticipantEntity
import io.github.mangi.nexo.fork.meeting.MeetingRoomEntity
import io.github.mangi.nexo.fork.meeting.MeetingRoomSnapshot
import io.github.mangi.nexo.fork.meeting.MeetingRoomStatus
import io.github.mangi.nexo.fork.meeting.toUiState
import io.github.mangi.nexo.ui.app.AgentAppTheme
import io.github.mangi.nexo.ui.components.MeetingCompactSpeechCard
import io.github.mangi.nexo.ui.components.MeetingSpeechDigestExtractor
import io.github.mangi.nexo.ui.components.ThemeSkinSelectorCard
import io.github.mangi.nexo.ui.screens.meeting.MeetingStageConsensusCard
import io.github.mangi.nexo.ui.screens.meeting.MeetingStageConsensusProjector
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest.Panel
import io.github.mangi.nexo.ui.screens.plugin2.LivePluginThemeState
import io.github.mangi.nexo.ui.screens.plugin2.rememberLivePluginThemeState
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.basic.Text

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Stage7ThemeAndMeetingPresentationTest {

    @Test
    fun themeSkinSelectorCardSwitchesSkinThemeModeAndOpensFullAppearance() {
        var appearance by mutableStateOf(
            AppearanceSettings(skin = AppearanceSkin.CLASSIC, themeMode = AppearanceThemeMode.LIGHT, blurEnabled = false),
        )
        var openedFull = false
        val pickedSkins = mutableListOf<AppearanceSkin>()
        val pickedModes = mutableListOf<AppearanceThemeMode>()

        Panel {
            AgentAppTheme(appearance = appearance, applyInterfaceScale = false) {
                ThemeSkinSelectorCard(
                    appearance = appearance,
                    onSelectSkin = { skin ->
                        pickedSkins += skin
                        appearance = appearance.copy(skin = skin)
                    },
                    onSelectThemeMode = { mode ->
                        pickedModes += mode
                        appearance = appearance.copy(themeMode = mode)
                    },
                    onOpenFullAppearance = { openedFull = true },
                )
            }
        }.use { panel ->
            panel.await { "外观与材质" in panel.texts() && "液态玻璃" in panel.texts() }
            panel.click("液态玻璃")
            assertEquals(listOf(AppearanceSkin.LIQUID_GLASS), pickedSkins)
            panel.click("深色")
            assertEquals(listOf(AppearanceThemeMode.DARK), pickedModes)
            panel.click("高级定制")
            assertTrue(openedFull)
        }
    }

    @Test
    fun meetingCompactSpeechCardTogglesCollapsedDigestToExpandedMarkdownAndConsensusCardExpands() {
        val fullSpeech = """
            ## 架构评审结论
            我们建议立即采用统一的双主题令牌体系来消除边框与圆角割裂问题。

            - 第一项收益：Classic 与 Liquid Glass 共享同一套同心圆角与 0.5dp 发丝线。
            - 第二项收益：WebView 在切换主题时实时注入 CSS 变量且无首帧闪烁。
            - 第三项收益：移动端小屏下长发言自动收起为精炼卡片，随时展开全文。
        """.trimIndent()
        val digest = requireNotNull(MeetingSpeechDigestExtractor.extract(fullSpeech))
        var expanded by mutableStateOf(false)

        val roomId = "room-ui-1"
        val room = MeetingRoomEntity(roomId, "评审会", "host", MeetingRoomStatus.WAITING_FOR_USER, 1L, 2L)
        val participants = listOf(
            MeetingParticipantEntity(roomId, "host", "主持人", "统筹", isHost = true, enabled = true, sortOrder = 0),
            MeetingParticipantEntity(roomId, "dev", "工程师", "开发", isHost = false, enabled = true, sortOrder = 1),
        )
        val summaryMsg = MeetingMessageEntity("sum-1", roomId, 0, MeetingAuthorType.HOST, "host", "主持人", fullSpeech, createdAt = 2L)
        val roomState = MeetingRoomSnapshot(room, participants, listOf(summaryMsg), emptyList(), emptyList()).toUiState()
        val consensus = MeetingStageConsensusProjector.project(roomState)

        Panel(skin = AppearanceSkin.LIQUID_GLASS) {
            androidx.compose.foundation.layout.Column {
                MeetingStageConsensusCard(
                    state = roomState,
                    consensus = consensus,
                    selectedParticipant = participants.first(),
                    onParticipantClick = {},
                    onOpenParticipantDetails = {},
                    onJumpToSummary = {},
                    onOpenManagement = {},
                    onStop = {},
                )
                MeetingCompactSpeechCard(
                    digest = digest,
                    roleBadge = "主持人 · 阶段总结",
                    isSummary = true,
                    previewLines = 3,
                    rawContent = fullSpeech,
                    expanded = expanded,
                    onToggleExpanded = { expanded = !expanded },
                    expandedContent = { Text("FULL_EXPANDED_MARKDOWN_MARKER") },
                )
            }
        }.use { panel ->
            panel.await { "本轮已收敛" in panel.texts() && "展开全文" in panel.texts() }
            assertFalse("FULL_EXPANDED_MARKDOWN_MARKER" in panel.texts())
            assertTrue(panel.texts().any { it.contains(digest.thesis.take(12)) })

            panel.click("展开全文")
            panel.await { "FULL_EXPANDED_MARKDOWN_MARKER" in panel.texts() && "收起" in panel.texts() }

            panel.click("收起")
            panel.await { "展开全文" in panel.texts() && "FULL_EXPANDED_MARKDOWN_MARKER" !in panel.texts() }

            panel.click("阶段共识")
            panel.await { "定位完整结论" in panel.texts() }
        }
    }

    @Test
    fun livePluginThemeStateUpdatesCssAndScriptWithoutRecreatingHolder() {
        var appearance by mutableStateOf(
            AppearanceSettings(
                skin = AppearanceSkin.CLASSIC,
                themeMode = AppearanceThemeMode.LIGHT,
                blurEnabled = false,
            ),
        )
        var capturedHolder: LivePluginThemeState? = null
        var firstHolder: LivePluginThemeState? = null

        Panel {
            AgentAppTheme(appearance = appearance, applyInterfaceScale = false) {
                val live = rememberLivePluginThemeState()
                SideEffect {
                    if (firstHolder == null) firstHolder = live
                    capturedHolder = live
                }
            }
        }.use { panel ->
            panel.await { capturedHolder?.tokens?.skin == PluginThemeSkin.CLASSIC }
            val initial = requireNotNull(firstHolder)
            assertFalse(initial.tokens.isDark)
            assertTrue(initial.rootCss.contains("--nexo-skin: classic;"))

            appearance = appearance.copy(
                skin = AppearanceSkin.LIQUID_GLASS,
                glassStyle = AppearanceGlassStyle.CLEAR,
                themeMode = AppearanceThemeMode.DARK,
            )
            panel.await { capturedHolder?.tokens?.skin == PluginThemeSkin.LIQUID_GLASS && capturedHolder?.tokens?.isDark == true }

            assertSame("Theme holder must stay stable without recreating WebView", initial, capturedHolder)
            val updated = requireNotNull(capturedHolder)
            assertTrue(updated.tokens.glassOpacity < 0.90f)
            assertTrue(updated.rootCss.contains(":root:not([data-nexo-skin=\"classic\"]) .nexo-glass"))
            val script = PluginThemeCssInjector.liveUpdateScript(updated.tokens)
            assertNotNull(script)
            assertTrue(script.contains("dataset.nexoSkin=\"liquid_glass\""))
            assertTrue(script.contains("dataset.nexoDark=\"true\""))
        }
    }
}
