[CmdletBinding()]
param(
    [string]$Serial,
    [string]$ReportPath
)

$ErrorActionPreference = 'Stop'

$adbCommand = Get-Command adb -ErrorAction Stop
$adbPath = $adbCommand.Source
$sdkRoot = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { $env:ANDROID_HOME }
if (-not $sdkRoot) { throw 'Set ANDROID_SDK_ROOT or ANDROID_HOME to locate apksigner.' }
$buildToolsRoot = Join-Path $sdkRoot 'build-tools'
$buildTools = Get-ChildItem -LiteralPath $buildToolsRoot -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (-not $buildTools) { throw "No Android build-tools directory found under $buildToolsRoot" }
$apksigner = Join-Path $buildTools.FullName 'apksigner.bat'
if (-not (Test-Path -LiteralPath $apksigner)) { throw "apksigner not found: $apksigner" }

$devicesOutput = @(& $adbPath devices -l 2>&1 | ForEach-Object { $_.ToString() })
if ($LASTEXITCODE -ne 0) { throw 'adb devices failed.' }
$connectedSerials = @(
    $devicesOutput |
        Where-Object { $_ -match '^\S+\s+device(?:\s|$)' } |
        ForEach-Object { ($_ -split '\s+')[0] }
)
if ($Serial) {
    if ($Serial -notin $connectedSerials) { throw "Requested device is not connected and authorized: $Serial" }
    $deviceSerial = $Serial
} else {
    if ($connectedSerials.Count -ne 1) {
        throw "Connect exactly one authorized device or pass -Serial. Connected: $($connectedSerials -join ', ')"
    }
    $deviceSerial = $connectedSerials[0]
}

$expectedSigners = @{
    'com.heytap.speechassist' = '4b9095b0b71b655a83d52d80ab9f6ab75ae92d981ff18d41377bcba324d486ee'
    'com.miui.voiceassist' = 'c9009d01ebf9f5d0302bc71b2fe9aa9a47a432bba17308a3111b75d7b2149025'
}
$packages = @($expectedSigners.Keys)
$packageUidLines = @(& $adbPath -s $deviceSerial shell pm list packages -U 2>&1 | ForEach-Object { $_.ToString() })
if ($LASTEXITCODE -ne 0) { throw "Could not list installed package UIDs on $deviceSerial." }
$uidRows = foreach ($line in $packageUidLines) {
    if ($line -match '^package:(\S+)\s+uid:(\d+)\s*$') {
        [pscustomobject]@{ Package = $Matches[1]; Uid = [int64]$Matches[2] }
    }
}

$scratchRoot = Join-Path ([IO.Path]::GetTempPath()) ("nexo-runtime-caller-check-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $scratchRoot | Out-Null
$results = [Collections.Generic.List[object]]::new()

try {
    foreach ($packageName in $packages) {
        $uidRow = $uidRows | Where-Object Package -EQ $packageName | Select-Object -First 1
        if (-not $uidRow) {
            $results.Add([pscustomobject]@{
                Package = $packageName; Installed = $false; Uid = $null; PackagesForUid = @()
                SystemInstallFlags = @(); CertificateSha256 = @(); CandidatePinMatch = $false
                Status = 'PACKAGE_NOT_INSTALLED'
            })
            continue
        }

        $packagesForUid = @($uidRows | Where-Object Uid -EQ $uidRow.Uid | ForEach-Object Package | Sort-Object -Unique)
        $packageDetails = @(& $adbPath -s $deviceSerial shell dumpsys package $packageName 2>&1 |
            ForEach-Object { $_.ToString() })
        if ($LASTEXITCODE -ne 0) { throw "Could not read package metadata for $packageName." }
        $systemFlags = @(
            $packageDetails |
                Where-Object { $_ -match '(?i)(?:pkgFlags|flags)=\[[^\]]*(?:\bSYSTEM\b|\bUPDATED_SYSTEM_APP\b)[^\]]*\]' } |
                ForEach-Object { $_.Trim() } |
                Select-Object -Unique
        )

        $pathOutput = @(& $adbPath -s $deviceSerial shell pm path $packageName 2>&1 |
            ForEach-Object { $_.ToString() })
        if ($LASTEXITCODE -ne 0) { throw "Could not locate installed APK for $packageName." }
        $baseApk = $pathOutput |
            Where-Object { $_ -match '^package:.*/base\.apk\s*$' } |
            Select-Object -First 1
        if (-not $baseApk) {
            $baseApk = $pathOutput | Where-Object { $_ -match '^package:' } | Select-Object -First 1
        }
        if (-not $baseApk) { throw "No installed APK path was returned for $packageName." }
        $remoteApk = $baseApk.Substring('package:'.Length).Trim()
        $localApk = Join-Path $scratchRoot ($packageName.Replace('.', '_') + '.apk')
        $pullOutput = @(& $adbPath -s $deviceSerial pull $remoteApk $localApk 2>&1 |
            ForEach-Object { $_.ToString() })
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $localApk)) {
            throw "Could not read installed APK for ${packageName}: $($pullOutput -join ' ')"
        }

        $signatureOutput = @(& $apksigner verify --verbose --print-certs $localApk 2>&1 |
            ForEach-Object { $_.ToString() })
        if ($LASTEXITCODE -ne 0) { throw "apksigner failed for installed package $packageName." }
        $signatureText = $signatureOutput -join "`n"
        $certificates = @(
            [regex]::Matches($signatureText, '(?im)^Signer #\d+ certificate SHA-256 digest:\s*([a-f0-9]{64})\s*$') |
                ForEach-Object { $_.Groups[1].Value.ToLowerInvariant() } |
                Select-Object -Unique
        )
        $pinMatch = $expectedSigners[$packageName] -in $certificates
        $status = if ($packagesForUid.Count -ne 1) { 'AMBIGUOUS_SHARED_UID' }
            elseif ($certificates.Count -eq 0) { 'CERTIFICATE_NOT_READ' }
            elseif (-not $pinMatch) { 'CANDIDATE_PIN_MISMATCH' }
            else { 'CANDIDATE_PIN_MATCH_REQUIRES_RUNTIME_HANDOFF_TEST' }

        $results.Add([pscustomobject]@{
            Package = $packageName
            Installed = $true
            Uid = $uidRow.Uid
            PackagesForUid = $packagesForUid
            SystemInstallFlags = $systemFlags
            ApkPath = $remoteApk
            CertificateSha256 = $certificates
            CandidatePinSha256 = $expectedSigners[$packageName]
            CandidatePinMatch = $pinMatch
            Status = $status
        })
        Remove-Item -LiteralPath $localApk -Force
    }

    if (-not $ReportPath) {
        $ReportPath = Join-Path $PSScriptRoot ("../build/security/runtime-entry-callers-$($deviceSerial.Replace(':','_'))-$(Get-Date -Format 'yyyyMMdd-HHmmss').json")
    }
    $reportFullPath = [IO.Path]::GetFullPath($ReportPath)
    if (Test-Path -LiteralPath $reportFullPath) { throw "Report already exists; choose a new ReportPath: $reportFullPath" }
    $reportDirectory = Split-Path -Parent $reportFullPath
    New-Item -ItemType Directory -Path $reportDirectory -Force | Out-Null
    $report = [pscustomobject]@{
        DeviceSerial = $deviceSerial
        CapturedAt = (Get-Date).ToString('o')
        Packages = $results.ToArray()
        Notes = @(
            'Read-only device inspection; no package, setting, or permission was changed.'
            'A candidate signer match is not the full SEC-01 acceptance: run the real OEM-to-Nexo handoff and verify source/run ownership.'
            'The candidate fingerprint must be confirmed against the intended supported device before treating it as a trusted production pin.'
        )
    }
    $report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $reportFullPath -Encoding utf8
    $results | Format-Table Package, Uid, CandidatePinMatch, Status -AutoSize
    Write-Output "Report: $reportFullPath"
} finally {
    Get-ChildItem -LiteralPath $scratchRoot -File -ErrorAction SilentlyContinue |
        Remove-Item -Force
    if (-not (Get-ChildItem -LiteralPath $scratchRoot -Force -ErrorAction SilentlyContinue)) {
        Remove-Item -LiteralPath $scratchRoot -Force
    }
}
