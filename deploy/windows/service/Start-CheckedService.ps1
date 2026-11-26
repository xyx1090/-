[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$service=Get-CimInstance Win32_Service -Filter "Name='DentalApi'"
if(-not $service){throw '尚未安装 DentalApi 服务。'}
$allowed=@('.\dental_svc',"$env:COMPUTERNAME\dental_svc")
if($service.StartName -notin $allowed){throw '请先在 Windows 服务属性中设置专用 dental_svc 账号，再启动。'}
Start-Service -Name DentalApi
Write-Host '启动已请求；请继续检查回环健康地址、服务日志与数据库状态。'
