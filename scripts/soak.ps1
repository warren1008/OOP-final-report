param([int]$Seconds=600, [string]$Evidence, [string]$JdkHome)
$ErrorActionPreference='Stop'
$snakeProject=Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'JavaTools.ps1')
$snakeJdk=Resolve-SnakeJdk $JdkHome
$snakeBuilt=& (Join-Path $snakeProject 'build.ps1') -JdkHome $snakeJdk.Home -PassThru
if(-not $Evidence){$Evidence=Join-Path $snakeProject ('build\soak-'+(Get-Date -Format 'yyyyMMdd-HHmmss'))}
& $snakeJdk.Javac -encoding UTF-8 --release 17 -cp $snakeBuilt.Classes -d $snakeBuilt.TestClasses (Join-Path $snakeProject 'src\test\java\arena\SoakTest.java')
if($LASTEXITCODE -ne 0){throw 'Soak tool compilation failed'}
$snakeClasspath=$snakeBuilt.Classes+[IO.Path]::PathSeparator+$snakeBuilt.TestClasses
& $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp $snakeClasspath arena.SoakTest $Seconds $Evidence
if($LASTEXITCODE -ne 0){throw 'Soak failed'}
