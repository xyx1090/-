#requires -Version 7.0
[CmdletBinding()]
param([ValidateSet('Test')][string]$Environment='Test',[ValidateRange(20,20)][int]$Users=20,[ValidateRange(200,200)][int]$Requests=200)
. (Join-Path $PSScriptRoot '../dev/Database-Common.ps1')
Assert-DentalTestTarget 'jdbc:postgresql://127.0.0.1:5432/dental_test'
$marker=Invoke-DentalSql -Credential (Get-DentalCredential 'dental_test_app') -Database dental_test -Sql "SELECT shobj_description(oid,'pg_database') FROM pg_database WHERE datname=current_database();"
if($marker -ne 'chain-dental-managed-test-v1'){throw '拒绝对非受管测试库运行负载。'}
# Recreate only fixtures in the explicitly guarded test schema; Dev and cloud databases are never accepted.
$testMigrator=Get-DentalCredential 'dental_test_migrator'
$testTables=(Invoke-DentalSql -Credential $testMigrator -Database dental_test -Sql "SELECT tablename FROM pg_tables WHERE schemaname='dental' AND tablename<>'flyway_schema_history' ORDER BY tablename;") -split '\r?\n'
if(-not $testTables -or @($testTables|Where-Object {$_ -notmatch '^[a-z_]+$'}).Count){throw '受管测试表名称异常。'}
$null=Invoke-DentalSql -Credential $testMigrator -Database dental_test -Sql ('TRUNCATE '+(($testTables|ForEach-Object {"dental.$_"}) -join ',')+';')
$testMigrator=$null
$jar=Join-Path $script:DentalRoot 'backend/target/dental-api.jar'
$java=Join-Path $env:JAVA_HOME 'bin/java.exe'
if(-not (Test-Path -LiteralPath $java)){throw '请配置真实JDK的JAVA_HOME，避免把Oracle启动转发器作为JVM测量。'}
$credential=Get-DentalCredential 'dental_test_app'
function New-TestProcess([string]$Executable,[string[]]$Arguments){
    $start=[Diagnostics.ProcessStartInfo]::new($Executable);$start.UseShellExecute=$false;$start.CreateNoWindow=$true;$start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
    foreach($arg in $Arguments){$start.ArgumentList.Add($arg)}
    $start.Environment['DENTAL_DB_URL']='jdbc:postgresql://127.0.0.1:5432/dental_test?currentSchema=dental';$start.Environment['DENTAL_DB_USER']=$credential.UserName;$start.Environment['DENTAL_DB_PASSWORD']=$credential.GetNetworkCredential().Password
    $start.Environment['SPRING_PROFILES_ACTIVE']='test';$start.Environment['DENTAL_DEV_AUTH_ENABLED']='false';$start.Environment['DENTAL_SERVER_ADDRESS']='127.0.0.1';$start.Environment['DENTAL_LOG_DIR']=Join-Path $script:DentalRoot '.cache/performance-logs'
    return $start
}
$prepStart=New-TestProcess $java @('-Xms128m','-Xmx384m','-jar',$jar,'load-sessions')
$prep=[Diagnostics.Process]::Start($prepStart);$prepOutput=$prep.StandardOutput.ReadToEndAsync();$prepError=$prep.StandardError.ReadToEndAsync()
if(-not $prep.WaitForExit(60000)){$prep.Kill($true);throw '负载夹具准备超时。'}
$lines=$prepOutput.GetAwaiter().GetResult();$null=$prepError.GetAwaiter().GetResult();if($prep.ExitCode -ne 0){throw '负载夹具准备失败；未打印包含会话的进程输出。'}
$sessionLine=($lines -split '\r?\n' | Where-Object {$_.StartsWith('DENTAL_LOAD_SESSIONS=')})
if(@($sessionLine).Count -ne 1){throw '未收到受控测试会话。'}
$sessions=$sessionLine.Substring('DENTAL_LOAD_SESSIONS='.Length)|ConvertFrom-Json
$prep.Dispose();$prepStart.Environment.Remove('DENTAL_DB_PASSWORD')|Out-Null;$lines=$null;$sessionLine=$null
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0);$listener.Start();$port=$listener.LocalEndpoint.Port;$listener.Stop()
$apiStart=New-TestProcess $java @('-Xms128m','-Xmx384m','-jar',$jar,"--server.port=$port")
$api=[Diagnostics.Process]::Start($apiStart);$apiOutput=$api.StandardOutput.ReadToEndAsync();$apiError=$api.StandardError.ReadToEndAsync()
$base="http://127.0.0.1:$port/api/v1";$node=$null;$samples=[Collections.Generic.List[object]]::new()
try{
    $ready=$false;for($i=0;$i -lt 50;$i++){if($api.HasExited){throw '测试后端启动失败。'};try{if((Invoke-RestMethod "$base/health" -TimeoutSec 2).status -eq 'UP'){$ready=$true;break}}catch{};Start-Sleep -Milliseconds 400};if(-not $ready){throw '测试后端健康检查超时。'}
    $memoryBefore=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
    $nodeStart=[Diagnostics.ProcessStartInfo]::new('node');$nodeStart.UseShellExecute=$false;$nodeStart.CreateNoWindow=$true;$nodeStart.RedirectStandardInput=$true;$nodeStart.RedirectStandardOutput=$true;$nodeStart.RedirectStandardError=$true;$nodeStart.ArgumentList.Add((Join-Path $PSScriptRoot 'performance-client.js'))
    $node=[Diagnostics.Process]::Start($nodeStart);$nodeOutput=$node.StandardOutput.ReadToEndAsync();$nodeError=$node.StandardError.ReadToEndAsync();$node.StandardInput.WriteLine((@{base=$base;sessions=$sessions}|ConvertTo-Json -Depth 6 -Compress));$node.StandardInput.Close();$sessions=$null
    $timer=[Diagnostics.Stopwatch]::StartNew()
    do{
        $api.Refresh();$pg=@(Get-Process -Name postgres -ErrorAction SilentlyContinue);$iis=@(Get-Process -Name w3wp -ErrorAction SilentlyContinue)
        $samples.Add([pscustomobject]@{seconds=$timer.Elapsed.TotalSeconds;jvmBytes=$api.WorkingSet64;jvmPeakBytes=$api.PeakWorkingSet64;postgresBytes=($pg|Measure-Object WorkingSet64 -Sum).Sum;iisBytes=($iis|Measure-Object WorkingSet64 -Sum).Sum})
        if($timer.Elapsed.TotalSeconds -gt 90){$node.Kill($true);throw '负载超过90秒，已停止自有进程。'}
    }while(-not $node.WaitForExit(200))
    $result=$nodeOutput.GetAwaiter().GetResult()|ConvertFrom-Json;$null=$nodeError.GetAwaiter().GetResult()
    $os=Get-CimInstance Win32_OperatingSystem;$cpu=Get-CimInstance Win32_ComputerSystem
    $result|Add-Member -NotePropertyName resourceSamples -NotePropertyValue @($samples)
    $memoryAfter=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory
    $result|Add-Member -NotePropertyName memoryCounters -NotePropertyValue @{before=@{availableMB=$memoryBefore.AvailableMBytes;pagesPerSec=$memoryBefore.PagesPersec};after=@{availableMB=$memoryAfter.AvailableMBytes;pagesPerSec=$memoryAfter.PagesPersec};note='System paging sampled before/after this short run; sustained cloud paging remains unverified.'}
    $result|Add-Member -NotePropertyName machine -NotePropertyValue @{os=$os.Caption;logicalProcessors=$cpu.NumberOfLogicalProcessors;physicalMemoryBytes=$cpu.TotalPhysicalMemory;iis='No IIS in this local run';memoryNote='PostgreSQL process working sets can include shared pages; not unique committed RAM.'}
    $result|ConvertTo-Json -Depth 8|Set-Content -LiteralPath (Join-Path $script:DentalRoot '.cache/performance-local.json') -Encoding utf8
    Write-Host "本机20用户：$($result.logicalOperations)次页面操作，$($result.httpRequests)次HTTP，API p95=$([math]::Round($result.apiP95Ms,2))ms，页面JS p95=$([math]::Round($result.pageHandlerP95Ms,2))ms；手机渲染和2GB云机未验证。"
    if($node.ExitCode -ne 0){throw '本机负载失败或超出指标，请查看 .cache/performance-local.json。'}
}finally{
    if($node){if(-not $node.HasExited){$node.Kill($true)};$node.Dispose()}
    if(-not $api.HasExited){$api.Kill($true);$api.WaitForExit()};$null=$apiOutput.GetAwaiter().GetResult();$null=$apiError.GetAwaiter().GetResult();$api.Dispose();$apiStart.Environment.Remove('DENTAL_DB_PASSWORD')|Out-Null;$credential=$null;$sessions=$null
}
