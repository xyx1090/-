[CmdletBinding()]
param([string]$InstallRoot='D:\Dental',[string]$ReleaseJar)
. (Join-Path $PSScriptRoot '../backup/Backup-Common.ps1')
$credential=Get-BackupCredential (Join-Path $InstallRoot 'private') 'dental_stage_migrator'
$jar=if($ReleaseJar){$ReleaseJar}else{Join-Path $InstallRoot 'app\dental-api.jar'}
$java=Join-Path $InstallRoot 'jdk-21\bin\java.exe'
if(-not (Test-Path -LiteralPath $jar) -or -not (Test-Path -LiteralPath $java)){throw '请先准备打包JAR和JDK21。'}
$names=@('DENTAL_MIGRATION_ENV','DENTAL_MIGRATION_URL','DENTAL_MIGRATION_USER','DENTAL_MIGRATION_PASSWORD');$previous=@{}
foreach($name in $names){$previous[$name]=[Environment]::GetEnvironmentVariable($name)}
try{
    $env:DENTAL_MIGRATION_ENV='stage';$env:DENTAL_MIGRATION_URL='jdbc:postgresql://127.0.0.1:5432/dental_stage';$env:DENTAL_MIGRATION_USER=$credential.UserName;$env:DENTAL_MIGRATION_PASSWORD=$credential.GetNetworkCredential().Password
    & $java -Xms64m -Xmx256m -jar $jar migrate
    if($LASTEXITCODE -ne 0){throw '独立迁移失败，禁止启动新版本。'}
}finally{foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$previous[$name])};$credential=$null}
