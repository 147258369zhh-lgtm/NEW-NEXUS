[CmdletBinding()]
param(
    [string]$Aapt2Override
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$reportDirectory = Join-Path $repoRoot ('build\reports\nexo-baseline\' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $reportDirectory -Force | Out-Null

Push-Location $repoRoot
try {
    & python scripts/verify_nexo_identity.py
    if ($LASTEXITCODE -ne 0) { throw 'Nexo identity verification failed.' }

    $gradleArguments = @('checkNexoBaseline', '--no-daemon', '--no-configuration-cache', '--max-workers=1', '--console=plain')
    if ($Aapt2Override) {
        if (-not (Test-Path -LiteralPath $Aapt2Override -PathType Leaf)) { throw 'AAPT2 override does not exist.' }
        $gradleArguments += "-Pandroid.aapt2FromMavenOverride=$Aapt2Override"
    }
    $logPath = Join-Path $reportDirectory 'gradle.log'
    & .\gradlew.bat @gradleArguments 2>&1 | Tee-Object -FilePath $logPath
    $buildExitCode = $LASTEXITCODE

    # A compilation failure can leave stale XML from an earlier run in other modules.
    $outcomes = Select-String -LiteralPath $logPath -CaseSensitive -Pattern '^> Task :([\w-]+):testDebugUnitTest(?: (?:UP-TO-DATE|FROM-CACHE|FAILED))?\s*$'
    $testedModules = $outcomes | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique
    foreach ($module in $testedModules) {
        $source = Join-Path $repoRoot "$module\build\test-results\testDebugUnitTest"
        if (Test-Path -LiteralPath $source) {
            $destination = New-Item -ItemType Directory -Path (Join-Path $reportDirectory $module) -Force
            Get-ChildItem -LiteralPath $source -Filter 'TEST-*.xml' -File | Copy-Item -Destination $destination.FullName
        }
    }
    if ($buildExitCode -ne 0) { throw "Nexo baseline failed. Evidence: $reportDirectory" }
    Write-Output "Nexo baseline passed. Evidence: $reportDirectory"
} finally {
    Pop-Location
}
