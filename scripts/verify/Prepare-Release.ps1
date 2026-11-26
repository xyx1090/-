[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$WinSwPath,
    [ValidatePattern('^[A-Za-z]$')][string]$DriveLetter = 'D'
)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$jar=Join-Path $root 'backend/target/dental-api.jar'
if(-not (Test-Path -LiteralPath $jar) -or -not (Test-Path -LiteralPath $WinSwPath)){throw '请先构建JAR并准备WinSW 2.12.0 x64。'}
if((Get-Item -LiteralPath $WinSwPath).VersionInfo.ProductVersion -notmatch '^2\.12\.0(?:\+|$)'){throw 'WinSW文件版本必须为固定2.12.0。'}
$installRoot = '{0}:\Dental' -f $DriveLetter.ToUpperInvariant()
$releasePrefix = if ($DriveLetter -ieq 'D') { 'dental-stage-' } else { "dental-stage-$($DriveLetter.ToLowerInvariant())-" }
$version=$releasePrefix+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
$release=Join-Path $root ".cache/releases/$version"
$null=New-Item -ItemType Directory -Path (Join-Path $release 'app'),(Join-Path $release 'private') -Force
Copy-Item -LiteralPath $jar -Destination (Join-Path $release 'app/dental-api.jar')
Copy-Item -LiteralPath $WinSwPath -Destination (Join-Path $release 'app/dental-api.exe')
Copy-Item -LiteralPath (Join-Path $root 'deploy/windows/service/dental-api.xml') -Destination (Join-Path $release 'app/dental-api.xml')
Copy-Item -LiteralPath (Join-Path $root 'deploy') -Destination $release -Recurse
$miniSource = Join-Path $root 'patient-miniprogram'
$miniRelease = Join-Path $release 'patient-miniprogram'
$null = New-Item -ItemType Directory -Path $miniRelease
foreach ($name in @('app.js','app.json','app.wxss','project.config.json','sitemap.json','assets','pages','shared')) {
    Copy-Item -LiteralPath (Join-Path $miniSource $name) -Destination $miniRelease -Recurse
}
Copy-Item -LiteralPath (Join-Path $root 'deploy/windows/service/application-stage.example.yml') -Destination (Join-Path $release 'private/application-stage.example.yml')
Copy-Item -LiteralPath (Join-Path $root 'docs/validation/deployment.md') -Destination (Join-Path $release 'DEPLOYMENT.md')
Copy-Item -LiteralPath (Join-Path $root 'docs/cloud-web-deployment.md') -Destination (Join-Path $release 'WEBSITE.md')
Copy-Item -LiteralPath (Join-Path $root 'docs/web-guide.md') -Destination (Join-Path $release 'web-guide.md')
Copy-Item -LiteralPath (Join-Path $root 'docs/patient-guide.md') -Destination (Join-Path $release 'patient-guide.md')
# Render both Windows paths and the slash-delimited Spring configuration path.
# Windows PowerShell 5.1 needs a BOM to read Chinese script text as UTF-8.
Get-ChildItem -LiteralPath $release -Recurse -File | Where-Object { $_.Extension -in @('.ps1','.xml','.md') } | ForEach-Object {
    $content = [IO.File]::ReadAllText($_.FullName)
    $content = $content.Replace('D:\Dental', $installRoot).Replace('D:/Dental', $installRoot.Replace('\','/'))
    [IO.File]::WriteAllText($_.FullName, $content, [Text.UTF8Encoding]::new($_.Extension -eq '.ps1'))
}
$entries=@(Get-ChildItem -LiteralPath $release -File -Recurse|ForEach-Object {@{file=$_.FullName.Substring($release.Length+1).Replace('\','/');bytes=$_.Length;sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()}})
@{release=$version;installRoot=$installRoot;createdAt=[DateTime]::UtcNow.ToString('o');jarSha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant();winswSource='https://github.com/winsw/winsw/releases/tag/v2.12.0';files=$entries}|ConvertTo-Json -Depth 6|Set-Content -LiteralPath (Join-Path $release 'release-manifest.json') -Encoding UTF8
$archive="$release.zip"
Compress-Archive -Path (Join-Path $release '*') -DestinationPath $archive
Write-Host "部署包已生成：$archive；SHA256=$((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash)"
