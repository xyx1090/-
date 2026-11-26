[CmdletBinding()]
param(
    [string]$InstallRoot,
    [guid]$AdminUserId = [guid]::Empty,
    [string]$Site = 'https://myxueyuxiang.cn',
    [securestring]$DemoStaffPassword,
    [securestring]$DemoPatientPassword
)
$ErrorActionPreference = 'Stop'
$release = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$manifest = Get-Content -LiteralPath (Join-Path $release 'release-manifest.json') -Raw | ConvertFrom-Json
$incomingJar = Join-Path $release 'app/dental-api.jar'
if ((Get-FileHash -LiteralPath $incomingJar -Algorithm SHA256).Hash -ne $manifest.jarSha256) {
    throw '新 JAR 的 SHA256 与发布清单不一致。'
}

$service = Get-CimInstance Win32_Service -Filter "Name='DentalApi'"
if (!$service) { throw '服务器还未安装 DentalApi，请先按 DEPLOYMENT.md 完成首次安装。' }
if (!$InstallRoot) {
    if ($service.PathName -notmatch '^"?([^"]+[\\/]app[\\/]dental-api\.exe)(?:"|\s|$)') {
        throw '无法从 DentalApi 服务识别安装路径，请传入 -InstallRoot。'
    }
    $InstallRoot = Split-Path -Parent (Split-Path -Parent $Matches[1])
}
$installedJar = Join-Path $InstallRoot 'app/dental-api.jar'
$java = Join-Path $InstallRoot 'jdk-21/bin/java.exe'
$private = Join-Path $InstallRoot 'private'
$configFile = Join-Path $private 'application-stage.yml'
if ($incomingJar -eq [IO.Path]::GetFullPath($installedJar)) { throw '请将更新包解压到独立目录。' }
foreach ($path in @($installedJar, $java, $configFile)) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "缺少部署文件 $path" }
}

. (Join-Path $PSScriptRoot '../backup/Backup-Common.ps1')
if ($AdminUserId -eq [guid]::Empty) {
    $credential = Get-BackupCredential $private 'dental_stage_app'
    $admins = @((Invoke-BackupSql 'C:\Program Files\PostgreSQL\18\bin' $credential 'dental_stage' @"
SELECT g.user_id FROM dental.role_grant g
JOIN dental.app_user u ON u.id=g.user_id
WHERE g.role='CHAIN_ADMIN' AND g.revoked_at IS NULL AND u.enabled ORDER BY g.granted_at;
"@) -split '\r?\n' | Where-Object { $_ })
    if (@($admins).Count -ne 1) { throw '请指定一位在用的连锁管理员用户编号 -AdminUserId。首次初始化可参见 DEPLOYMENT.md。' }
    $AdminUserId = [guid]$admins[0]
}
if ($null -eq $DemoStaffPassword) {
    $DemoStaffPassword = Read-Host '设置云端虚构员工账号初始密码（至少16位，隐藏输入）' -AsSecureString
}
if ($null -eq $DemoPatientPassword) {
    $DemoPatientPassword = Read-Host '设置云端虚构患者账号初始密码（与员工密码不同，隐藏输入）' -AsSecureString
}
$staffPasswordText = [PSCredential]::new('staff', $DemoStaffPassword).GetNetworkCredential().Password
$patientPasswordText = [PSCredential]::new('patient', $DemoPatientPassword).GetNetworkCredential().Password
foreach ($password in @($staffPasswordText, $patientPasswordText)) {
    if ([string]::IsNullOrWhiteSpace($password) -or $password.Length -lt 16 -or $password.Length -gt 128 -or $password.IndexOf([char]0) -ge 0) {
        throw '演示密码须包含 16 至 128 个有效字符。'
    }
    if ([string]::Equals($password, 'DentalBooking123!', [StringComparison]::Ordinal)) {
        throw '云端演示账号不能使用本机默认演示密码。'
    }
}
$password = $null
if ([string]::Equals($staffPasswordText, $patientPasswordText, [StringComparison]::Ordinal)) {
    throw '云端员工和患者演示密码必须不同。'
}

$processInfo = New-Object Diagnostics.ProcessStartInfo
$processInfo.FileName = $java
$processInfo.Arguments = "-Xms64m -Xmx256m -jar `"$incomingJar`" seed-stage-demo $AdminUserId"
$processInfo.UseShellExecute = $false
$processInfo.EnvironmentVariables['SPRING_PROFILES_ACTIVE'] = 'stage'
$processInfo.EnvironmentVariables['SPRING_CONFIG_ADDITIONAL_LOCATION'] = ([Uri]$configFile).AbsoluteUri
$processInfo.EnvironmentVariables['DENTAL_DEV_AUTH_ENABLED'] = 'false'
$processInfo.EnvironmentVariables['DENTAL_LOG_DIR'] = Join-Path $InstallRoot 'logs/application'
$processInfo.EnvironmentVariables['DENTAL_SEED_STAFF_PASSWORD'] = $staffPasswordText
$processInfo.EnvironmentVariables['DENTAL_SEED_PATIENT_PASSWORD'] = $patientPasswordText
$staffPasswordText = $null
$patientPasswordText = $null
try {
    $backup = Join-Path $InstallRoot ('backups/before-patient-mini-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    $null = New-Item -ItemType Directory -Path $backup
    & (Join-Path $PSScriptRoot '../backup/Backup-Database.ps1') -Environment Stage -CredentialDirectory $private -OutputDirectory (Join-Path $backup 'db')
    Copy-Item -LiteralPath $installedJar -Destination (Join-Path $backup 'dental-api.jar')

    # Apply the release migrations before initializing data with the new application.
    & (Join-Path $PSScriptRoot '../postgres/Migrate-Stage.ps1') -InstallRoot $InstallRoot -ReleaseJar $incomingJar
    $seed = [Diagnostics.Process]::Start($processInfo)
    $seed.WaitForExit()
    if ($seed.ExitCode -ne 0) { throw '示例初始化失败，现用 JAR 尚未替换。' }
} finally {
    $processInfo.EnvironmentVariables.Remove('DENTAL_SEED_STAFF_PASSWORD')
    $processInfo.EnvironmentVariables.Remove('DENTAL_SEED_PATIENT_PASSWORD')
}

Stop-Service -Name DentalApi
(Get-Service -Name DentalApi).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
Copy-Item -LiteralPath $incomingJar -Destination $installedJar -Force
if ((Get-FileHash -LiteralPath $installedJar -Algorithm SHA256).Hash -ne $manifest.jarSha256) { throw '安装后 JAR 校验失败。' }
Start-Service -Name DentalApi
$deadline = (Get-Date).AddSeconds(70)
$localHealth = $null
do {
    try { $localHealth = Invoke-RestMethod 'http://127.0.0.1:8080/api/v1/health' -TimeoutSec 4 }
    catch { Start-Sleep -Seconds 2 }
} until ($localHealth.status -eq 'UP' -or (Get-Date) -ge $deadline)
if ($localHealth.status -ne 'UP') { throw "回环服务未通过健康检查。备份目录 $backup" }

$siteHealth = Invoke-RestMethod "$Site/api/v1/health" -TimeoutSec 15
$clinics = Invoke-RestMethod "$Site/api/v1/clinics?size=1" -TimeoutSec 15
if ($siteHealth.status -ne 'UP' -or $clinics.total -lt 2) { throw '公网健康或示例门店验证失败。' }
$demoStaff = @(Invoke-RestMethod "$Site/api/v1/auth/web/demo-accounts" -Headers @{'X-Dental-Web'='1'} -TimeoutSec 15 |
    ForEach-Object { $_ } | Where-Object { $_.username })
if (!$demoStaff.Count) { throw '公网员工登录页未读到可用的演示员工账号。' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($incomingJar)
try {
    $pages = @{'/'='index.html'; '/web/clinic-site.js'='web/clinic-site.js'; '/web/clinic.css'='web/clinic.css';
        '/web/patient-miniprogram-code.png'='web/patient-miniprogram-code.png'; '/web/staff-login.html'='web/staff-login.html';
        '/web/staff-login.js'='web/staff-login.js'; '/web/staff-login.css'='web/staff-login.css';
        '/web/doctor-ui.js'='web/doctor-ui.js'; '/web/clinical-plan-ui.js'='web/clinical-plan-ui.js'; '/web/doctor.css'='web/doctor.css';
        '/web/schedule-ui.js'='web/schedule-ui.js'; '/web/schedule-management-ui.js'='web/schedule-management-ui.js'; '/web/schedule.css'='web/schedule.css';
        '/web/app.js'='web/app.js'; '/web/dashboard.js'='web/dashboard.js'; '/web/web-session.js'='web/web-session.js';
        '/web/staff-requests-ui.js'='web/staff-requests-ui.js'; '/web/business.js'='web/business.js';
        '/web/booking-ui.js'='web/booking-ui.js'}
    foreach ($route in $pages.Keys) {
        $resource = $pages[$route]
        $served = Join-Path $backup ('public-' + [IO.Path]::GetFileName($resource))
        Invoke-WebRequest "$Site$route" -UseBasicParsing -Headers @{'Cache-Control'='no-cache'} -TimeoutSec 20 -OutFile $served
        $entry = $archive.GetEntry("BOOT-INF/classes/static/$resource")
        if (!$entry) { throw "发布 JAR 缺少资源 $resource" }
        $stream = $entry.Open()
        try { $expectedHash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
        finally { $stream.Dispose() }
        if ((Get-FileHash -LiteralPath $served -Algorithm SHA256).Hash -ne $expectedHash) {
            throw "公网资源 $route 与发布 JAR 不一致。"
        }
    }
} finally { $archive.Dispose() }
Write-Host "发布验证通过 $($manifest.release)；JAR SHA256 $($manifest.jarSha256)；可见门店 $($clinics.total)。"
Write-Host "备份目录 $backup"
