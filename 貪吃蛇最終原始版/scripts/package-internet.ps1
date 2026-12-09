param([string]$OutputRoot)
$ErrorActionPreference='Stop'
$snakeProject=Split-Path -Parent $PSScriptRoot
$snakeRepo=Split-Path -Parent $snakeProject
if(-not $OutputRoot){$OutputRoot=Join-Path $snakeProject 'build\deliveries'}
$snakeOutput=[IO.Path]::GetFullPath($OutputRoot)
$snakeName='Arena-Internet-20261209'
$snakeStaging=Join-Path $snakeOutput ([Guid]::NewGuid().ToString('N'))
$snakePackage=Join-Path $snakeStaging $snakeName
New-Item -ItemType Directory -Path $snakePackage -Force | Out-Null
foreach($snakeNameItem in @('README.md','.gitignore','.gitattributes')) {
    Copy-Item -LiteralPath (Join-Path $snakeRepo $snakeNameItem) -Destination $snakePackage
}
Copy-Item -LiteralPath (Join-Path $snakeRepo 'docs') -Destination (Join-Path $snakePackage 'docs') -Recurse
$snakeDestination=Join-Path $snakePackage '貪吃蛇最終原始版'
foreach($snakeFolder in @('arena','scripts','src\test\java\arena')) {
    $snakeTarget=Join-Path $snakeDestination $snakeFolder
    New-Item -ItemType Directory -Path $snakeTarget -Force | Out-Null
    $snakePattern=if($snakeFolder -eq 'scripts'){'*.ps1'}else{'*.java'}
    Get-ChildItem -LiteralPath (Join-Path $snakeProject $snakeFolder) -File -Filter $snakePattern |
        ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $snakeTarget}
}
Get-ChildItem -LiteralPath $snakeProject -File -Filter '*.cmd' |
    ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $snakeDestination}
$snakeManifest=@('SHA-256  relative path')
Get-ChildItem -LiteralPath $snakePackage -File -Recurse | Sort-Object FullName | ForEach-Object {
    $snakeRelative=$_.FullName.Substring($snakePackage.Length+1).Replace('\','/')
    $snakeManifest+=((Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()+'  '+$snakeRelative)
}
$snakeManifest | Set-Content -LiteralPath (Join-Path $snakePackage 'SHA256SUMS.txt') -Encoding UTF8
$snakeArchive=Join-Path $snakeOutput ($snakeName+'-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'.zip')
Compress-Archive -LiteralPath $snakePackage -DestinationPath $snakeArchive -CompressionLevel Optimal
Write-Host ('PACKAGE '+$snakeArchive)
Write-Host ('SHA256 '+(Get-FileHash -LiteralPath $snakeArchive -Algorithm SHA256).Hash)
[pscustomobject]@{Archive=$snakeArchive;Staging=$snakePackage;Manifest=(Join-Path $snakePackage 'SHA256SUMS.txt')}
