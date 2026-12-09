param([switch]$Test,[string]$JdkHome,[switch]$PassThru,[switch]$Gui,[string]$GuiEvidence)
$ErrorActionPreference='Stop'
[Console]::OutputEncoding=[System.Text.UTF8Encoding]::new($false)
$OutputEncoding=[Console]::OutputEncoding
$snakeProject=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'JavaTools.ps1')
$snakeJdk=Resolve-SnakeJdk $JdkHome
if($Gui -and -not $Test){throw '-Gui requires -Test.'}
$snakeGeneration=(Get-Date -Format 'yyyyMMdd-HHmmss-fff')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
$snakeBuildRoot=Join-Path $snakeProject ('build\arena\runs\'+$snakeGeneration)
$snakeBuild=Join-Path $snakeBuildRoot 'classes'
$snakeTestBuild=Join-Path $snakeBuildRoot 'test-classes'
New-Item -ItemType Directory -Path $snakeBuild,$snakeTestBuild -Force | Out-Null
$snakeFiles=@(Get-ChildItem -LiteralPath (Join-Path $snakeProject 'arena') -Filter '*.java' -File | Sort-Object FullName | Select-Object -ExpandProperty FullName)
Write-Host "BUILD standalone Arena; JDK $($snakeJdk.Home); --release 17; $($snakeFiles.Count) production files"
& $snakeJdk.Javac -encoding UTF-8 --release 17 -d $snakeBuild $snakeFiles
if($LASTEXITCODE -ne 0){throw "Production compilation failed: $LASTEXITCODE"}
Write-Host "CLASSPATH $snakeBuild"
Push-Location -LiteralPath $snakeProject
try {
    if($Test){
        $snakeTestFiles=@(Get-ChildItem -LiteralPath (Join-Path $snakeProject 'src\test\java') -Recurse -File -Filter '*.java' | Sort-Object FullName | Select-Object -ExpandProperty FullName)
        & $snakeJdk.Javac -encoding UTF-8 --release 17 -cp $snakeBuild -d $snakeTestBuild $snakeTestFiles
        if($LASTEXITCODE -ne 0){throw "Test compilation failed: $LASTEXITCODE"}
        $snakeArgs=@()
        if($Gui){
            if(-not $GuiEvidence){$GuiEvidence=Join-Path $snakeBuildRoot 'gui-evidence'}
            $snakeArgs=@('--gui',$GuiEvidence)
        }
        & $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp ($snakeBuild+[IO.Path]::PathSeparator+$snakeTestBuild) arena.ArenaTests @snakeArgs
        if($LASTEXITCODE -ne 0){throw "Tests failed: $LASTEXITCODE"}
        & $snakeJdk.Java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp ($snakeBuild+[IO.Path]::PathSeparator+$snakeTestBuild) arena.InternetTests @snakeArgs
        if($LASTEXITCODE -ne 0){throw "Internet room tests failed: $LASTEXITCODE"}
    }
} finally {Pop-Location}
if($PassThru){[pscustomobject]@{Classes=$snakeBuild;TestClasses=$snakeTestBuild;Java=$snakeJdk.Java}}
