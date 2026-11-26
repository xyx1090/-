[CmdletBinding()]
param([string]$InstallRoot='D:\Dental',[Parameter(Mandatory)][ValidatePattern('^\\\\[^\\]+\\[^\\]+')][string]$OffServerDirectory,[Parameter(Mandatory)][PSCredential]$TaskCredential)
$ErrorActionPreference='Stop'
$backupScript=Join-Path $InstallRoot 'deploy\windows\backup\Backup-Database.ps1'
if(-not (Test-Path -LiteralPath $backupScript)){throw '请先复制部署包并核对安装目录。'}
if(Get-ScheduledTask -TaskName DentalDailyBackup -ErrorAction SilentlyContinue){throw '同名任务已存在，请先核查其配置，脚本不会覆盖。'}
foreach($path in @($InstallRoot,$OffServerDirectory)){if($path.Contains('"')){throw '目录不能包含双引号。'}}
$private=Join-Path $InstallRoot 'private';$backups=Join-Path $InstallRoot 'backups'
$arguments="-NoProfile -NonInteractive -File `"$backupScript`" -Environment Stage -CredentialDirectory `"$private`" -OutputDirectory `"$backups`" -OffServerDirectory `"$OffServerDirectory`""
$action=New-ScheduledTaskAction -Execute 'powershell.exe' -Argument $arguments
$trigger=New-ScheduledTaskTrigger -Daily -At '02:00'
$settings=New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Hours 1) -MultipleInstances IgnoreNew
$null=Register-ScheduledTask -TaskName DentalDailyBackup -Action $action -Trigger $trigger -Settings $settings -User $TaskCredential.UserName -Password $TaskCredential.GetNetworkCredential().Password -Description 'Dental stage daily consistent backup and verified off-server copy'
Write-Host '每日02:00备份任务已登记；须由任务账号验证DPAPI凭据及外部共享访问，手动运行一次并检查最后结果。'
