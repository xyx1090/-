[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
& node (Join-Path $PSScriptRoot 'validate-contracts.js') (Join-Path $root 'specs/001-chain-dental-management/contracts/openapi.json')
if($LASTEXITCODE -ne 0) { throw '接口契约静态检查失败。' }
