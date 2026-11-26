[CmdletBinding()]
param([Parameter(Mandatory)][guid]$UserId,[Parameter(Mandatory)][guid]$ConfirmedUserId,[ValidateSet('Dev','Test','Stage','Prod')][string]$Environment='Dev')
if($UserId -ne $ConfirmedUserId){throw '两次核对的用户编号不一致。'}
& (Join-Path $PSScriptRoot 'Invoke-ApplicationCommand.ps1') -Environment $Environment -CommandArguments @('bootstrap-admin',$UserId.ToString(),$ConfirmedUserId.ToString())
