[CmdletBinding()]
param([switch]$SkipBuild)
$ErrorActionPreference='Stop'
if(-not $SkipBuild){ & (Join-Path $PSScriptRoot 'Test-Native.ps1') -IntegrationTests 'FullDemoSeedIT,AuthorizationMatrixIT'; if($LASTEXITCODE -ne 0){throw '规模或权限验证失败。'} }
& (Join-Path $PSScriptRoot '../dev/Seed-Demo.ps1') -Environment Dev -Story Full
& (Join-Path $PSScriptRoot 'Smoke-Foundation.ps1') -Catalog
