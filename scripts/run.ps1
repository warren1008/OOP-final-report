param(
    [ValidateSet('Client','Server')][string]$Mode = 'Client',
    [switch]$Prototype,
    [int]$Port = 0,
    [string]$Name = 'Player',
    [string]$HostAddress = '127.0.0.1',
    [string]$JdkHome
)
$ErrorActionPreference = 'Stop'
$snakeProject = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'JavaTools.ps1')
$snakeJdk = Resolve-SnakeJdk $JdkHome
if ($Port -eq 0) { $Port = if ($Prototype) { 12345 } else { 5277 } }
if ($Port -lt 1 -or $Port -gt 65535) { throw 'Port must be 1..65535.' }
$snakeBuilt = & (Join-Path $snakeProject 'build.ps1') -Prototype:$Prototype -JdkHome $snakeJdk.Home -PassThru
$snakeClasspath = $snakeBuilt.Classes
$snakeEntry = if ($Prototype) { "Snake$Mode" } else { "arena.Arena$Mode" }
$snakeArguments = @()
if ($Mode -eq 'Server') { $snakeArguments = @([string]$Port) }
elseif ($Prototype) { $snakeArguments = @($Name, $HostAddress, [string]$Port) }
Write-Host "RUN $snakeEntry; client settings are entered in the lobby."
& $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp $snakeClasspath $snakeEntry @snakeArguments
exit $LASTEXITCODE
