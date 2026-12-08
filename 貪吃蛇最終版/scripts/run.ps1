param([ValidateSet('Client','Server')][string]$Mode='Client',[int]$Port=5277,[string]$JdkHome)
$ErrorActionPreference='Stop'
if($Port -lt 1 -or $Port -gt 65535){throw '連線埠請填 1 到 65535。'}
$snakeBuilt=& (Join-Path $PSScriptRoot 'build.ps1') -JdkHome $JdkHome -PassThru
$snakeArgs=@()
if($Mode -eq 'Server'){$snakeArgs=@([string]$Port)}
& $snakeBuilt.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp $snakeBuilt.Classes ('arena.'+$Mode) @snakeArgs
exit $LASTEXITCODE
