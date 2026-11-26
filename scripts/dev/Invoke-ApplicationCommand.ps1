[CmdletBinding()]
param([ValidateSet('Dev','Test','Stage','Prod')][string]$Environment='Dev',[Parameter(Mandatory)][string[]]$CommandArguments)
. (Join-Path $PSScriptRoot 'Database-Common.ps1')
if($CommandArguments[0] -notin @('bootstrap-admin','seed-demo')) { throw '不支持的管理命令。' }
$suffix=$Environment.ToLowerInvariant()
$credential=Get-DentalCredential "dental_${suffix}_app"
$names=@('DENTAL_DB_URL','DENTAL_DB_USER','DENTAL_DB_PASSWORD','SPRING_PROFILES_ACTIVE','DENTAL_SERVER_ADDRESS','DENTAL_DEV_AUTH_ENABLED','DENTAL_LOG_DIR')
$prior=@{}
foreach($name in $names){$prior[$name]=[Environment]::GetEnvironmentVariable($name)}
try {
    $env:DENTAL_DB_URL="jdbc:postgresql://127.0.0.1:5432/dental_${suffix}?currentSchema=dental"
    $env:DENTAL_DB_USER=$credential.UserName
    $env:DENTAL_DB_PASSWORD=$credential.GetNetworkCredential().Password
    $env:SPRING_PROFILES_ACTIVE=$suffix
    $env:DENTAL_SERVER_ADDRESS='127.0.0.1'
    $env:DENTAL_DEV_AUTH_ENABLED='false'
    $env:DENTAL_LOG_DIR=Join-Path $script:DentalRoot '.cache/command-logs'
    & java -Xms128m -Xmx384m -jar (Join-Path $script:DentalRoot 'backend/target/dental-api.jar') @CommandArguments
    if($LASTEXITCODE -ne 0){throw '管理命令执行失败。'}
} finally {
    foreach($name in $names){[Environment]::SetEnvironmentVariable($name,$prior[$name])}
    $credential=$null
}
