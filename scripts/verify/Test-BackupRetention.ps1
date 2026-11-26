[CmdletBinding()]
param()
. (Join-Path $PSScriptRoot '../../deploy/windows/backup/Backup-Common.ps1')
$latest=[DateTime]::Parse('2026-01-15T12:00:00Z').ToUniversalTime()
$records=@(for($day=0;$day -lt 40;$day++){
    [pscustomobject]@{File="late-$day";Time=$latest.AddDays(-$day)}
    [pscustomobject]@{File="early-$day";Time=$latest.AddDays(-$day).AddHours(-2)}
})
# Independent calendar: 7 recent daily points plus Jan 4 and Dec 28 weekly points.
$expected=@(0,1,2,3,4,5,6,11,18|ForEach-Object {"late-$_"}|Sort-Object)
$actual=@((Get-BackupRetention $records).Keys|Sort-Object)
if(($expected -join ',') -ne ($actual -join ',')){throw '跨年保留策略不匹配独立日历期望。'}
if((Get-BackupRetention @()).Count -ne 0){throw '空备份集合应保留空集合。'}
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../.private/backups'))
$inside=Assert-BackupChild $root (Join-Path $root 'example.dump')
if(-not $inside.StartsWith($root,[StringComparison]::OrdinalIgnoreCase)){throw '受管路径检查失败。'}
$blocked=$false;try{$null=Assert-BackupChild $root (Join-Path $root '../outside.dump')}catch{$blocked=$true}
if(-not $blocked){throw '越出备份目录的路径必须拒绝。'}
Write-Host 'PASS: 80个跨年备份的7日4周保留、同日取最新、空集合与路径边界；未执行文件删除。'
