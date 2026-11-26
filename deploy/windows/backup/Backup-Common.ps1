$ErrorActionPreference='Stop'
function Get-BackupCredential([string]$Directory,[string]$Name){
    $file=Join-Path $Directory "$Name.xml"
    if(-not (Test-Path -LiteralPath $file)){throw "缺少当前Windows账号可解密的凭据：$Name"}
    $credential=Import-Clixml -LiteralPath $file
    if($credential -isnot [PSCredential] -or $credential.UserName -notmatch '^[a-z][a-z0-9_]{0,62}$'){throw '凭据类型或角色名称不正确。'}
    return $credential
}
function New-BackupPsql([string]$PgBin,[PSCredential]$Credential,[string]$Database){
    if($Database -notmatch '^[a-z][a-z0-9_]{0,62}$'){throw '数据库名称不正确。'}
    $info=New-Object Diagnostics.ProcessStartInfo
    $info.FileName=Join-Path $PgBin 'psql.exe';$info.Arguments="-X -w -q -A -t -v ON_ERROR_STOP=1 -v VERBOSITY=sqlstate -h 127.0.0.1 -p 5432 -U $($Credential.UserName) -d $Database"
    $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
    # Windows PowerShell 5.1 uses .NET Framework. The SQL sent by these deployment scripts is ASCII.
    if ($info.PSObject.Properties['StandardInputEncoding']) {
        $info.StandardInputEncoding = New-Object Text.UTF8Encoding($false)
    }
    $info.StandardOutputEncoding = New-Object Text.UTF8Encoding($false)
    $info.EnvironmentVariables['PGPASSWORD']=$Credential.GetNetworkCredential().Password;$info.EnvironmentVariables['PGCLIENTENCODING']='UTF8';$info.EnvironmentVariables['PGCONNECT_TIMEOUT']='5';$info.EnvironmentVariables['LC_MESSAGES']='C'
    return $info
}
function Invoke-BackupSql([string]$PgBin,[PSCredential]$Credential,[string]$Database,[string]$Sql){
    $info=New-BackupPsql $PgBin $Credential $Database;$process=[Diagnostics.Process]::Start($info)
    $output=$process.StandardOutput.ReadToEndAsync();$errors=$process.StandardError.ReadToEndAsync()
    try{$process.StandardInput.WriteLine($Sql);$process.StandardInput.Close();if(-not $process.WaitForExit(60000)){$process.Kill();throw 'SQL执行超时。'};$result=$output.GetAwaiter().GetResult().Trim();$errorText=$errors.GetAwaiter().GetResult();if($process.ExitCode -ne 0){$state=[regex]::Match($errorText,':\s+([A-Z0-9]{5}):').Groups[1].Value;throw "SQL执行失败，SQLSTATE=$state；未输出SQL或数据库错误正文。"};return $result}
    finally{$info.EnvironmentVariables.Remove('PGPASSWORD');$process.Dispose()}
}
function Invoke-BackupTool([string]$PgBin,[string]$Tool,[PSCredential]$Credential,[string[]]$ToolArguments){
    if($Tool -notin @('pg_dump.exe','pg_restore.exe')){throw '工具不受支持。'}
    $previous=$env:PGPASSWORD;$previousEncoding=$env:PGCLIENTENCODING
    try{$env:PGPASSWORD=$Credential.GetNetworkCredential().Password;$env:PGCLIENTENCODING='UTF8';$output=& (Join-Path $PgBin $Tool) @ToolArguments 2>&1;if($LASTEXITCODE -ne 0){throw "$Tool 执行失败；未输出可能含业务内容的工具正文。"}}
    finally{$env:PGPASSWORD=$previous;$env:PGCLIENTENCODING=$previousEncoding}
}
function Get-BackupFacts([string]$PgBin,[PSCredential]$Credential,[string]$Database,[string]$Snapshot){
    if($Snapshot -and $Snapshot -notmatch '^[A-Fa-f0-9]+-[A-Fa-f0-9]+-[0-9]+$'){throw '快照格式不正确。'}
    $prefix='BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;'
    if($Snapshot){$prefix+=" SET TRANSACTION SNAPSHOT '$Snapshot';"}
    $tables=(Invoke-BackupSql $PgBin $Credential $Database "$prefix SELECT tablename FROM pg_tables WHERE schemaname='dental' ORDER BY tablename; COMMIT;") -split '\r?\n'
    if(-not $tables -or @($tables|Where-Object {$_ -notmatch '^[a-z_]+$'}).Count){throw '无法枚举受管业务表。'}
    $countQueries=@($tables|ForEach-Object {"SELECT '$_' AS name,count(*) AS n FROM dental.$_"}) -join ' UNION ALL '
    $sql="$prefix SELECT json_build_object('counts',(SELECT json_object_agg(name,n ORDER BY name) FROM ($countQueries) c),'money',json_build_object('invoices',(SELECT coalesce(sum(total_amount),0)::numeric(30,2)::text FROM dental.invoice WHERE document_status='CONFIRMED'),'paid',(SELECT coalesce(sum(amount),0)::numeric(30,2)::text FROM dental.receipt WHERE valid),'refunded',(SELECT coalesce(sum(amount),0)::numeric(30,2)::text FROM dental.refund WHERE valid)),'migrations',(SELECT json_agg(json_build_object('version',version,'checksum',checksum,'success',success) ORDER BY installed_rank) FROM dental.flyway_schema_history)); COMMIT;"
    return (Invoke-BackupSql $PgBin $Credential $Database $sql)|ConvertFrom-Json
}
function Assert-BackupChild([string]$Root,[string]$Path){
    $absoluteRoot=[IO.Path]::GetFullPath($Root).TrimEnd('\','/')+[IO.Path]::DirectorySeparatorChar
    $absolutePath=[IO.Path]::GetFullPath($Path)
    if(-not $absolutePath.StartsWith($absoluteRoot,[StringComparison]::OrdinalIgnoreCase)){throw '文件必须在指定备份目录内。'}
    return $absolutePath
}
function Get-BackupRetention([object[]]$Records){
    $sorted=@($Records|Sort-Object Time -Descending);$keep=@{}
    foreach($record in @($sorted|Group-Object {$_.Time.ToString('yyyy-MM-dd')}|Sort-Object {$_.Group[0].Time} -Descending|Select-Object -First 7|ForEach-Object {$_.Group[0]})){$keep[$record.File]=$true}
    $calendar=[Globalization.CultureInfo]::InvariantCulture.Calendar
    foreach($record in @($sorted|Group-Object {$d=$_.Time.AddDays(3-(([int]$_.Time.DayOfWeek+6)%7));'{0}-{1}' -f $d.Year,$calendar.GetWeekOfYear($d,[Globalization.CalendarWeekRule]::FirstFourDayWeek,[DayOfWeek]::Monday)}|Sort-Object {$_.Group[0].Time} -Descending|Select-Object -First 4|ForEach-Object {$_.Group[0]})){$keep[$record.File]=$true}
    return $keep
}
