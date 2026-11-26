[CmdletBinding()]
param([string]$PrivateDirectory='D:\Dental\private',[string]$AppId='wx9cb1aabadfea9642')
. (Join-Path $PSScriptRoot '../backup/Backup-Common.ps1')
if($AppId -notmatch '^wx[0-9a-f]{16}$'){throw '小程序AppID格式不正确。'}
$path=Join-Path $PrivateDirectory 'application-stage.yml'
if(Test-Path -LiteralPath $path){throw '配置文件已存在，请在受控本机编辑并核对；脚本不会覆盖。'}
$database=Get-BackupCredential $PrivateDirectory 'dental_stage_app'
$secret=Read-Host '输入服务端AppSecret（隐藏输入）' -AsSecureString
$secretCredential=New-Object PSCredential('wechat',$secret)
if($secret.Length -eq 0){throw 'AppSecret不能为空。'}
$dbValue=$database.GetNetworkCredential().Password|ConvertTo-Json -Compress
$appValue=$secretCredential.GetNetworkCredential().Password|ConvertTo-Json -Compress
@"
spring:
  datasource:
    url: jdbc:postgresql://127.0.0.1:5432/dental_stage?currentSchema=dental
    username: dental_stage_app
    password: $dbValue
dental:
  wechat:
    app-id: '$AppId'
    app-secret: $appValue
"@|Set-Content -LiteralPath $path -Encoding UTF8
$database=$null;$secret=$null;$secretCredential=$null;$dbValue=$null;$appValue=$null
Write-Host '已写入服务器私有配置；请限制NTFS权限，再安装服务。'
