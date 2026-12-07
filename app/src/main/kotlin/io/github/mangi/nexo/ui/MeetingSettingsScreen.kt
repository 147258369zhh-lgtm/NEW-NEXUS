package io.github.mangi.nexo.ui

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.subagent.SubagentProfile
import io.github.mangi.nexo.agent.subagent.SubagentProfileCatalog
import io.github.mangi.nexo.data.model.SubagentSettings
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.fork.meeting.MeetingSettingsStore
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoSettingsGroup
import io.github.mangi.nexo.ui.components.NexoSettingsSectionTitle
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference

private val meetingParallelPresets = listOf(1, 2, 3, 4, 5, 6, 7, 8)
private val meetingSummaryLinePresets = listOf(1, 2, 4, 6, 0)
private val meetingTimeoutMinutePresets = listOf(2, 5, 10, 20, 30)
private val meetingCallBudgetPresets = listOf(12, 24, 40, 64)
private val meetingTimeBudgetPresets = listOf(5, 10, 20, 40, 60)

@Composable
internal fun MeetingSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context.applicationContext) { MeetingSettingsStore.get(context.applicationContext) }
    val settings by store.settings.collectAsStateWithLifecycle()
    val subagentSettings by remember { RuntimeConfigRepository.subagentSettingsFlow() }
        .collectAsStateWithLifecycle(initialValue = SubagentSettings())
    val hostProfiles = remember { SubagentProfileCatalog.listAll() }
    val effectiveHostId = settings.defaultHostProfileId?.takeIf(String::isNotBlank)
        ?: subagentSettings.defaultMeetingHostProfile.takeIf(String::isNotBlank)
        ?: SubagentProfile.TYPE_MEETING_HOST
    val selectedHostIndex = hostProfiles.indexOfFirst { it.name == effectiveHostId }.takeIf { it >= 0 } ?: 0
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val routingListState = rememberLazyListState()
    val contextListState = rememberLazyListState()
    val conversationListState = rememberLazyListState()
    val parallelLabels = meetingParallelPresets.map { count ->
        stringResource(R.string.meeting_settings_parallel_value, count)
    }
    val summaryLabels = meetingSummaryLinePresets.map { lines ->
        if (lines == 0) {
            stringResource(R.string.meeting_settings_summary_unlimited)
        } else {
            stringResource(R.string.meeting_settings_summary_value, lines)
        }
    }
    val timeoutLabels = meetingTimeoutMinutePresets.map { minutes ->
        stringResource(R.string.meeting_settings_timeout_value, minutes)
    }

    MiuixScaffoldPage(
        title = stringResource(R.string.meeting_settings_title),
        onBack = onBack,
        listState = when (selectedTab) {
            1 -> contextListState
            2 -> conversationListState
            else -> routingListState
        },
        aboveContent = {
            NexoSettingsTabs(
                tabs = listOf(
                    stringResource(R.string.meeting_settings_group_routing),
                    stringResource(R.string.meeting_settings_group_context),
                    stringResource(R.string.meeting_settings_group_conversation),
                ),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
            )
        },
    ) {
        if (selectedTab == 0) {
            item(key = "meeting_routing") {
                NexoSettingsSectionTitle(stringResource(R.string.meeting_settings_group_routing))
                NexoSettingsGroup {
                    if (hostProfiles.isNotEmpty()) {
                        OverlayDropdownPreference(
                            title = "全局默认会议主 Agent",
                            items = hostProfiles.map { it.displayName },
                            selectedIndex = selectedHostIndex,
                            onSelectedIndexChange = { index ->
                                hostProfiles.getOrNull(index)?.let { profile ->
                                    store.update { it.copy(defaultHostProfileId = profile.name) }
                                }
                            },
                        )
                    }
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_auto_dispatch),
                        checked = settings.autoDispatchWithoutMention,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(autoDispatchWithoutMention = enabled) }
                        },
                    )
                    OverlayDropdownPreference(
                        title = stringResource(R.string.meeting_settings_max_parallel),
                        items = parallelLabels,
                        selectedIndex = meetingParallelPresets.indexOf(settings.maxParallelParticipants)
                            .coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            meetingParallelPresets.getOrNull(index)?.let { count ->
                                store.update { it.copy(maxParallelParticipants = count) }
                            }
                        },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_fallback_all_agents),
                        checked = settings.fallbackToAllAgents,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(fallbackToAllAgents = enabled) }
                        },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_candidate_routing),
                        checked = settings.candidateRoutingEnabled,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(candidateRoutingEnabled = enabled) }
                        },
                    )
                    OverlayDropdownPreference(
                        title = "阶段流程成员执行预算",
                        items = meetingCallBudgetPresets.map { "$it 次成员执行" },
                        selectedIndex = meetingCallBudgetPresets.indexOf(settings.workflowMaxCalls).coerceAtLeast(0),
                        onSelectedIndexChange = { index -> meetingCallBudgetPresets.getOrNull(index)?.let { count ->
                            store.update { it.copy(workflowMaxCalls = count) }
                        } },
                    )
                    OverlayDropdownPreference(
                        title = "阶段流程总时限",
                        items = meetingTimeBudgetPresets.map { "$it 分钟" },
                        selectedIndex = meetingTimeBudgetPresets.indexOf(settings.workflowMaxMinutes).coerceAtLeast(0),
                        onSelectedIndexChange = { index -> meetingTimeBudgetPresets.getOrNull(index)?.let { minutes ->
                            store.update { it.copy(workflowMaxMinutes = minutes) }
                        } },
                    )
                }
            }
        }

        if (selectedTab == 1) {
            item(key = "meeting_context") {
                NexoSettingsSectionTitle(stringResource(R.string.meeting_settings_group_context))
                NexoSettingsGroup {
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_auto_compaction),
                        checked = settings.meetingAutoCompactionEnabled,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(meetingAutoCompactionEnabled = enabled) }
                        },
                    )
                    OverlayDropdownPreference(
                        title = stringResource(R.string.meeting_settings_timeout),
                        items = timeoutLabels,
                        selectedIndex = meetingTimeoutMinutePresets.indexOfFirst { minutes ->
                            minutes * 60 == settings.requestTimeoutSeconds
                        }.takeIf { it >= 0 } ?: meetingTimeoutMinutePresets.indexOf(10),
                        onSelectedIndexChange = { index ->
                            meetingTimeoutMinutePresets.getOrNull(index)?.let { minutes ->
                                store.update { it.copy(requestTimeoutSeconds = minutes * 60) }
                            }
                        },
                    )
                }
            }
        }

        if (selectedTab == 2) {
            item(key = "meeting_conversation") {
                NexoSettingsSectionTitle(stringResource(R.string.meeting_settings_group_conversation))
                NexoSettingsGroup {
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_auto_follow),
                        checked = settings.autoFollowMessages,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(autoFollowMessages = enabled) }
                        },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.meeting_settings_auto_summarize),
                        checked = settings.autoSummarizeResults,
                        onCheckedChange = { enabled ->
                            store.update { it.copy(autoSummarizeResults = enabled) }
                        },
                    )
                    OverlayDropdownPreference(
                        title = stringResource(R.string.meeting_settings_summary_lines),
                        items = summaryLabels,
                        selectedIndex = meetingSummaryLinePresets.indexOf(settings.summaryPreviewLines)
                            .takeIf { it >= 0 }
                                ?: meetingSummaryLinePresets.indexOf(1),
                        onSelectedIndexChange = { index ->
                            meetingSummaryLinePresets.getOrNull(index)?.let { lines ->
                                store.update { it.copy(summaryPreviewLines = lines) }
                            }
                        },
                    )
                }
            }
        }
    }
}
