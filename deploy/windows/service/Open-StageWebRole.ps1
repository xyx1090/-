[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Admin','Doctor')][string]$Role,
    [string]$InstallRoot = 'D:\Dental'
)
$ErrorActionPreference = 'Stop'
. (Join-Path $InstallRoot 'deploy\windows\backup\Backup-Common.ps1')
$private = Join-Path $InstallRoot 'private'
$database = Get-BackupCredential $private 'dental_stage_app'
$pgBin = 'C:\Program Files\PostgreSQL\18\bin'
$site = 'https://myxueyuxiang.cn'
$api = "$site/api/v1"
$webHeaders = @{'X-Dental-Web'='1'}
$username = (Read-Host '输入准备开通的官网账号').Trim().ToLowerInvariant()
if ($username -notmatch '^[a-z0-9_.-]{4,32}$') { throw '账号格式不正确。' }

function Get-WebUserId {
    Invoke-BackupSql $pgBin $database 'dental_stage' "SELECT w.user_id FROM web_credential w JOIN app_user u ON u.id=w.user_id WHERE w.username='$username' AND u.enabled;"
}

$userId = Get-WebUserId
if (!$userId) {
    Write-Host "请让员工本人在 Dental Cloud 小程序使用账号方式注册专用账号 $username，并当面确认账号归属后继续。"
    $null = Read-Host '在小程序注册成功后，回到此窗口按回车'
    $userId = Get-WebUserId
    if (!$userId) { throw "找不到账号 $username，请核对官网注册的账号后重试。" }
}

Write-Host "请确认账号 $username（用户编号 $userId）属于待授权的员工。"
if ($Role -eq 'Admin') {
    Write-Host "已核对账号 $username 的用户编号：$userId"
    & (Join-Path $InstallRoot 'deploy\windows\service\Bootstrap-StageAdmin.ps1') -UserId $userId -InstallRoot $InstallRoot
    Write-Host '请退出官网并重新登录，检查是否进入管理员后台。'
    return
}

function Write-Catalog([string]$Path, [hashtable]$Data) {
    $request = @{
        Uri = "$api$Path"; Method = 'Post'; WebSession = $adminSession
        Headers = @{'X-Dental-Web'='1'; 'Idempotency-Key'=[guid]::NewGuid().ToString()}
        ContentType = 'application/json; charset=utf-8'; Body = ($Data | ConvertTo-Json -Compress)
    }
    Invoke-RestMethod @request
}

$admin = Get-Credential -Message '输入已经开通的连锁管理员官网账号和密码'
if (!$admin) { throw '需要现有连锁管理员授权。' }
$adminSession = $null
try {
    $loginRequest = @{
        Uri = "$api/auth/web/login"; Method = 'Post'; SessionVariable = 'adminSession'; Headers = $webHeaders
        ContentType = 'application/json; charset=utf-8'
        Body = (@{username=$admin.UserName;password=$admin.GetNetworkCredential().Password} | ConvertTo-Json -Compress)
    }
    try { $login = Invoke-RestMethod @loginRequest }
    finally { $loginRequest.Remove('Body'); $admin = $null }
    if (!($login.me.grants | Where-Object { $_.role -eq 'CHAIN_ADMIN' -and !$_.revokedAt })) {
        throw '该官网账号没有连锁管理员权限。'
    }

    $clinicPage = Invoke-RestMethod -Uri "$api/clinics?size=100" -Headers $webHeaders -WebSession $adminSession
    $clinics = @($clinicPage.items | Where-Object { $_ })
    if ($clinics.Count -eq 0) {
        Write-Host '还没有启用的门店。请填写真实资料创建第一家门店。'
        $clinic = Write-Catalog '/clinics' @{
            name=(Read-Host '门店名称'); address=(Read-Host '门店地址')
            contactPhone=(Read-Host '联系电话'); businessHoursText=(Read-Host '营业时间'); enabled=$true
        }
    } else {
        for ($i=0; $i -lt $clinics.Count; $i++) { Write-Host "$($i+1). $($clinics[$i].name)" }
        $index = 0
        if ((-not [int]::TryParse((Read-Host '输入医生所属门店的序号'),[ref]$index)) -or
            $index -lt 1 -or $index -gt $clinics.Count) { throw '门店序号无效。' }
        $clinic = $clinics[$index - 1]
    }

    $doctorEnabled = Invoke-BackupSql $pgBin $database 'dental_stage' "SELECT enabled FROM doctor WHERE user_id='$userId';"
    if ($doctorEnabled -eq 'f') { throw '该医生档案已停用，请先由管理员恢复。' }
    if (!$doctorEnabled) {
        $null = Write-Catalog '/doctors' @{
            userId=$userId; displayName=(Read-Host '医生姓名'); title=(Read-Host '医生职称'); enabled=$true
        }
    }

    $grantUri = "$api/role-grants?userId=$userId&clinicId=$($clinic.id)&size=100"
    $assignments = Invoke-RestMethod -Uri $grantUri -Headers $webHeaders -WebSession $adminSession
    if (!($assignments.items | Where-Object { $_.role -eq 'DOCTOR' -and !$_.revokedAt })) {
        $null = Write-Catalog '/role-grants' @{userId=$userId;clinicId=$clinic.id;role='DOCTOR'}
    }
    Write-Host "医生账号 $username 已关联门店 $($clinic.name)。请退出官网并重新登录。"
} finally {
    if ($adminSession) {
        try {
            $null = Invoke-RestMethod -Uri "$api/auth/web/session" -Method Delete -Headers $webHeaders -WebSession $adminSession
        } catch {
            Write-Warning '管理员临时会话退出请求未完成。'
        }
    }
}
