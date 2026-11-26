$ErrorActionPreference = 'Stop'
$script:DentalRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$script:DentalPsql = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'

function Get-DentalCredential([string]$Name) {
    $path = Join-Path $script:DentalRoot ".private/$Name.xml"
    if (-not (Test-Path -LiteralPath $path)) { throw "缺少本机加密凭据：$Name，请先初始化。" }
    Import-Clixml -LiteralPath $path
}

function Invoke-DentalSql {
    param([PSCredential]$Credential, [string]$Database, [string]$Sql)
    $psi = [Diagnostics.ProcessStartInfo]::new($script:DentalPsql)
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
    $psi.StandardOutputEncoding = [Text.UTF8Encoding]::new($false)
    foreach ($arg in @('-X', '-w', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1', '-v', 'VERBOSITY=sqlstate', '-h', '127.0.0.1', '-p', '5432', '-U', $Credential.UserName, '-d', $Database)) { $psi.ArgumentList.Add($arg) }
    $psi.Environment['PGPASSWORD'] = $Credential.GetNetworkCredential().Password
    $psi.Environment['PGCLIENTENCODING'] = 'UTF8'
    $psi.Environment['PGCONNECT_TIMEOUT'] = '5'
    $process = [Diagnostics.Process]::Start($psi)
    $output = $process.StandardOutput.ReadToEndAsync()
    $errors = $process.StandardError.ReadToEndAsync()
    $process.StandardInput.WriteLine($Sql)
    $process.StandardInput.Close()
    if (-not $process.WaitForExit(30000)) { $process.Kill(); throw '数据库命令超时。' }
    $exitCode = $process.ExitCode
    $result = $output.GetAwaiter().GetResult().Trim()
    $null = $errors.GetAwaiter().GetResult()
    $psi.Environment.Remove('PGPASSWORD') | Out-Null
    $process.Dispose()
    if ($exitCode -ne 0) { throw "数据库命令失败（退出码 $exitCode）；为避免泄露凭据，未输出 SQL 正文。" }
    return $result
}

function Assert-DentalTestTarget([string]$Url) {
    if ($Url -notmatch '^jdbc:postgresql://(127\.0\.0\.1|localhost):5432/dental_test(\?currentSchema=dental)?$') {
        throw '测试操作只允许本机 5432 的 dental_test 数据库。'
    }
}
