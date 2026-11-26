[CmdletBinding()]
param([switch]$Integration,[ValidatePattern('^[A-Za-z0-9_*,]+$')][string]$IntegrationTests='*IT')
$ErrorActionPreference = 'Stop'
$dentalRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$env:MAVEN_USER_HOME = Join-Path $dentalRoot '.cache/maven-home'
$dentalCache = Join-Path $dentalRoot '.cache'
New-Item -ItemType Directory -Path $dentalCache -Force | Out-Null
$dentalArgs = @('-B','-ntp','-f',(Join-Path $dentalRoot 'backend/pom.xml'), ('-Dmaven.repo.local=' + (Join-Path $dentalRoot '.cache/m2')), '-Dhttps.protocols=TLSv1.2','verify')
if ($Integration) { $dentalArgs += @('-Pnative-integration',('-Dit.test='+$IntegrationTests)) }
for ($dentalAttempt = 1; $dentalAttempt -le 5; $dentalAttempt++) {
    $dentalLog = Join-Path $dentalCache ('build-attempt-' + $dentalAttempt + '.log')
    & (Join-Path $dentalRoot 'backend/mvnw.cmd') @dentalArgs 2>&1 | Tee-Object -FilePath $dentalLog
    $dentalExit = $LASTEXITCODE
    if ($dentalExit -eq 0) { exit 0 }
    $dentalOutput = Get-Content -LiteralPath $dentalLog -Raw
    if ($dentalOutput -notmatch 'terminated the handshake|Could not transfer artifact|Connection reset|Read timed out') { exit $dentalExit }
    if ($dentalAttempt -lt 5) { Write-Host '依赖下载连接中断，保留缓存后重试。'; Start-Sleep -Seconds 2 }
}
exit $dentalExit
