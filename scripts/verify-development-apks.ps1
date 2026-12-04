[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SdkRoot,
    [Parameter(Mandatory)][string]$ExpectedBaseVersion,
    [Parameter(Mandatory)][int]$ExpectedVersionCode,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{64}$')][string]$ExpectedCertificateSha256,
    [string]$BuildMetadata,
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '..\app\build\outputs\apk'),
    [string]$ReportDirectory = (Join-Path $PSScriptRoot '..\build\reports\development-apks'),
    [string]$Aapt2Override
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'apk-native-layout.ps1')
$toolsDirectory = Get-ChildItem -LiteralPath (Join-Path $SdkRoot 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $toolsDirectory) { throw 'Missing Android SDK build-tools.' }
$signer = Join-Path $toolsDirectory.FullName 'apksigner.bat'
$analyzer = Join-Path $SdkRoot 'cmdline-tools\latest\bin\apkanalyzer.bat'
$aapt = if ($Aapt2Override) { $Aapt2Override } else { Join-Path $toolsDirectory.FullName 'aapt2.exe' }
if ($BuildMetadata -and $BuildMetadata -cnotmatch '^[0-9A-Za-z.-]+$') { throw 'Invalid build metadata.' }
$metadataSuffix = if ($BuildMetadata) { "+$BuildMetadata" } else { '' }
$androidNs = 'http://schemas.android.com/apk/res/android'

foreach ($variant in 'debug', 'performance') {
    $typeSuffix = if ($variant -eq 'debug') { '-debug' } else { '-smooth' }
    $expectedVersion = "$ExpectedBaseVersion$typeSuffix$metadataSuffix"
    $expectedFile = "Nexo-v$expectedVersion.apk"
    $directory = Join-Path $OutputDirectory $variant
    $metadataText = Get-Content -LiteralPath (Join-Path $directory 'output-metadata.json') -Raw -Encoding UTF8
    $metadata = $metadataText | ConvertFrom-Json
    $elements = @($metadata.elements)
    if ($metadata.artifactType.type -cne 'APK' -or $metadata.applicationId -cne 'io.github.zhh_lgtm.nexo' -or
        $metadata.variantName -cne $variant -or $elements.Count -ne 1 -or $elements[0].type -cne 'SINGLE' -or
        @($elements[0].filters).Count -ne 0 -or $elements[0].versionCode -ne $ExpectedVersionCode -or
        $elements[0].versionName -cne $expectedVersion -or $elements[0].outputFile -cne $expectedFile) {
        throw "Unexpected $variant output metadata; expected $expectedFile ($ExpectedVersionCode)."
    }
    $apk = Get-Item -LiteralPath (Join-Path $directory $expectedFile)
    # Hold a read lease so all SDK reports describe the same APK bytes.
    $stream = [IO.File]::Open($apk.FullName, 'Open', 'Read', 'Read')
    try {
        $sha = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash.ToLowerInvariant()
        $reportRoot = [IO.Path]::GetFullPath((Join-Path (Join-Path $ReportDirectory $variant) $sha))
        [IO.Directory]::CreateDirectory($reportRoot) | Out-Null
        $signature = (& $signer verify --verbose --print-certs $apk.FullName 2>&1 | Out-String)
        if ($LASTEXITCODE -ne 0) { throw "Invalid $variant APK signature." }
        $signers = [regex]::Matches($signature, '(?im)^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-f]{64})\s*$')
        if ($signers.Count -ne 1 -or $signers[0].Groups[1].Value -ine $ExpectedCertificateSha256) {
            throw "Unexpected signing certificate for $variant."
        }
        $v2 = (& $signer verify --verbose --min-sdk-version 24 --max-sdk-version 27 $apk.FullName 2>&1 | Out-String)
        if ($LASTEXITCODE -ne 0 -or $v2 -notmatch 'Verified using v2 scheme.*: true') {
            throw "Missing or invalid v2 signature for $variant."
        }
        $manifestText = (& $analyzer manifest print $apk.FullName | Out-String)
        if ($LASTEXITCODE -ne 0) { throw "Cannot decode $variant manifest." }
        $manifest = ([xml]$manifestText).DocumentElement
        $app = $manifest.SelectSingleNode('application')
        $debuggable = $app.GetAttribute('debuggable', $androidNs) -eq 'true'
        if ($manifest.GetAttribute('package') -cne $metadata.applicationId -or
            $manifest.GetAttribute('versionName', $androidNs) -cne $expectedVersion -or
            $manifest.GetAttribute('versionCode', $androidNs) -cne [string]$ExpectedVersionCode -or
            $debuggable -ne ($variant -eq 'debug') -or $app.GetAttribute('testOnly', $androidNs) -eq 'true') {
            throw "Unexpected identity, version or flags in the $variant manifest."
        }
        $badging = (& $aapt dump badging $apk.FullName | Out-String)
        if ($LASTEXITCODE -ne 0 -or $badging -notmatch "(?m)^native-code: 'arm64-v8a'\s*$") {
            throw "Failed to verify packaged ARM64 ABI for $variant."
        }
        $manifestPath = Join-Path $reportRoot 'AndroidManifest.xml'
        $badgingPath = Join-Path $reportRoot 'badging.txt'
        [IO.File]::WriteAllText($manifestPath, $manifestText)
        [IO.File]::WriteAllText($badgingPath, $badging)
        & python (Join-Path $PSScriptRoot 'verify_nexo_identity.py') --apk $apk.FullName $manifestPath $badgingPath
        if ($LASTEXITCODE -ne 0) { throw "Packaged Nexo identity verification failed for $variant." }
        $brandReportPath = Join-Path $reportRoot 'brand.json'
        & python (Join-Path $PSScriptRoot 'verify_apk_brand.py') $apk.FullName --aapt2 $aapt --expected-sha256 $sha --report $brandReportPath
        if ($LASTEXITCODE -ne 0) { throw "APK brand verification failed for $variant. Report: $brandReportPath" }
        $libraries = @(Get-NexoApkNativeLayout -Apk $apk.FullName -BuildToolsDirectory $toolsDirectory.FullName)
        [IO.File]::WriteAllText((Join-Path $reportRoot 'output-metadata.json'), $metadataText)
        [IO.File]::WriteAllText((Join-Path $reportRoot 'signature.txt'), $signature)
        [IO.File]::WriteAllText((Join-Path $reportRoot 'signature-v2.txt'), $v2)
        $report = [ordered]@{
            Variant=$variant; Apk=$apk.FullName; Bytes=$stream.Length; Sha256=$sha
            ApplicationId=$metadata.applicationId; Version=$expectedVersion; VersionCode=$ExpectedVersionCode
            Debuggable=$debuggable; TestOnly=$false; CertificateSha256=$signers[0].Groups[1].Value
            V2Signature=$true; V3Signature=($signature -match 'Verified using v3 scheme.*: true')
            Abi='arm64-v8a'; ZipAlignment=$true; Native16KiB=$true; NativeLibraries=$libraries
            BrandAudit='passed'; BrandReport='brand.json'
        }
        $reportPath = Join-Path $reportRoot 'verification.json'
        [IO.File]::WriteAllText($reportPath, ($report | ConvertTo-Json -Depth 8))
        Write-Output "$variant verified: $reportPath"
    } finally {
        $stream.Dispose()
    }
}
