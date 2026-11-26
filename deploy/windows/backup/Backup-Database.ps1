# Compatible with Windows PowerShell 5.1; credentials are local DPAPI files, never in the dump.
[CmdletBinding()]
param([ValidateSet('Dev','Test','Stage','Prod')][string]$Environment='Stage',[string]$CredentialDirectory='D:\Dental\private',[string]$OutputDirectory='D:\Dental\backups',[string]$OffServerDirectory,[string]$PgBin='C:\Program Files\PostgreSQL\18\bin')
. (Join-Path $PSScriptRoot 'Backup-Common.ps1')
$suffix=$Environment.ToLowerInvariant();$database="dental_$suffix";$credential=Get-BackupCredential $CredentialDirectory "dental_${suffix}_migrator"
if($credential.UserName -ne "dental_${suffix}_migrator"){throw '备份角色与环境不匹配。'}
if($OffServerDirectory -and $OffServerDirectory -notmatch '^\\\\[^\\]+\\[^\\]+'){throw '服务器外副本须指定独立主机的UNC共享路径。'}
if($OffServerDirectory -and (($OffServerDirectory -split '\\')[2] -in @('localhost','127.0.0.1',$env:COMPUTERNAME))){throw '服务器外副本不能指向本机共享。'}
$null=New-Item -ItemType Directory -Path $OutputDirectory -Force
$stem="dental_${suffix}_$([DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffZ'))_$([guid]::NewGuid().ToString('N').Substring(0,8))"
$dump=Assert-BackupChild $OutputDirectory (Join-Path $OutputDirectory "$stem.dump")
$manifestPath=Assert-BackupChild $OutputDirectory (Join-Path $OutputDirectory "$stem.manifest.json")
$timer=[Diagnostics.Stopwatch]::StartNew();$started=[DateTime]::UtcNow.ToString('o')
$info=New-BackupPsql $PgBin $credential $database;$snapshotProcess=[Diagnostics.Process]::Start($info);$snapshotError=$snapshotProcess.StandardError.ReadToEndAsync()
try{
    $snapshotProcess.StandardInput.WriteLine("BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY; SELECT pg_export_snapshot();")
    $snapshotLine=$snapshotProcess.StandardOutput.ReadLineAsync()
    if(-not $snapshotLine.Wait(15000)){throw '导出快照超时。'}
    $snapshot=$snapshotLine.GetAwaiter().GetResult()
    if($snapshot -notmatch '^[A-Fa-f0-9]+-[A-Fa-f0-9]+-[0-9]+$'){throw '未获取有效数据库快照。'}
    Invoke-BackupTool $PgBin 'pg_dump.exe' $credential @('-w','-h','127.0.0.1','-p','5432','-U',$credential.UserName,'-d',$database,'--format=custom','--no-owner','--no-privileges',"--snapshot=$snapshot",'-f',$dump)
    $facts=Get-BackupFacts $PgBin $credential $database $snapshot
    $manifest=[ordered]@{format='dental-backup-v1';environment=$Environment;database=$database;sourceHost=$env:COMPUTERNAME;snapshotStartedAt=$started;completedAt=[DateTime]::UtcNow.ToString('o');dumpFile=[IO.Path]::GetFileName($dump);sha256=(Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash.ToLowerInvariant();bytes=(Get-Item -LiteralPath $dump).Length;durationSeconds=$timer.Elapsed.TotalSeconds;facts=$facts;offServerCopy='UNVERIFIED'}
    $manifest|ConvertTo-Json -Depth 12|Set-Content -LiteralPath $manifestPath -Encoding UTF8
    if($OffServerDirectory){
        $null=New-Item -ItemType Directory -Path $OffServerDirectory -Force
        $remoteDump=Join-Path $OffServerDirectory ([IO.Path]::GetFileName($dump));Copy-Item -LiteralPath $dump -Destination $remoteDump
        if((Get-FileHash -LiteralPath $remoteDump -Algorithm SHA256).Hash.ToLowerInvariant() -ne $manifest.sha256){throw '服务器外副本摘要不一致。'}
        $manifest.offServerCopy='HASH_VERIFIED';$manifest|ConvertTo-Json -Depth 12|Set-Content -LiteralPath $manifestPath -Encoding UTF8
        Copy-Item -LiteralPath $manifestPath -Destination (Join-Path $OffServerDirectory ([IO.Path]::GetFileName($manifestPath)))
    }
    # Keep the most recent 7 daily points plus the most recent point in each of 4 ISO weeks.
    # Only complete, recognized pairs owned by this environment are eligible for pruning.
    $records=@(Get-ChildItem -LiteralPath $OutputDirectory -Filter "dental_${suffix}_*.manifest.json" -File|ForEach-Object {
        $data=Get-Content -LiteralPath $_.FullName -Raw|ConvertFrom-Json
        if($data.format -eq 'dental-backup-v1' -and $data.environment -eq $Environment -and $data.sourceHost -eq $env:COMPUTERNAME -and $data.dumpFile -eq ($_.Name -replace '\.manifest\.json$','.dump') -and (Test-Path -LiteralPath (Assert-BackupChild $OutputDirectory (Join-Path $OutputDirectory $data.dumpFile)))){[pscustomobject]@{File=$_.FullName;Data=$data;Time=([DateTimeOffset]($data.snapshotStartedAt)).UtcDateTime}}
    }|Sort-Object Time -Descending)
    $keep=Get-BackupRetention $records
    foreach($record in $records){if(-not $keep.ContainsKey($record.File)){
        $ownManifest=Assert-BackupChild $OutputDirectory $record.File;$ownDump=Assert-BackupChild $OutputDirectory (Join-Path $OutputDirectory $record.Data.dumpFile)
        Remove-Item -LiteralPath $ownDump;Remove-Item -LiteralPath $ownManifest
    }}
    Write-Host "备份完成：$manifestPath；外部副本：$($manifest.offServerCopy)。"
}finally{
    if(-not $snapshotProcess.HasExited){$snapshotProcess.StandardInput.WriteLine('ROLLBACK;');$snapshotProcess.StandardInput.Close();if(-not $snapshotProcess.WaitForExit(3000)){$snapshotProcess.Kill()}}
    $null=$snapshotError.GetAwaiter().GetResult();$snapshotProcess.Dispose();$info.EnvironmentVariables.Remove('PGPASSWORD');$credential=$null
}
