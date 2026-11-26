[CmdletBinding()]
param([string]$PrivateDirectory='D:\Dental\private',[string]$PgBin='C:\Program Files\PostgreSQL\18\bin')
. (Join-Path $PSScriptRoot '../backup/Backup-Common.ps1')
$null=New-Item -ItemType Directory -Path $PrivateDirectory -Force
$adminPath=Join-Path $PrivateDirectory 'postgres-admin.xml'
if(-not (Test-Path -LiteralPath $adminPath)){Get-Credential -UserName postgres -Message '输入服务器本机PostgreSQL管理员凭据（只保存到当前电脑）'|Export-Clixml -LiteralPath $adminPath}
$admin=Get-BackupCredential $PrivateDirectory 'postgres-admin'
$existing=Invoke-BackupSql $PgBin $admin postgres "SELECT pg_get_userbyid(datdba)||'|'||coalesce(shobj_description(oid,'pg_database'),'') FROM pg_database WHERE datname='dental_stage';"
if($existing -and $existing -ne 'dental_stage_migrator|chain-dental-managed-stage-v1'){throw '已有dental_stage不是本脚本管理的库，停止以保留原数据。'}
foreach($role in @('dental_stage_migrator','dental_stage_app')){
    $file=Join-Path $PrivateDirectory "$role.xml";$exists=Invoke-BackupSql $PgBin $admin postgres "SELECT count(*) FROM pg_roles WHERE rolname='$role';"
    if($exists -eq '1'){if(-not (Test-Path -LiteralPath $file)){throw "角色$role已存在但缺少本机凭据，脚本不重置密码。"};$null=Get-BackupCredential $PrivateDirectory $role;continue}
    if(Test-Path -LiteralPath $file){throw '角色和凭据状态不一致，请核对后处理。'}
    $secret=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')
    $null=Invoke-BackupSql $PgBin $admin postgres "CREATE ROLE $role LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION CONNECTION LIMIT 4 PASSWORD '$secret';"
    (New-Object PSCredential($role,(ConvertTo-SecureString $secret -AsPlainText -Force)))|Export-Clixml -LiteralPath $file;$secret=$null
}
if(-not $existing){
    $null=Invoke-BackupSql $PgBin $admin postgres "CREATE DATABASE dental_stage OWNER dental_stage_migrator TEMPLATE template0 ENCODING 'UTF8';"
    $null=Invoke-BackupSql $PgBin $admin postgres "COMMENT ON DATABASE dental_stage IS 'chain-dental-managed-stage-v1';"
}
$null=Invoke-BackupSql $PgBin $admin dental_stage "REVOKE ALL ON DATABASE dental_stage FROM PUBLIC; GRANT CONNECT ON DATABASE dental_stage TO dental_stage_app; REVOKE CREATE ON SCHEMA public FROM PUBLIC; CREATE EXTENSION IF NOT EXISTS btree_gist; CREATE SCHEMA IF NOT EXISTS dental AUTHORIZATION dental_stage_migrator; GRANT USAGE ON SCHEMA dental TO dental_stage_app; ALTER DEFAULT PRIVILEGES FOR ROLE dental_stage_migrator IN SCHEMA dental GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO dental_stage_app; ALTER ROLE dental_stage_app IN DATABASE dental_stage SET search_path=dental,public; ALTER ROLE dental_stage_migrator IN DATABASE dental_stage SET search_path=dental,public;"
Write-Host 'Stage库及迁移／运行角色已准备；请执行独立迁移。管理员和运行秘密不得复制到开发电脑。'
