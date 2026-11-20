param([string]$OutputDirectory = (Join-Path $PSScriptRoot ('rerun-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))))
$ErrorActionPreference = 'Stop'
$snakeProject = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$snakeEvidence = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $snakeEvidence -Force | Out-Null
$snakeUtf8 = [Text.UTF8Encoding]::new($false)
function Save-Text($name, $value) {
    $snakeText = $value | Out-String -Width 240
    $snakeText = (($snakeText -split '\r?\n' | ForEach-Object { $_.TrimEnd() }) -join "`n").TrimEnd() + "`n"
    [IO.File]::WriteAllText((Join-Path $snakeEvidence $name), $snakeText, $snakeUtf8)
}
Push-Location -LiteralPath $snakeProject
try {
    $snakeEnvironment = & {
        Get-Date -Format o
        Get-Location
        git status --short --branch
        git rev-parse HEAD
        git branch -avv
        git show-ref
        git remote -v
        git ls-remote --heads --tags origin
        Get-Command java,javac,git,powershell | Format-List Name,Source
        # Native Java version output is written to stderr, including on success.
        $ErrorActionPreference = 'Continue'
        java -version 2>&1
        javac -version 2>&1
        git --version
        $PSVersionTable | Format-Table -AutoSize
        powershell.exe -NoProfile -Command '$PSVersionTable | Format-Table -AutoSize'
        Get-CimInstance Win32_OperatingSystem | Format-List Caption,Version,OSArchitecture
        Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" | Format-List ProcessId,CommandLine
        Get-NetTCPConnection -State Listen -LocalPort 12345 -ErrorAction SilentlyContinue | Format-Table -AutoSize
    }
    Save-Text 'environment.txt' $snakeEnvironment
    Get-ChildItem A1143349_previous,tests -Filter '*.java' | Get-FileHash -Algorithm SHA256 |
        Format-Table -AutoSize | Out-String -Width 240 | ForEach-Object { Save-Text 'source-sha256.txt' $_ }
    $snakeStart = Get-Date
    $snakeBuildOutput = & .\build.cmd 2>&1
    $snakeBuildExit = $LASTEXITCODE
    Save-Text 'build-output.txt' @("START $($snakeStart.ToString('o'))", 'COMMAND .\build.cmd', $snakeBuildOutput, "EXIT $snakeBuildExit", "END $((Get-Date).ToString('o'))")
    if ($snakeBuildExit -ne 0) { throw "build.cmd failed: $snakeBuildExit" }
    $snakeStart = Get-Date
    $snakeTestOutput = & .\test.cmd 2>&1
    $snakeTestExit = $LASTEXITCODE
    Save-Text 'test-output.txt' @("START $($snakeStart.ToString('o'))", 'COMMAND .\test.cmd', $snakeTestOutput, "EXIT $snakeTestExit", "END $((Get-Date).ToString('o'))")
    $snakeTestOutput | Write-Output
    if ($snakeTestExit -ne 0) { throw "test.cmd failed: $snakeTestExit" }
    Write-Output "Evidence: $snakeEvidence"
} finally { Pop-Location }
