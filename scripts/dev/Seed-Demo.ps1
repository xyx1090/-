[CmdletBinding()]
param([ValidateSet('Dev','Test')][string]$Environment='Dev',[ValidateSet('US1','Full','Booking','Teaching')][string]$Story='US1')
& (Join-Path $PSScriptRoot 'Invoke-ApplicationCommand.ps1') -Environment $Environment -CommandArguments @('seed-demo',$Story)
