[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$')][string]$UserId,[string]$InstallRoot='D:\Dental')
$ErrorActionPreference='Stop'
$confirm=Read-Host '再次输入首管理员的真实用户编号'
if($confirm -ne $UserId){throw '两次用户编号不一致。'}
$names=@('SPRING_PROFILES_ACTIVE','SPRING_CONFIG_ADDITIONAL_LOCATION','DENTAL_SERVER_ADDRESS','DENTAL_DEV_AUTH_ENABLED');$previous=@{}
foreach($name in $names){$previous[$name]=[Environment]::GetEnvironmentVariable($name)}
try{
    $env:SPRING_PROFILES_ACTIVE='stage';$env:SPRING_CONFIG_ADDITIONAL_LOCATION='file:'+(Join-Path $InstallRoot 'private\application-stage.yml').Replace('\','/');$env:DENTAL_SERVER_ADDRESS='127.0.0.1';$env:DENTAL_DEV_AUTH_ENABLED='false'
    & (Join-Path $InstallRoot 'jdk-21\bin\java.exe') -Xms64m -Xmx256m -jar (Join-Path $InstallRoot 'app\dental-api.jar') bootstrap-admin $UserId $confirm
    if($LASTEXITCODE -ne 0){throw '首管理员初始化失败，请保留脱敏日志；脚本不覆盖已有管理员。'}
}finally{foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$previous[$name])}}
