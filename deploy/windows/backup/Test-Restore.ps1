[CmdletBinding()]
param([Parameter(Mandatory)][string]$ManifestPath,[string]$CredentialDirectory='D:\Dental\private',[string]$PgBin='C:\Program Files\PostgreSQL\18\bin')
. (Join-Path $PSScriptRoot 'Backup-Common.ps1')
$manifestFile=Get-Item -LiteralPath $ManifestPath;$manifest=Get-Content -LiteralPath $manifestFile.FullName -Raw|ConvertFrom-Json
if($manifest.format -ne 'dental-backup-v1' -or $manifest.dumpFile -notmatch '^dental_(dev|test|stage|prod)_[0-9TZ]+_[0-9a-f]{8}\.dump$'){throw '不是受管备份清单。'}
$dump=Assert-BackupChild $manifestFile.DirectoryName (Join-Path $manifestFile.DirectoryName $manifest.dumpFile)
if((Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash.ToLowerInvariant() -ne $manifest.sha256){throw '备份文件摘要校验失败。'}
$admin=Get-BackupCredential $CredentialDirectory 'postgres-admin'
$tag=[DateTime]::UtcNow.ToString('yyyyMMddHHmmss')+'_'+[guid]::NewGuid().ToString('N').Substring(0,6)
$database="dental_restorecheck_$tag";$owner="dental_restoreowner_$tag";$reader="dental_restoreread_$tag"
$ownerSecret=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N');$readerSecret=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')
$timer=[Diagnostics.Stopwatch]::StartNew()
# No DROP, --clean or --create. PostgreSQL must reject any accidental name collision.
$null=Invoke-BackupSql $PgBin $admin postgres "CREATE ROLE $owner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD '$ownerSecret'; CREATE ROLE $reader LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD '$readerSecret';"
$null=Invoke-BackupSql $PgBin $admin postgres "CREATE DATABASE $database OWNER $owner TEMPLATE template0 ENCODING 'UTF8';"
$null=Invoke-BackupSql $PgBin $admin postgres "REVOKE ALL ON DATABASE $database FROM PUBLIC; GRANT CONNECT ON DATABASE $database TO $reader; COMMENT ON DATABASE $database IS 'chain-dental-isolated-restore-v1';"
$ownerCredential=New-Object PSCredential($owner,(ConvertTo-SecureString $ownerSecret -AsPlainText -Force));$readerCredential=New-Object PSCredential($reader,(ConvertTo-SecureString $readerSecret -AsPlainText -Force))
$ownerCredential|Export-Clixml -LiteralPath (Join-Path $CredentialDirectory "$owner.xml");$readerCredential|Export-Clixml -LiteralPath (Join-Path $CredentialDirectory "$reader.xml");$ownerSecret=$null;$readerSecret=$null
Invoke-BackupTool $PgBin 'pg_restore.exe' $ownerCredential @('-w','-h','127.0.0.1','-p','5432','-U',$owner,'-d',$database,'--no-owner','--no-privileges','--exit-on-error','--single-transaction',$dump)
$null=Invoke-BackupSql $PgBin $ownerCredential $database "GRANT USAGE ON SCHEMA dental TO $reader; GRANT SELECT ON ALL TABLES IN SCHEMA dental TO $reader;"
$null=Invoke-BackupSql $PgBin $admin postgres "ALTER ROLE $reader SET default_transaction_read_only=on;"
$restored=Get-BackupFacts $PgBin $readerCredential $database ''
$expected=$manifest.facts|ConvertTo-Json -Depth 12 -Compress;$actual=$restored|ConvertTo-Json -Depth 12 -Compress
if($actual -ne $expected){throw "恢复事实不一致。隔离库 $database 已保留，未触碰原库。"}
$read=Invoke-BackupSql $PgBin $readerCredential $database "SELECT (SELECT count(*) FROM dental.clinic)::text||':'||(SELECT count(*) FROM dental.appointment)::text;"
$writeDenied=$false;try{$null=Invoke-BackupSql $PgBin $readerCredential $database "UPDATE dental.clinic SET name=name WHERE false;"}catch{$writeDenied=$true};if(-not $writeDenied){throw '恢复只读角色权限检查失败。'}
$result=[ordered]@{format='dental-restore-v1';verifiedAt=[DateTime]::UtcNow.ToString('o');database=$database;sourceManifest=$manifestFile.Name;sha256=$manifest.sha256;factsEqual=$true;readerQuery=$read;readerWriteDenied=$writeDenied;durationSeconds=$timer.Elapsed.TotalSeconds;snapshotAgeHours=([DateTimeOffset]::UtcNow-([DateTimeOffset]($manifest.snapshotStartedAt))).TotalHours;rtoWithin2Hours=($timer.Elapsed.TotalHours -le 2);dailySchedule='UNVERIFIED';offServerCopy=$manifest.offServerCopy;realCloudRpo='UNVERIFIED'}
$resultPath=Join-Path $manifestFile.DirectoryName "$database.result.json";$result|ConvertTo-Json -Depth 8|Set-Content -LiteralPath $resultPath -Encoding UTF8
Write-Host "全新隔离库恢复及只读验证通过：$database，用时$([math]::Round($timer.Elapsed.TotalSeconds,2))秒。证据：$resultPath"
