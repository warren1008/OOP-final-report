param([switch]$Test, [switch]$Capture, [switch]$Prototype, [string]$JdkHome, [switch]$PassThru)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$OutputEncoding = [Console]::OutputEncoding
$snakeProject = $PSScriptRoot
. (Join-Path $snakeProject 'scripts\JavaTools.ps1')
$snakeJdk = Resolve-SnakeJdk $JdkHome
if ($Capture -and -not $Prototype) { throw 'Capture is a historical prototype tool. Use capture.cmd or -Prototype -Capture.' }
$snakeVariant = if ($Prototype) { 'prototype' } else { 'arena' }
$snakeGeneration = (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
$snakeBuildRoot = Join-Path $snakeProject "build\$snakeVariant\runs\$snakeGeneration"
$snakeBuild = Join-Path $snakeBuildRoot 'classes'
$snakeTestBuild = Join-Path $snakeBuildRoot 'test-classes'
# Fresh generations avoid stale classes AND leave classes used by an open Client intact.
New-Item -ItemType Directory -Path $snakeBuild,$snakeTestBuild -Force | Out-Null
$snakeSource = if ($Prototype) { 'A1143349_previous' } else { 'src\main\java' }
$snakeFiles = @(Get-ChildItem -LiteralPath (Join-Path $snakeProject $snakeSource) -Filter '*.java' -Recurse | Sort-Object FullName | Select-Object -ExpandProperty FullName)
Write-Host "BUILD $snakeVariant; JDK $($snakeJdk.Home); --release 17; $($snakeFiles.Count) production files"
& $snakeJdk.Javac -encoding UTF-8 --release 17 -d $snakeBuild $snakeFiles
if ($LASTEXITCODE -ne 0) { throw "Production compilation failed: $LASTEXITCODE" }
Write-Host "CLASSPATH $snakeBuild"
Push-Location -LiteralPath $snakeProject
try {
    if ($Test -or $Capture) {
        $snakeTestFiles = if ($Prototype) {
            @(Get-ChildItem -LiteralPath (Join-Path $snakeProject 'tests') -File -Filter '*.java' | Select-Object -ExpandProperty FullName)
        } else {
            @(Get-ChildItem -LiteralPath (Join-Path $snakeProject 'src\test\java') -Recurse -File -Filter '*.java' | Sort-Object FullName | Select-Object -ExpandProperty FullName)
        }
        & $snakeJdk.Javac -encoding UTF-8 --release 17 -cp $snakeBuild -d $snakeTestBuild $snakeTestFiles
        if ($LASTEXITCODE -ne 0) { throw "Test compilation failed: $LASTEXITCODE" }
        $snakeClasspath = $snakeBuild + [IO.Path]::PathSeparator + $snakeTestBuild
        $snakeEntry = if ($Prototype) { 'DisconnectTests' } else { 'arena.ArenaTests' }
        if ($Test) {
            & $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp $snakeClasspath $snakeEntry
            if ($LASTEXITCODE -ne 0) { throw "Tests failed: $LASTEXITCODE" }
        }
        if ($Capture) {
            & $snakeJdk.Java '-Dfile.encoding=UTF-8' -cp $snakeClasspath CaptureDisconnectScreens
            if ($LASTEXITCODE -ne 0) { throw "Historical capture failed: $LASTEXITCODE" }
        }
    }
} finally { Pop-Location }
if ($PassThru) { [pscustomobject]@{ Classes=$snakeBuild; TestClasses=$snakeTestBuild; Java=$snakeJdk.Java } }
