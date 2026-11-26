[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z0-9_-]{1,80}$')][string]$Identity='patient-1',
    [ValidatePattern('^http://127\.0\.0\.1:[0-9]{1,5}/api/v1$')][string]$BaseUri='http://127.0.0.1:8080/api/v1'
)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$response=Invoke-RestMethod -Uri "$BaseUri/dev/session" -Method Post -ContentType 'application/json' -Body (@{identity=$Identity}|ConvertTo-Json -Compress)
$credential=[PSCredential]::new($response.me.userId,(ConvertTo-SecureString $response.accessToken -AsPlainText -Force))
$credential|Export-Clixml -LiteralPath (Join-Path $root ".private/demo-$Identity.xml")
$expires=([DateTimeOffset]$response.expiresAt).ToOffset([TimeSpan]::FromHours(8)).ToString('yyyy-MM-dd HH:mm:ss zzz')
Write-Host "演示会话已加密保存；用户编号：$($response.me.userId)，到期时间：$expires。"
$response=$null
$credential=$null
