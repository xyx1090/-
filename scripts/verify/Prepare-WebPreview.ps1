[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$jar=Join-Path $root 'backend/target/dental-api.jar'
$release='dental-web-preview-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
$output=Join-Path $root ".cache/releases/$release"
$site=Join-Path $output 'site'
$null=New-Item -ItemType Directory -Path (Join-Path $site 'web')
$entries=@('index.html','web/tooth.svg','web/dental.css','web/portal.css','web/portal.js','web/portal-ui.js','web/portal-model.js','web/clinical-chart.js','web/tooth-surface.js','web/clinical-ui.js','web/care-model.js','web/care-ui.js','web/supply-model.js','web/supply-ui.js','web/ui.js','web/management.html','web/app.js','web/business.js','web/dashboard.js','web/clinic.css','web/clinic-site.js','web/clinic-hero.jpg','web/web-session.js','web/demo-accounts.js')
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=[IO.Compression.ZipFile]::OpenRead($jar)
try {
    foreach($file in $entries){
        $entry=$archive.GetEntry("BOOT-INF/classes/static/$file")
        if(-not $entry){throw "Missing website asset in built jar: $file"}
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $site $file))
    }
} finally {$archive.Dispose()}
Copy-Item -LiteralPath (Join-Path $root 'deploy/windows/iis/preview.web.config') -Destination (Join-Path $site 'web.config')
Copy-Item -LiteralPath (Join-Path $root 'docs/cloud-web-deployment.md') -Destination (Join-Path $output 'WEBSITE.md')
Copy-Item -LiteralPath (Join-Path $root 'docs/web-guide.md') -Destination (Join-Path $output 'DEMO.md')
$zip="$output.zip"
Compress-Archive -Path (Join-Path $output '*') -DestinationPath $zip
Write-Host "$zip"
Write-Host "SHA256: $((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash)"
