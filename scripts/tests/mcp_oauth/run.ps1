param(
    [string]$Sdk = 'F:/devtools/android-sdk',
    [string]$Studio = 'F:/devtools/android-studio-2026.2.2.8/android-studio',
    [string]$DebugApk,
    [string]$D8Jar,
    [string]$WorkerClasspath
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$mode = if ($DebugApk) { 'apk' } else { 'classes' }
$build = Join-Path $root "build/mcp_oauth_process_death/$mode"
$null = New-Item -Type Directory -Force $build
$java = "$Studio/jbr/bin/java.exe"
$compiler = "$Studio/plugins/Kotlin/kotlinc/lib"
$adb = "$Sdk/platform-tools/adb.exe"
$serial = 'emulator-5584'
$sdkLevel = & $adb -s $serial shell getprop ro.build.version.sdk
if ($LASTEXITCODE -ne 0 -or "$sdkLevel".Trim() -ne '34') { throw 'Expected Android API 34 on emulator-5584' }

if ($DebugApk) {
    $DebugApk = (Resolve-Path -LiteralPath $DebugApk).Path
    $package = (& "$Sdk/build-tools/36.0.0/aapt2.exe" dump badging $DebugApk | Select-String '^package:').Line
    if ($LASTEXITCODE -ne 0 -or $package -notmatch "name='io\.github\.zhh_lgtm\.nexo'" -or
        $package -notmatch "versionName='([^']*-debug[^']*\.11)'") { throw 'Expected the Nexo .11 debug APK' }
    $versionName = $Matches[1]
    $versionCode = [regex]::Match($package,"versionCode='(\d+)'").Groups[1].Value
    $digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $DebugApk).Hash
}
$cache = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { "$env:USERPROFILE/.gradle" }
if (!$WorkerClasspath) {
    $WorkerClasspath = (Get-ChildItem "$cache/.tmp/gradle-worker-classpath*" | Sort-Object LastWriteTime -Descending |
        Where-Object { (Get-Content $_.FullName -Tail 1).Replace('\\','\').Contains($root) } | Select-Object -First 1).FullName
}
if (!$WorkerClasspath -or !(Test-Path -LiteralPath $WorkerClasspath)) { throw 'Supply an existing debug unit-test worker classpath file' }
$appClasses = (Resolve-Path "$root/app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes").Path.Replace('\','/')
$deps = (Get-Content $WorkerClasspath -Tail 1).Trim('"').Replace('\\','/').Replace('\','/')
$deps = (($deps -split ';') | Where-Object { $_ -notlike '*/app/build/intermediates/runtime_app_classes_jar/*' }) -join ';'
$androidJar = "$Sdk/platforms/android-34/android.jar"
$probeJar = "$build/probe.jar"
$options = @('-no-stdlib','-no-reflect','-jvm-target','1.8','-module-name','app',"-Xfriend-paths=$appClasses",
    '-classpath',"`"$appClasses;$androidJar;$deps`"",'-d',"`"$probeJar`"","`"$PSScriptRoot/ProcessDeathProbe.kt`"")
[IO.File]::WriteAllLines("$build/kotlin.args", ($options | ForEach-Object { $_.Replace('\','/') }), [Text.UTF8Encoding]::new($false))
& $java -Xmx1600m -cp "$compiler/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler "@$build/kotlin.args"
if ($LASTEXITCODE) { throw 'Fixture Kotlin compilation failed' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$d8Input = @($probeJar)
if (!$DebugApk) {
    # Latest compiled classes for the code under test; merged intermediates supply dependencies.
    $overlay = "$build/current-classes.jar"
    $jar = [IO.Compression.ZipArchive]::new([IO.File]::Create($overlay), [IO.Compression.ZipArchiveMode]::Create)
    try {
        $pkg = "$appClasses/io/github/mangi/nexo"
        $files = @(Get-ChildItem "$pkg/agent/mcp/*.class" | Where-Object { $_.Name -match '^(EncryptedMcpOAuth|PendingDocument|McpOAuth|McpConnectorAuthorization|McpHttpAuthorization|McpHttpClientKt)' })
        $files += @(Get-ChildItem "$pkg/data/model/Mcp*.class")
        $files += @(Get-ChildItem "$pkg/agent/runtime/RuntimePhase*.class")
        if ('EncryptedMcpOAuthPendingStore.class' -notin $files.Name -or 'McpOAuthAndroidCoordinator.class' -notin $files.Name) { throw 'Current debug OAuth classes are missing' }
        foreach ($f in $files) {
            $relative = $f.FullName.Replace('\','/').Substring($appClasses.Length + 1)
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($jar, $f.FullName, $relative)
        }
    } finally { $jar.Dispose() }
    $d8Input += $overlay
}
if (!$D8Jar) { $D8Jar = (Get-Item "$cache/caches/modules-2/files-2.1/com.android.tools.build/builder/9.4.1/*/builder-9.4.1.jar").FullName }
& $java -cp $D8Jar com.android.tools.r8.D8 --min-api 34 --lib $androidJar --output "$build/probe.zip" @d8Input *> "$build/d8.log"
if ($LASTEXITCODE) { throw "Fixture dexing failed, see $build/d8.log" }

$depZip = "$build/debug-dex.zip"
$zip = [IO.Compression.ZipArchive]::new([IO.File]::Create($depZip), [IO.Compression.ZipArchiveMode]::Create)
try {
    if ($DebugApk) {
        $inputZip = [IO.Compression.ZipFile]::OpenRead($DebugApk)
        try {
            foreach ($item in $inputZip.Entries) {
                if ($item.FullName -notmatch '^classes(\d+)?\.dex$') { continue }
                $entry = $zip.CreateEntry($item.FullName, [IO.Compression.CompressionLevel]::Fastest)
                $from = $item.Open()
                $to = $entry.Open()
                try { $from.CopyTo($to) } finally { $to.Dispose(); $from.Dispose() }
            }
        } finally { $inputZip.Dispose() }
        if ((Get-FileHash -Algorithm SHA256 -LiteralPath $DebugApk).Hash -ne $digest) { throw 'APK changed during extraction' }
    } else {
        $n = 0
        foreach ($dex in Get-ChildItem "$root/app/build/intermediates/dex/debug" -File -Recurse -Filter '*.dex' | Sort-Object FullName) {
            $n++
            $name = if ($n -eq 1) { 'classes.dex' } else { "classes$n.dex" }
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dex.FullName, $name, [IO.Compression.CompressionLevel]::Fastest)
        }
        if ($n -eq 0) { throw 'Debug DEX intermediates missing' }
    }
} finally { $zip.Dispose() }

$id = [Guid]::NewGuid().ToString('N')
$remote = "/data/local/tmp/nexo_mcp_oauth_fixture_$id"
& $adb -s $serial shell mkdir -m 700 $remote
if ($LASTEXITCODE) { throw 'Fresh fixture directory unavailable' }
$events = @()
$started = $false
try {
    foreach ($name in 'probe.zip','debug-dex.zip') {
        & $adb -s $serial push "$build/$name" "$remote/$name" | Out-Null
        if ($LASTEXITCODE) { throw 'Fixture staging failed' }
        & $adb -s $serial shell chmod 400 "$remote/$name"
        if ($LASTEXITCODE) { throw 'Fixture permissions failed' }
    }
    function Invoke-Phase([string]$phase) {
        $lines = & $adb -s $serial shell "CLASSPATH=$remote/probe.zip:$remote/debug-dex.zip app_process /system/bin io.github.mangi.nexo.agent.mcp.ProcessDeathProbe $phase $id" 2>&1
        $rc = $LASTEXITCODE
        $record = @($lines | ForEach-Object { "$_".Trim() } | Where-Object { $_ -match '^FIXTURE (begin|callback|replay|key_removed)\b[= a-z0-9_]+$' })
        if ($record.Count -ne 1 -or (!$record[0].StartsWith("FIXTURE $phase") -and $phase -ne 'cleanup') -or
            ($phase -eq 'begin' -and $rc -ne 137) -or ($phase -ne 'begin' -and $rc -ne 0)) {
            $diagnostic = $lines | Select-String '^FIXTURE_FAIL type=[A-Za-z0-9_$]+ site=[\w.$]+:-?\d+$' | Select-Object -First 1
            throw "Fixture $phase failed (exit $rc) $diagnostic"
        }
        $record[0]
    }
    $started = $true
    foreach ($phase in 'begin','callback','replay') { $events += Invoke-Phase $phase }
    $pids = @($events | ForEach-Object { [regex]::Match($_,'pid=(\d+)').Groups[1].Value } | Sort-Object -Unique)
    if ($pids.Count -ne 3 -or $pids -contains '') { throw 'Expected three distinct process IDs' }
} finally {
    try {
        if ($started) { $events += Invoke-Phase 'cleanup' }
    } finally {
        if ($remote -cnotmatch '^/data/local/tmp/nexo_mcp_oauth_fixture_[0-9a-f]{32}$') { throw 'Invalid fixture cleanup path' }
        & $adb -s $serial shell rm -r $remote
        if ($LASTEXITCODE) { throw 'Fixture directory cleanup failed' }
        & $adb -s $serial shell test ! -e $remote
        if ($LASTEXITCODE) { throw 'Fixture directory still exists' }
    }
}
$events += 'FIXTURE directory_removed=true'
$events += "DEVICE serial=$serial API=34"
if ($DebugApk) { $events += "APK version=$versionName versionCode=$versionCode SHA256=$digest" } else { $events += 'SOURCE current debug classes and DEX intermediates' }
$events | Set-Content "$build/last-success.txt"
$events
