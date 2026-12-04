param(
    [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9_.:-]+$')][string]$Serial,
    [Parameter(Mandatory)][ValidateRange(1,2147483647)][int]$VersionCode,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [ValidateRange(1,20)][int]$Trials = 5,
    [string]$Adb = 'adb',
    [string]$TraceProcessor = 'trace_processor_shell'
)
$ErrorActionPreference = 'Stop'
$package = 'io.github.zhh_lgtm.nexo'
$activity = "$package/io.github.mangi.nexo.ui.MainActivity"
function Device {
    & $Adb -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "ADB failed ($LASTEXITCODE)" }
}
function AssertNexoInForeground {
    $resumed = Device shell dumpsys activity activities | Select-String 'topResumedActivity='
    if (-not ($resumed -match ('\bu[0-9]+\s+' + [regex]::Escape($package) + '/'))) {
        throw 'Open Nexo on the unlocked phone, stop meetings/recording/runs, and keep it in front.'
    }
}
if ((Device get-state) -ne 'device') { throw 'Device not authorized' }
$metadata = Device shell dumpsys package $package | Select-String 'versionCode=|versionName=|pkgFlags=|flags=\['
if (-not ($metadata -match "versionCode=$VersionCode\b") -or ($metadata -match '\bDEBUGGABLE\b')) {
    throw 'Installed version does not match the requested non-debuggable build.'
}
AssertNexoInForeground
if ((Device shell dumpsys activity services $package) -match 'isForeground=true') {
    throw 'Nexo has live foreground work; cold start would interrupt it.'
}
$directory = (New-Item -ItemType Directory -Force $OutputDirectory).FullName
$run = 'nexo-' + [guid]::NewGuid().ToString('N')
$log = Join-Path $directory "$run.log"
$metadata | Set-Content $log
Device shell getprop ro.product.model | Add-Content $log
Device shell getprop ro.build.fingerprint | Add-Content $log
Device shell cmd package art dump $package | Add-Content $log
Device shell 'dumpsys battery | grep -E "USB powered|AC powered|temperature"; settings get system peak_refresh_rate; dumpsys thermalservice | grep "Thermal Status"' | Add-Content $log
$config = Get-Content (Join-Path $PSScriptRoot 'nexo-startup.pbtxt') -Raw
$query = Join-Path $PSScriptRoot 'nexo-startup.sql'
$samples = [System.Collections.Generic.List[object]]::new()
$invariant = [System.Globalization.CultureInfo]::InvariantCulture
for ($trial = 1; $trial -le $Trials; $trial++) {
    AssertNexoInForeground
    $remote = "/data/misc/perfetto-traces/$run-$trial.pftrace"
    $local = Join-Path $directory "$run-$trial.pftrace"
    try {
        $config | & $Adb -s $Serial shell -T "perfetto -D --txt -c - -o $remote" | Add-Content $log
        if ($LASTEXITCODE -ne 0) { throw "Perfetto start failed ($LASTEXITCODE)" }
        AssertNexoInForeground
        Device shell am start -W -S -n $activity | Add-Content $log
        Start-Sleep -Seconds 9
        AssertNexoInForeground
        Device pull $remote $local | Add-Content $log
        $result = & $TraceProcessor query --format csv -f $query $local
        if ($LASTEXITCODE -ne 0) { throw 'Trace analysis failed' }
        "Trial $trial" | Add-Content $log
        $result | Add-Content $log
        $starts = @($result | Where-Object { $_ -match '^\d+,"?[a-z]+"?,' })
        if ($starts.Count -eq 1 -and $starts[0] -match '^\d+,"?cold"?,([0-9]+(?:\.[0-9]+)?),([0-9]+(?:\.[0-9]+)?)$') {
            $firstMs = [double]::Parse($Matches[1], $invariant)
            $readyMs = [double]::Parse($Matches[2], $invariant)
        # The app reports readiness independently of the system's first presented frame.
        if ($firstMs -gt 0 -and $readyMs -gt 0) {
                $samples.Add([pscustomobject]@{ Trial = $trial; FirstFrameMs = $firstMs; FullyDrawnSignalMs = $readyMs })
            }
        }
        if ($samples.Count -eq 0 -or $samples[$samples.Count - 1].Trial -ne $trial) {
            Write-Warning "Trial $trial has no unique valid cold-start/fully-drawn pair. Excluded from the comparison."
        }
    } finally {
        Device shell rm -f $remote | Out-Null
    }
}
Device shell 'dumpsys battery | grep temperature; dumpsys thermalservice | grep "Thermal Status"' | Add-Content $log
"Valid cold samples: $($samples.Count)/$Trials" | Add-Content $log
if ($samples.Count -gt 0) {
    $samples | Export-Csv (Join-Path $directory "$run-samples.csv") -NoTypeInformation
    foreach ($metric in 'FirstFrameMs', 'FullyDrawnSignalMs') {
        $values = @($samples | ForEach-Object { $_.$metric } | Sort-Object)
        $n = $values.Count
        $mid = [int][Math]::Floor($n / 2)
        $p50 = if ($n % 2) { $values[$mid] } else { ($values[$mid - 1] + $values[$mid]) / 2 }
        $p95 = $values[([int][Math]::Ceiling($n * .95) - 1)]
        "${metric}: median=$p50 ms; P95 (nearest rank)=$p95 ms" | Add-Content $log
    }
}
Get-Content $log
if ($samples.Count -eq 0) { throw 'No valid cold-start pairs; check the raw trace and foreground activity.' }
