[CmdletBinding()]
param([ValidateSet('Dev','Test','Stage','Prod')][string]$Environment = 'Dev')
. (Join-Path $PSScriptRoot 'Database-Common.ps1')
$suffix = $Environment.ToLowerInvariant()
$credential = Get-DentalCredential "dental_${suffix}_migrator"
$jar = Join-Path $script:DentalRoot 'backend/target/dental-api.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw '请先执行 scripts/verify/Build-Backend.ps1。' }
$names = @('DENTAL_MIGRATION_ENV','DENTAL_MIGRATION_URL','DENTAL_MIGRATION_USER','DENTAL_MIGRATION_PASSWORD')
$prior = @{}
foreach ($name in $names) { $prior[$name] = [Environment]::GetEnvironmentVariable($name) }
try {
    $env:DENTAL_MIGRATION_ENV = $suffix
    $env:DENTAL_MIGRATION_URL = "jdbc:postgresql://127.0.0.1:5432/dental_$suffix"
    $env:DENTAL_MIGRATION_USER = $credential.UserName
    $env:DENTAL_MIGRATION_PASSWORD = $credential.GetNetworkCredential().Password
    & java -jar $jar migrate
    if ($LASTEXITCODE -ne 0) { throw '数据库迁移失败，请检查迁移校验结果。' }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $prior[$name]) }
    $credential = $null
}
