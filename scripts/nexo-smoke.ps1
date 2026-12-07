[CmdletBinding()]
param(
    [switch]$Rerun
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$totalWatch = [System.Diagnostics.Stopwatch]::StartNew()

Push-Location $repoRoot
try {
    Write-Output '=== [1/2] Architecture Gate + :ui-foundation, :kernel-api, :agent-approval, :agent-run, :agent-browser, :agent-memory & :agent-voice Unit Tests ==='
    $step1Watch = [System.Diagnostics.Stopwatch]::StartNew()
    $step1Args = @('checkNexoArchitecture', ':ui-foundation:testDebugUnitTest', ':kernel-api:testDebugUnitTest', ':agent-approval:testDebugUnitTest', ':agent-run:testDebugUnitTest', ':agent-browser:testDebugUnitTest', ':agent-memory:testDebugUnitTest', ':agent-voice:testDebugUnitTest', '--console=plain')
    if ($Rerun) { $step1Args += '--rerun-tasks' }
    & .\gradlew.bat @step1Args
    $step1Exit = $LASTEXITCODE
    $step1Watch.Stop()
    if ($step1Exit -ne 0) {
        throw ("nexo-smoke step 1 failed (exit={0}, elapsed={1:N1}s)" -f $step1Exit, $step1Watch.Elapsed.TotalSeconds)
    }
    Write-Output ("Step 1 PASSED in {0:N1}s" -f $step1Watch.Elapsed.TotalSeconds)

    $smokeTests = @(
        'AppProcessPolicyTest',
        'DatabaseRegistryAndConsolidationTest',
        'SwitchPhoneBackupTest',
        'ModelCatalogStoreSyncTest',
        'ModelRoleRouterTest',
        'LocalEngineSlotArbiterTest',
        'NexoExecutionGateTest',
        'NexoRunHostsTest',
        'McpFirstUseTest',
        'RunDataBoundaryTest',
        'AgentModelClientLoopTest',
        'StartupCrashReproTest',
        'NexoFullBackupArchiveTest',
        'ModelCandidateRoutingTest',
        'A2AInboundCrossProcessConfigTest',
        'A2AInboundTaskCoordinatorTest',
        'A2AHttpLifecycleTest',
        'RunJournalSingleTruthTest',
        'OverlayHostCoordinationTest',
        'PendingApprovalInboxTest',
        'UnifiedPolicyAdaptersTest',
        'OnDeviceProviderBoundaryTest',
        'NexoApprovalLifecycleTest',
        'RuntimeVoiceSupplementTest',
        'PrivilegedRpcFramingAndDispatchTest',
        'NexoPrivilegedServerClientTest',
        'HookModuleGuardTest',
        'VirtualDisplayDualModeTest',
        'UbuntuEnvironmentInstallerTest',
        'NexoCliBridgeServerTest',
        'NexoArtifactBusTest',
        'Plugin2SecurityAuditorTest',
        'Plugin2RuntimeFenceAndTrustTierTest',
        'SkillEvolutionEngineTest',
        'UnifiedCapabilityBusTest',
        'DeterministicConditionEvaluatorTest',
        'A2AReplayGuardTest',
        'JobKernelRoomAndMeetingRecoveryTest',
        'HybridAutomationEngineTest',
        'Memory3LayerEndToEndTest',
        'ColorOsBreenoMemorySyncTest',
        'SpeechVendorRegistryTest',
        'VoiceSessionEngineTest',
        'Stage7ThemeAndMeetingPresentationTest',
        'MeetingSpeechDigestTest',
        'MeetingStageConsensusProjectorTest',
        'AgentAppStateStoreDelegationTest',
        'AgentRootControllerTest',
        'ModelToolSelectionStoreTest',
        'ComposerDraftStoreTest',
        'SessionBranchStoreTest',
        'ConversationStreamStoreTest',
        'ConversationSearchArchiveStoreTest',
        'LocalEngineDeadlockAndParityTest',
        'WaveC1ApprovalAndGatewayTest',
        'WaveC2PolicyWorkflowAndDeviceToolsTest',
        'McpStdioWarmSessionTest',
        'ConnectorRefreshAndGrantStabilityTest',
        'MemoryEmbeddingWiringTest',
        'SkillEvolutionInstalledSkillTest',
        'AgentBrowserToolHandlerTest',
        'BrowserSessionRegistryTest',
        'BrowserReadOnlyPolicyGateTest',
        'NexoCliSuperpowersAndProxyTest',
        'DetachedTaskSupervisorDaemonEnvAndLimitsTest',
        'ProactiveInboxAndMigrationTest',
        'AttentionGovernanceAndWatchersTest',
        'Plugin2LiveSpacesManifestAndDaemonTest',
        'Plugin2WatcherAndBrokerExtensionsTest',
        'NexoRemoteDevServiceTest',
        'TsnetUserspaceDaemonTest',
        'ImRemoteGatewayTest',
        'A2AArtifactRelayTest',
        'EpisodicMemoryCapsuleServiceTest',
        'NexoAssistantSuggestionsTest',
        'Plugin2MapsAndLocationTest',
        'SwitchPhoneModuleLayoutTest',
        'ColorOsSettingsVisualsTest',
        'SettingsSearchCatalogTest',
        'BrowserAddressTargetTest'
    )
    Write-Output ("=== [2/2] Core :app Smoke Unit Tests ({0} suites) ===" -f $smokeTests.Count)
    $step2Watch = [System.Diagnostics.Stopwatch]::StartNew()
    $step2Args = @(':app:testDebugUnitTest')
    foreach ($testName in $smokeTests) {
        $step2Args += '--tests'
        $step2Args += "*.$testName"
    }
    $step2Args += '--console=plain'
    if ($Rerun) { $step2Args += '--rerun-tasks' }
    & .\gradlew.bat @step2Args
    $step2Exit = $LASTEXITCODE
    $step2Watch.Stop()
    if ($step2Exit -ne 0) {
        throw ("nexo-smoke step 2 failed (exit={0}, elapsed={1:N1}s)" -f $step2Exit, $step2Watch.Elapsed.TotalSeconds)
    }
    Write-Output ("Step 2 PASSED in {0:N1}s" -f $step2Watch.Elapsed.TotalSeconds)

    $totalWatch.Stop()
    Write-Output ("=== NEXO SMOKE PASSED (step1={0:N1}s, step2={1:N1}s, total={2:N1}s) ===" -f $step1Watch.Elapsed.TotalSeconds, $step2Watch.Elapsed.TotalSeconds, $totalWatch.Elapsed.TotalSeconds)
} finally {
    Pop-Location
}
