param([string]$OutputDirectory)
$ErrorActionPreference='Stop'
$snakeProject=Split-Path $PSScriptRoot -Parent
if(-not $OutputDirectory){$OutputDirectory=Join-Path $snakeProject 'build\delivery'}
Push-Location -LiteralPath $snakeProject
try {
    $snakeDirty=@(git status --porcelain)
    if($LASTEXITCODE -ne 0){throw 'Git status failed'}
    if($snakeDirty.Count -gt 0){throw 'Commit reviewed local changes before packaging so the archive has one exact source commit.'}
    $snakeCommit=(git rev-parse HEAD).Trim()
    if($LASTEXITCODE -ne 0){throw 'Cannot identify source commit'}
    New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
    $snakeZip=Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) ('Arena-WARREN1008-standalone-'+$snakeCommit.Substring(0,7)+'.zip')
    if(Test-Path -LiteralPath $snakeZip){throw "Package already exists: $snakeZip"}
    & git archive --format=zip --output=$snakeZip HEAD
    if($LASTEXITCODE -ne 0){throw 'Git archive failed'}
    $snakeHash=(Get-FileHash -LiteralPath $snakeZip -Algorithm SHA256).Hash
    @("commit=$snakeCommit","sha256=$snakeHash","artifact=$([IO.Path]::GetFileName($snakeZip))","status=DEMO_CANDIDATE_NOT_FROZEN","physical_two_machine=PENDING_EXTERNAL_ACCEPTANCE") | Set-Content -LiteralPath ($snakeZip+'.sha256.txt') -Encoding UTF8
    Write-Host "PACKAGE $snakeZip"
    Write-Host "SHA256 $snakeHash"
    Write-Host 'Demo candidate only: external acceptance and human sign-off remain pending.'
} finally {Pop-Location}
