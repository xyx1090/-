[CmdletBinding()]
param([ValidateSet('Both','Dev','Test')][string]$Environment = 'Both')
. (Join-Path $PSScriptRoot 'Database-Common.ps1')
if (-not $IsWindows) { throw '请使用 Windows PowerShell 7。' }
$adminPath = Join-Path $script:DentalRoot '.private/postgres-admin.xml'
if (-not (Test-Path -LiteralPath $adminPath)) { & (Join-Path $PSScriptRoot 'Save-LocalCredential.ps1') }
$admin = Get-DentalCredential 'postgres-admin'
$environments = if ($Environment -eq 'Both') { @('dev','test') } else { @($Environment.ToLowerInvariant()) }
foreach ($suffix in $environments) {
    $database = "dental_$suffix"
    $migrator = "${database}_migrator"
    $runtime = "${database}_app"
    $marker = "chain-dental-managed-$suffix-v1"
    $existing = Invoke-DentalSql $admin 'postgres' "SELECT pg_get_userbyid(datdba)||'|'||coalesce(shobj_description(oid,'pg_database'),'') FROM pg_database WHERE datname='$database';"
    if ($existing -and $existing -ne "$migrator|$marker") { throw "数据库 $database 不是本脚本管理的库，已停止以保留现有数据。" }
    foreach ($role in @($migrator, $runtime)) {
        $credentialPath = Join-Path $script:DentalRoot ".private/$role.xml"
        $roleExists = (Invoke-DentalSql $admin 'postgres' "SELECT count(*) FROM pg_roles WHERE rolname='$role';") -eq '1'
        if ($roleExists -and -not (Test-Path -LiteralPath $credentialPath)) { throw "已有角色 $role 缺少匹配凭据，拒绝重置其密码。" }
        if (-not (Test-Path -LiteralPath $credentialPath)) {
            $password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
            $credential = [PSCredential]::new($role, (ConvertTo-SecureString $password -AsPlainText -Force))
            $credential | Export-Clixml -LiteralPath $credentialPath
            $password = $null
        }
        $credential = Get-DentalCredential $role
        if (-not $roleExists) {
            $password = $credential.GetNetworkCredential().Password.Replace("'", "''")
            $null = Invoke-DentalSql $admin 'postgres' "CREATE ROLE $role LOGIN PASSWORD '$password' NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS; COMMENT ON ROLE $role IS '$marker';"
            $password = $null
        }
        $valid = Invoke-DentalSql $admin 'postgres' "SELECT count(*) FROM pg_roles r WHERE rolname='$role' AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls AND shobj_description(r.oid,'pg_authid')='$marker' AND NOT EXISTS (SELECT 1 FROM pg_auth_members m WHERE m.member=r.oid);"
        if ($valid -ne '1') { throw "角色 $role 的权限或所有权标记不符合要求，已停止。" }
    }
    if (-not $existing) {
        $null = Invoke-DentalSql $admin 'postgres' "CREATE DATABASE $database OWNER $migrator ENCODING 'UTF8' TEMPLATE template0; COMMENT ON DATABASE $database IS '$marker';"
    }
    $null = Invoke-DentalSql $admin $database @"
REVOKE ALL ON DATABASE $database FROM PUBLIC;
GRANT CONNECT ON DATABASE $database TO $migrator, $runtime;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE EXTENSION IF NOT EXISTS btree_gist WITH SCHEMA public;
CREATE SCHEMA IF NOT EXISTS dental AUTHORIZATION $migrator;
REVOKE ALL ON SCHEMA dental FROM PUBLIC;
GRANT USAGE ON SCHEMA dental TO $runtime;
ALTER ROLE $migrator IN DATABASE $database SET search_path = dental,public;
ALTER ROLE $runtime IN DATABASE $database SET search_path = dental,public;
ALTER ROLE $runtime IN DATABASE $database SET timezone = 'Asia/Shanghai';
ALTER DEFAULT PRIVILEGES FOR ROLE $migrator IN SCHEMA dental GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO $runtime;
ALTER DEFAULT PRIVILEGES FOR ROLE $migrator IN SCHEMA dental GRANT USAGE,SELECT ON SEQUENCES TO $runtime;
ALTER DEFAULT PRIVILEGES FOR ROLE $migrator IN SCHEMA dental REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
"@
    $schemaOwner = Invoke-DentalSql $admin $database "SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname='dental';"
    if ($schemaOwner -ne $migrator) { throw 'dental schema 所有者不符，已停止。' }
    $null = Invoke-DentalSql (Get-DentalCredential $runtime) $database 'SELECT current_user;'
    $null = Invoke-DentalSql (Get-DentalCredential $migrator) $database 'SELECT current_user;'
    Write-Host "$database 已就绪：迁移与运行账号登录通过。"
}
$admin = $null
