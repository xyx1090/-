[CmdletBinding()]
param([string]$InstallRoot='D:\Dental')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath($InstallRoot)
$wrapper=Join-Path $root 'app\dental-api.exe';$jar=Join-Path $root 'app\dental-api.jar';$xml=Join-Path $root 'app\dental-api.xml'
foreach($path in @($wrapper,$jar,$xml,(Join-Path $root 'jdk-21\bin\java.exe'),(Join-Path $root 'private\application-stage.yml'))){if(-not (Test-Path -LiteralPath $path -PathType Leaf)){throw "缺少部署文件：$path"}}
if($root -ne 'D:\Dental'){throw '当前XML固定为D:\Dental；请先明确调整XML、IIS及私有配置路径，再安装。'}
if(Get-Service -Name DentalApi -ErrorAction SilentlyContinue){throw 'DentalApi已存在，请按升级说明备份并核对，安装脚本不会覆盖现有服务。'}
[xml]$config=Get-Content -LiteralPath $xml -Raw
if($config.service.id -ne 'DentalApi' -or $config.service.env.Where({$_.name -eq 'DENTAL_DEV_AUTH_ENABLED'}).value -ne 'false'){throw '服务配置编号或模拟身份开关不正确。'}
$null=New-Item -ItemType Directory -Path (Join-Path $root 'logs\application'),(Join-Path $root 'logs\wrapper') -Force
& $wrapper install
if($LASTEXITCODE -ne 0){throw 'WinSW安装失败，请保留输出及wrapper日志。'}
Write-Host '服务已安装，尚未启动。请在服务属性中配置专用dental_svc账号及“作为服务登录”权限，设置NTFS权限，再运行Start-CheckedService.ps1。'
