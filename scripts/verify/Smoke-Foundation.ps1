[CmdletBinding()]
param([switch]$Catalog)
. (Join-Path $PSScriptRoot '../dev/Database-Common.ps1')
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$listener.Start()
$port=$listener.LocalEndpoint.Port
$listener.Stop()
$psi=[Diagnostics.ProcessStartInfo]::new('java')
$psi.UseShellExecute=$false
$psi.CreateNoWindow=$true
$psi.RedirectStandardOutput=$true
$psi.RedirectStandardError=$true
foreach($arg in @('-Xms128m','-Xmx384m','-jar',(Join-Path $script:DentalRoot 'backend/target/dental-api.jar'),"--server.port=$port")) { $psi.ArgumentList.Add($arg) }
$credential=Get-DentalCredential 'dental_dev_app'
$psi.Environment['DENTAL_DB_URL']='jdbc:postgresql://127.0.0.1:5432/dental_dev?currentSchema=dental'
$psi.Environment['DENTAL_DB_USER']=$credential.UserName
$psi.Environment['DENTAL_DB_PASSWORD']=$credential.GetNetworkCredential().Password
$psi.Environment['DENTAL_DEV_AUTH_ENABLED']='true'
$psi.Environment['SPRING_PROFILES_ACTIVE']='dev'
$psi.Environment['DENTAL_SERVER_ADDRESS']='127.0.0.1'
$psi.Environment['DENTAL_LOG_DIR']=Join-Path $script:DentalRoot '.cache/smoke-logs'
$process=[Diagnostics.Process]::Start($psi)
$output=$process.StandardOutput.ReadToEndAsync()
$errors=$process.StandardError.ReadToEndAsync()
$base="http://127.0.0.1:$port/api/v1"
try {
    $ready=$false
    for($attempt=0;$attempt -lt 45;$attempt++) {
        if($process.HasExited) { throw '打包后端未能启动，请查看 .cache/smoke-logs。' }
        try {
            $health=Invoke-RestMethod -Uri "$base/health" -TimeoutSec 2
            if($health.status -eq 'UP') { $ready=$true;break }
        } catch { }
        Start-Sleep -Milliseconds 500
    }
    if(-not $ready) { throw '健康检查超时。' }
    if ($Catalog) {
        & node (Join-Path $PSScriptRoot 'catalog-ui-smoke.js') $base
        if ($LASTEXITCODE -ne 0) { throw '管理页面与真实接口联调失败。' }
    }
    & (Join-Path $PSScriptRoot '../dev/New-DemoSession.ps1') -Identity 'foundation-script-smoke' -BaseUri $base
    $scriptCredential=Get-DentalCredential 'demo-foundation-script-smoke'
    $scriptHeaders=@{Authorization="Bearer $($scriptCredential.GetNetworkCredential().Password)"}
    $scriptMe=Invoke-RestMethod -Uri "$base/me" -Headers $scriptHeaders
    if($scriptMe.userId -ne $scriptCredential.UserName) { throw '演示会话脚本结果验证失败。' }
    $null=Invoke-RestMethod -Uri "$base/auth/session" -Method Delete -Headers $scriptHeaders
    $session=Invoke-RestMethod -Uri "$base/dev/session" -Method Post -ContentType 'application/json' -Body '{"identity":"foundation-smoke"}'
    $headers=@{Authorization="Bearer $($session.accessToken)"}
    $me=Invoke-RestMethod -Uri "$base/me" -Headers $headers
    if($me.userId -ne $session.me.userId -or $me.grants.Count -ne 0) { throw '演示身份与授权不匹配。' }
    $sessionCredential=[PSCredential]::new($me.userId,(ConvertTo-SecureString $session.accessToken -AsPlainText -Force))
    $sessionPath=Join-Path $script:DentalRoot '.private/demo-foundation-smoke.xml'
    $sessionCredential|Export-Clixml -LiteralPath $sessionPath
    $restored=Import-Clixml -LiteralPath $sessionPath
    if($restored.GetNetworkCredential().Password -ne $session.accessToken) { throw '演示会话加密保存验证失败。' }
    $null=Invoke-RestMethod -Uri "$base/auth/session" -Method Delete -Headers $headers
    $revoked=Invoke-WebRequest -Uri "$base/me" -Headers $headers -SkipHttpErrorCheck
    if([int]$revoked.StatusCode -ne 401) { throw '退出后会话未撤销。' }
    Write-Host '打包程序检查通过：数据库健康、演示登录、读取本人身份、加密保存会话、退出撤销。'
} finally {
    $headers=$null
    $scriptHeaders=$null
    $scriptCredential=$null
    $session=$null
    $credential=$null
    $sessionCredential=$null
    $restored=$null
    $psi.Environment.Remove('DENTAL_DB_PASSWORD')|Out-Null
    if(-not $process.HasExited) { $process.Kill($true);$process.WaitForExit() }
    $null=$output.GetAwaiter().GetResult()
    $null=$errors.GetAwaiter().GetResult()
    $process.Dispose()
}
