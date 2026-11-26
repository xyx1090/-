[CmdletBinding()]
param([ValidatePattern('^wx[0-9a-f]{16}$')][string]$AppId='wx9cb1aabadfea9642')
. (Join-Path $PSScriptRoot 'Database-Common.ps1')
$secret=Read-Host '在本机输入该小程序的服务端 AppSecret（不回显）' -MaskInput
try {
    if([string]::IsNullOrWhiteSpace($secret) -or $secret.Length -lt 16 -or $secret.Length -gt 256){throw 'AppSecret 长度不符合要求，未保存。'}
    $credential=[PSCredential]::new($AppId,(ConvertTo-SecureString $secret -AsPlainText -Force))
    $directory=Join-Path $script:DentalRoot '.private'
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
    $credential | Export-Clixml -LiteralPath (Join-Path $directory 'wechat.xml')
    Write-Host '微信服务端凭据已由 Windows 加密保存到本机；重启开发后端后读取。'
} finally {$secret=$null;$credential=$null}
