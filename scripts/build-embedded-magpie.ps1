param(
    [Parameter(Mandatory = $true)][string]$Go,
    [Parameter(Mandatory = $true)][string]$WorkDirectory,
    [Parameter(Mandatory = $true)][string]$OutputDirectory,
    [string]$AssetDirectory = (Join-Path $OutputDirectory '../assets'),
    [switch]$HostTest
)
$ErrorActionPreference = 'Stop'
$argsList = @('--go', $Go, '--work', $WorkDirectory, '--jni', $OutputDirectory, '--assets', $AssetDirectory)
if ($HostTest) { $argsList += '--host-test' }
python (Join-Path $PSScriptRoot 'build_embedded_magpie.py') @argsList
if ($LASTEXITCODE -ne 0) { throw 'Embedded Magpie build failed' }
