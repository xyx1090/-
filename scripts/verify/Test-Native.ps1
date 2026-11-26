[CmdletBinding()]
param([ValidatePattern('^[A-Za-z0-9_*,]+$')][string]$IntegrationTests='*IT')
. (Join-Path $PSScriptRoot '../dev/Database-Common.ps1')
Assert-DentalTestTarget 'jdbc:postgresql://127.0.0.1:5432/dental_test'
$names = @('DENTAL_TEST_URL','DENTAL_TEST_APP_PASSWORD','DENTAL_TEST_MIGRATOR_PASSWORD')
$prior = @{}
foreach ($name in $names) { $prior[$name] = [Environment]::GetEnvironmentVariable($name) }
try {
    $env:DENTAL_TEST_URL = 'jdbc:postgresql://127.0.0.1:5432/dental_test'
    $env:DENTAL_TEST_APP_PASSWORD = (Get-DentalCredential 'dental_test_app').GetNetworkCredential().Password
    $env:DENTAL_TEST_MIGRATOR_PASSWORD = (Get-DentalCredential 'dental_test_migrator').GetNetworkCredential().Password
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'Build-Backend.ps1') -Integration -IntegrationTests $IntegrationTests
    if ($LASTEXITCODE -ne 0) { throw '真实 PostgreSQL 集成测试失败。' }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $prior[$name]) }
}
