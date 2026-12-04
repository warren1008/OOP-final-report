param([ValidateSet('Client','Server')][string]$Mode='Client',[int]$Port=5277,[string]$JdkHome)
$ErrorActionPreference='Stop'
$snakeProject=Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'JavaTools.ps1')
$snakeJdk=Resolve-SnakeJdk $JdkHome
if($Port -lt 1 -or $Port -gt 65535){throw 'Port must be 1..65535.'}
$snakeBuilt=& (Join-Path $snakeProject 'build.ps1') -JdkHome $snakeJdk.Home -PassThru
$snakeEntry="arena.Arena$Mode"
$snakeArguments=@()
if($Mode -eq 'Server'){$snakeArguments=@([string]$Port)}
Write-Host "RUN $snakeEntry; client settings are entered in the lobby."
& $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp $snakeBuilt.Classes $snakeEntry @snakeArguments
exit $LASTEXITCODE
