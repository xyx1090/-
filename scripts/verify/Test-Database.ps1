[CmdletBinding()]
param()
. (Join-Path $PSScriptRoot '../dev/Database-Common.ps1')
Assert-DentalTestTarget 'jdbc:postgresql://127.0.0.1:5432/dental_test'
foreach ($bad in @('jdbc:postgresql://example.com:5432/dental_test','jdbc:postgresql://127.0.0.1:5432/dental_dev')) {
    $rejected = $false
    try { Assert-DentalTestTarget $bad } catch { $rejected = $true }
    if (-not $rejected) { throw '测试目标保护失败。' }
}
foreach ($suffix in @('dev','test')) {
    $database = "dental_$suffix"
    $runtime = Get-DentalCredential "${database}_app"
    $permissions = Invoke-DentalSql $runtime $database "SELECT has_schema_privilege(current_user,'dental','CREATE'),has_database_privilege(current_user,current_database(),'CREATE'),has_database_privilege(current_user,current_database(),'TEMP');"
    if ($permissions -ne 'f|f|f') { throw "$database 运行账号拥有不应有的 DDL 权限。" }
    $rejected = $false
    try { $null = Invoke-DentalSql $runtime $database 'BEGIN; CREATE TABLE dental.forbidden_probe(id integer); ROLLBACK;' } catch { $rejected = $true }
    if (-not $rejected) { throw '运行账号建表未被拒绝。' }
    $other = if ($suffix -eq 'dev') { 'dental_test' } else { 'dental_dev' }
    $rejected = $false
    try { $null = Invoke-DentalSql $runtime $other 'SELECT 1;' } catch { $rejected = $true }
    if (-not $rejected) { throw '跨库连接未被拒绝。' }
    Write-Host "$database：无 DDL 权限，跨环境连接被拒绝。"
}
Write-Host '数据库隔离检查通过。'
