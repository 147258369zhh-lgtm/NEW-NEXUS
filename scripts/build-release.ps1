[CmdletBinding()]
param(
    [switch]$RunTests,
    [switch]$SkipTests,
    [string]$Destination,
    [string]$Aapt2Override
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
& python (Join-Path $PSScriptRoot 'verify_nexo_identity.py')
if ($LASTEXITCODE -ne 0) { throw 'Nexo source identity verification failed.' }
$signingFile = if ($env:NEXO_SIGNING_PROPERTIES) {
    $env:NEXO_SIGNING_PROPERTIES
} else {
    Join-Path $env:USERPROFILE '.nexo-signing\signing.properties'
}

if (-not (Test-Path -LiteralPath $signingFile -PathType Leaf)) {
    throw "Release signing properties not found: $signingFile. Set NEXO_SIGNING_PROPERTIES to the existing private properties file."
}

$settings = @{}
Get-Content -LiteralPath $signingFile | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]*)=(.*)$') {
        $settings[$matches[1].Trim()] = $matches[2].Trim()
    }
}

if (@('storeFile', 'storePassword', 'keyAlias', 'keyPassword') | Where-Object { [string]::IsNullOrWhiteSpace($settings[$_]) }) {
    throw "Release signing properties are incomplete: $signingFile"
}
if ($RunTests -and $SkipTests) { throw 'Choose RunTests or SkipTests, not both.' }
$signingNames = @('NEXO_RELEASE_STORE_FILE', 'NEXO_RELEASE_STORE_PASSWORD', 'NEXO_RELEASE_KEY_ALIAS', 'NEXO_RELEASE_KEY_PASSWORD')
$signingProperties = @('storeFile', 'storePassword', 'keyAlias', 'keyPassword')
$previousSigning = @{}
foreach ($name in $signingNames) { $previousSigning[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
$gradleArgs = @('--no-daemon', '--no-configuration-cache', '--max-workers=1', '--console=plain', '-Pandroid.overridePathCheck=true')
if ($Aapt2Override) { $gradleArgs += "-Pandroid.aapt2FromMavenOverride=$([IO.Path]::GetFullPath($Aapt2Override))" }

Push-Location $repoRoot
try {
    for ($i = 0; $i -lt $signingNames.Count; $i++) {
        [Environment]::SetEnvironmentVariable($signingNames[$i], $settings[$signingProperties[$i]], 'Process')
    }
    if ($RunTests) {
        # Android's JVM tests are bound to the configured testBuildType (debug for this project).
        # The signed release APK is still assembled and checked separately below.
        & .\gradlew.bat :app:testDebugUnitTest @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw 'Release unit tests failed.' }
    }
    & .\gradlew.bat :app:assembleRelease @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw 'Release assembly failed.' }
} finally {
    foreach ($name in $signingNames) { [Environment]::SetEnvironmentVariable($name, $previousSigning[$name], 'Process') }
    Pop-Location
}

# Gradle metadata identifies this invocation's output; an older APK may remain beside it.
$outputDir = Join-Path $repoRoot 'app\build\outputs\apk\release'
$metadata = Get-Content -LiteralPath (Join-Path $outputDir 'output-metadata.json') -Encoding UTF8 -Raw | ConvertFrom-Json
if ($metadata.applicationId -cne 'io.github.zhh_lgtm.nexo' -or $metadata.variantName -cne 'release' -or @($metadata.elements).Count -ne 1) {
    throw 'Unexpected Nexo release output metadata.'
}
$output = $metadata.elements[0]
$name = "Nexo-v$($output.versionName).apk"
if ($output.outputFile -cne $name -or [IO.Path]::GetFileName($name) -cne $name) { throw 'Unexpected release APK filename.' }
$apk = Get-Item -LiteralPath (Join-Path $outputDir $name)

$sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
if ([string]::IsNullOrWhiteSpace($sdkRoot)) {
    $sdkLine = Get-Content -LiteralPath (Join-Path $repoRoot 'local.properties') | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    if ($sdkLine) { $sdkRoot = $sdkLine.Substring(8).Replace('\:', ':').Replace('\\', '\') }
}
if ([string]::IsNullOrWhiteSpace($sdkRoot)) { throw 'Android SDK was not found.' }
$releaseReportDirectory = Join-Path $repoRoot "build\reports\nexo-delivery\release-$($output.versionName)"
& (Join-Path $PSScriptRoot 'verify-release.ps1') -Apk $apk.FullName -SdkRoot $sdkRoot `
    -ReportDirectory $releaseReportDirectory `
    -ExpectedVersion $output.versionName -ExpectedVersionCode $output.versionCode -Aapt2Override $Aapt2Override

$verification = Get-Content -LiteralPath (Join-Path $releaseReportDirectory 'verification.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$verifiedSha = $verification.Sha256
$sourceLease = [IO.File]::Open($apk.FullName, 'Open', 'Read', 'Read')
try {
    if ($verification.BrandAudit -cne 'passed' -or $verifiedSha -cnotmatch '^[a-f0-9]{64}$' -or
        (Get-FileHash -InputStream $sourceLease -Algorithm SHA256).Hash -ine $verifiedSha) {
        throw 'The release APK does not match the verified SHA-256.'
    }

    if ($Destination) {
        $destinationPath = [IO.Path]::GetFullPath($Destination)
        if (Test-Path -LiteralPath $destinationPath -PathType Container) { $destinationPath = Join-Path $destinationPath $name }
        if ([IO.Path]::GetFileName($destinationPath) -cne $name) { throw "Destination must retain the verified filename: $name" }
        Copy-Item -LiteralPath $apk.FullName -Destination $destinationPath -Force
        $apk = Get-Item -LiteralPath $destinationPath
    }

    $deliveryLease = [IO.File]::Open($apk.FullName, 'Open', 'Read', 'Read')
    try {
        $hash = Get-FileHash -Algorithm SHA256 -InputStream $deliveryLease
        if ($hash.Hash -ine $verifiedSha) { throw 'The delivered APK does not match the verified SHA-256.' }
        [IO.File]::WriteAllText("$($apk.FullName).sha256", "$verifiedSha  $($apk.Name)`n", [Text.Encoding]::ASCII)
        [pscustomobject]@{
            Apk = $apk.FullName
            Bytes = $deliveryLease.Length
            Sha256 = $hash.Hash
        } | Format-List
    } finally {
        $deliveryLease.Dispose()
    }
} finally {
    $sourceLease.Dispose()
}
