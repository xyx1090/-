[CmdletBinding()]
param([switch]$Demo)
. (Join-Path $PSScriptRoot 'Database-Common.ps1')
$jar = Join-Path $script:DentalRoot 'backend/target/dental-api.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) { throw '缺少后端 JAR，请先构建应用。' }

$address = 'http://127.0.0.1:8080'
$portCheck = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 8080)
$portCheck.ExclusiveAddressUse = $true
$occupied = $false
try {
    $portCheck.Start()
} catch [Net.Sockets.SocketException] {
    if ($_.Exception.SocketErrorCode -ne [Net.Sockets.SocketError]::AddressAlreadyInUse) { throw }
    $occupied = $true
} finally {
    $portCheck.Stop()
}
if ($occupied) {
    $sameDemo = $false
    try {
        $health = Invoke-RestMethod "$address/api/v1/health" -NoProxy -TimeoutSec 2
        if ($health.status -eq 'UP') {
            $archive = [IO.Compression.ZipFile]::OpenRead($jar)
            try {
                $sameDemo = $true
                foreach ($resource in @('index.html', 'web/clinic-site.js', 'web/staff-login.html', 'web/staff-login.js', 'web/staff-login.css', 'web/app.js', 'web/dashboard.js', 'web/clinical-plan-ui.js', 'web/schedule-ui.js', 'web/schedule-management-ui.js', 'web/schedule.css')) {
                    $entry = $archive.GetEntry("BOOT-INF/classes/static/$resource")
                    if (!$entry) { $sameDemo = $false; break }
                    $stream = $entry.Open()
                    try { $expected = (Get-FileHash -InputStream $stream).Hash }
                    finally { $stream.Dispose() }
                    $served = (Invoke-WebRequest "$address/$resource" -NoProxy -TimeoutSec 2).RawContentStream
                    $served.Position = 0
                    if ((Get-FileHash -InputStream $served).Hash -ne $expected) { $sameDemo = $false; break }
                }
            } finally {
                $archive.Dispose()
            }
        }
    } catch {
        $sameDemo = $false
    }
    if ($sameDemo) {
        Write-Host "本地演示已在运行，打开 $address/ 即可继续。"
        return
    }
    $owners = @(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue |
        Select-Object -ExpandProperty OwningProcess -Unique)
    $pidHint = if ($owners.Count) { '（PID ' + ($owners -join '、') + '）' } else { '' }
    throw "本机 8080 端口已被其他程序或旧版演示占用$pidHint。请关闭对应程序或旧演示窗口，再重新启动。"
}

if ($Demo) { & (Join-Path $PSScriptRoot 'Seed-Demo.ps1') -Story Teaching }
$names=@('DENTAL_DB_URL','DENTAL_DB_USER','DENTAL_DB_PASSWORD','DENTAL_DEV_AUTH_ENABLED','SPRING_PROFILES_ACTIVE','DENTAL_SERVER_ADDRESS','DENTAL_LOG_DIR','DENTAL_WECHAT_APP_ID','DENTAL_WECHAT_APP_SECRET')
$prior=@{}
foreach($name in $names) { $prior[$name]=[Environment]::GetEnvironmentVariable($name) }
try {
    $credential=Get-DentalCredential 'dental_dev_app'
    $env:DENTAL_DB_URL='jdbc:postgresql://127.0.0.1:5432/dental_dev?currentSchema=dental'
    $env:DENTAL_DB_USER=$credential.UserName
    $env:DENTAL_DB_PASSWORD=$credential.GetNetworkCredential().Password
    $env:DENTAL_DEV_AUTH_ENABLED='false'
    $env:SPRING_PROFILES_ACTIVE='dev'
    $env:DENTAL_SERVER_ADDRESS='127.0.0.1'
    $env:DENTAL_LOG_DIR=Join-Path $script:DentalRoot '.cache/logs'
    $targetPath=Join-Path $script:DentalRoot '.private/cloud-target.json'
    if(Test-Path -LiteralPath $targetPath){$target=Get-Content -LiteralPath $targetPath -Raw|ConvertFrom-Json;$env:DENTAL_WECHAT_APP_ID=$target.wechatAppId}
    if(Test-Path -LiteralPath (Join-Path $script:DentalRoot '.private/wechat.xml')){
        $wechatCredential=Get-DentalCredential 'wechat'
        if($env:DENTAL_WECHAT_APP_ID -and $wechatCredential.UserName -ne $env:DENTAL_WECHAT_APP_ID){throw '微信凭据 AppID 与当前小程序目标不一致，请重新保存匹配的凭据。'}
        $env:DENTAL_WECHAT_APP_ID=$wechatCredential.UserName
        $env:DENTAL_WECHAT_APP_SECRET=$wechatCredential.GetNetworkCredential().Password
    }
    & java -Xms128m -Xmx384m -jar $jar
    if($LASTEXITCODE -ne 0) { throw '后端启动或运行失败。' }
} finally {
    foreach($name in $names) { [Environment]::SetEnvironmentVariable($name,$prior[$name]) }
    $wechatCredential=$null;$credential=$null
}
