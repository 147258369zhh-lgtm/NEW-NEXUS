[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$SdkRoot,
    [Parameter(Mandatory)][string]$ReportDirectory,
    [Parameter(Mandatory)][string]$ExpectedVersion,
    [Parameter(Mandatory)][int]$ExpectedVersionCode,
    [string]$Aapt2Override
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'apk-native-layout.ps1')
$apkFile = Get-Item -LiteralPath $Apk
$reportRoot = [IO.Path]::GetFullPath($ReportDirectory)
New-Item -ItemType Directory -Path $reportRoot -Force | Out-Null
# Hold a read lease so every SDK and brand report describes the same APK bytes.
$stream = [IO.File]::Open($apkFile.FullName, 'Open', 'Read', 'Read')
try {
    $sha = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash.ToLowerInvariant()
    $buildTools = Get-ChildItem -LiteralPath (Join-Path $SdkRoot 'build-tools') -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
    $signature = (& (Join-Path $buildTools.FullName 'apksigner.bat') verify --verbose --print-certs $apkFile.FullName 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0 -or $signature -notmatch 'Verified using v3 scheme.*: true') {
        throw 'A production v3 signature is required.'
    }
    $signers = [regex]::Matches($signature, '(?im)^Signer #\d+ certificate SHA-256 digest:\s*([a-f0-9]{64})\s*$')
    if ($signers.Count -ne 1) { throw 'Expected exactly one signing certificate.' }
    $certificate = $signers[0].Groups[1].Value
    # Existing Nexo installations must continue to accept updates from their original certificate.
    $continuityCertificate = 'f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4'
    if ($signature -match 'CN\s*=\s*Android Debug' -and $certificate -ine $continuityCertificate) {
        throw 'Unrecognized Android debug signing certificate.'
    }
    # Newer Android verification uses v3 and need not evaluate the v2 block. Verify that block separately.
    $signatureV2 = (& (Join-Path $buildTools.FullName 'apksigner.bat') verify --verbose --min-sdk-version 24 --max-sdk-version 27 $apkFile.FullName 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0 -or $signatureV2 -notmatch 'Verified using v2 scheme.*: true') { throw 'The production v2 signature is missing or invalid.' }
    [IO.File]::WriteAllText((Join-Path $reportRoot 'signature.txt'), $signature)
    [IO.File]::WriteAllText((Join-Path $reportRoot 'signature-v2.txt'), $signatureV2)
    $analyzer = Join-Path $SdkRoot 'cmdline-tools\latest\bin\apkanalyzer.bat'
    $manifestText = (& $analyzer manifest print $apkFile.FullName | Out-String)
    if ($LASTEXITCODE -ne 0) { throw 'Could not read the final APK manifest.' }
    [xml]$manifest = $manifestText
    $androidNs = 'http://schemas.android.com/apk/res/android'
    $root = $manifest.DocumentElement
    $application = $root.SelectSingleNode('application')
    if ($root.GetAttribute('versionName', $androidNs) -ne $ExpectedVersion -or
        $root.GetAttribute('versionCode', $androidNs) -ne [string]$ExpectedVersionCode -or
        $application.GetAttribute('debuggable', $androidNs) -eq 'true' -or
        $application.GetAttribute('testOnly', $androidNs) -eq 'true') { throw 'APK identity, version or release flags do not match.' }
    $manifestPath = Join-Path $reportRoot 'AndroidManifest.xml'
    [IO.File]::WriteAllText($manifestPath, $manifestText)
    $aapt2 = if ($Aapt2Override) { [IO.Path]::GetFullPath($Aapt2Override) } else { Join-Path $buildTools.FullName 'aapt2.exe' }
    $badging = (& $aapt2 dump badging $apkFile.FullName | Out-String)
    if ($LASTEXITCODE -ne 0) { throw 'Could not read packaged application labels.' }
    $badgingPath = Join-Path $reportRoot 'badging.txt'
    [IO.File]::WriteAllText($badgingPath, $badging)
    & python (Join-Path $PSScriptRoot 'verify_nexo_identity.py') --apk $apkFile.FullName $manifestPath $badgingPath
    if ($LASTEXITCODE -ne 0) { throw 'Packaged Nexo identity verification failed.' }
    $brandReportPath = Join-Path $reportRoot 'brand.json'
    & python (Join-Path $PSScriptRoot 'verify_apk_brand.py') $apkFile.FullName --aapt2 $aapt2 --expected-sha256 $sha --report $brandReportPath
    if ($LASTEXITCODE -ne 0) { throw "APK brand verification failed. Report: $brandReportPath" }
    $ownedComponents = @($application.SelectNodes('activity|service|receiver|provider') | ForEach-Object {
        $_.GetAttribute('name', $androidNs)
    } | Where-Object { $_.StartsWith('io.github.mangi.nexo.') })
    $nativeReport = @(Get-NexoApkNativeLayout -Apk $apkFile.FullName -BuildToolsDirectory $buildTools.FullName)
    $report = [pscustomobject]@{
        Apk=$apkFile.FullName;Bytes=$stream.Length;Sha256=$sha
        ApplicationId=$root.GetAttribute('package');Version=$ExpectedVersion;VersionCode=$ExpectedVersionCode
        Debuggable=$false;TestOnly=$false;V2Signature=$true;V3Signature=$true;CertificateSha256=$certificate
        ZipAlignment=$true;Native16KiB=$true;NativeLibraries=$nativeReport;RequiredComponents=$ownedComponents
        BrandAudit='passed';BrandReport='brand.json'
    }
    [IO.File]::WriteAllText((Join-Path $reportRoot 'verification.json'), ($report | ConvertTo-Json -Depth 8), [Text.Encoding]::UTF8)
    [pscustomobject]@{Apk=$apkFile.FullName;Version=$ExpectedVersion;NativeLibraries=$nativeReport.Count;Native16KiB=$true;CertificateSha256=$certificate;Sha256=$report.Sha256} | Format-List
} finally {
    $stream.Dispose()
}
