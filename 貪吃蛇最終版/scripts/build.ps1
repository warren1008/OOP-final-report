param([string]$JdkHome,[switch]$PassThru)
$ErrorActionPreference='Stop'
[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false)
$snakeProject=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'JavaTools.ps1')
$snakeJdk=Resolve-SnakeJdk $JdkHome
$snakeGeneration=(Get-Date -Format 'yyyyMMdd-HHmmss-fff')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
$snakeBuild=Join-Path $snakeProject ('build/arena/runs/'+$snakeGeneration+'/classes')
New-Item -ItemType Directory -Path $snakeBuild -Force | Out-Null
$snakeFiles=@('Client.java','Server.java','FrameState.java') | ForEach-Object {Join-Path $snakeProject $_}
Write-Host '正在準備三檔版遊戲，請稍等。'
& $snakeJdk.Javac -encoding UTF-8 --release 17 -d $snakeBuild $snakeFiles
if($LASTEXITCODE -ne 0){throw '遊戲編譯失敗，請保留這個訊息。'}
Write-Host "CLASSPATH $snakeBuild"
if($PassThru){[pscustomobject]@{Classes=$snakeBuild;Java=$snakeJdk.Java;JdkHome=$snakeJdk.Home}}
