[CmdletBinding()]
param([string]$UserName = 'postgres')
$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw '此凭据文件使用 Windows 用户加密，请在 PowerShell 7 的 Windows 环境执行。' }
$dentalRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$dentalPrivate = Join-Path $dentalRoot '.private'
New-Item -ItemType Directory -Path $dentalPrivate -Force | Out-Null
$dentalPassword = Read-Host '输入本机 PostgreSQL 管理员密码（输入不会显示）' -AsSecureString
if ($dentalPassword.Length -eq 0) { throw '密码不能为空。' }
$dentalCredential = [PSCredential]::new($UserName, $dentalPassword)
$dentalCredential | Export-Clixml -LiteralPath (Join-Path $dentalPrivate 'postgres-admin.xml')
Write-Host '凭据已使用当前 Windows 用户加密保存。可以回复“已完成”。'
