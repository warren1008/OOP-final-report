function Resolve-SnakeJdk {
    param([string]$JdkHome)
    $candidates = @()
    if ($JdkHome) { $candidates += $JdkHome }
    elseif ($env:SNAKE_JAVA_HOME) { $candidates += $env:SNAKE_JAVA_HOME }
    else {
        if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
        $compiler = Get-Command javac.exe -ErrorAction SilentlyContinue
        if ($compiler) {
            $item = Get-Item -LiteralPath $compiler.Source
            if ($item.Target) { $candidates += Split-Path (Split-Path $item.Target[0] -Parent) -Parent }
            $candidates += Split-Path (Split-Path $compiler.Source -Parent) -Parent
        }
        $javaRoot = Join-Path $env:ProgramFiles 'Java'
        if (Test-Path -LiteralPath $javaRoot) {
            $candidates += @(Get-ChildItem -LiteralPath $javaRoot -Directory -Filter 'jdk*' | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
        }
    }
    foreach ($candidate in $candidates) {
        $java = Join-Path $candidate 'bin\java.exe'
        $javac = Join-Path $candidate 'bin\javac.exe'
        if ((Test-Path -LiteralPath $java) -and (Test-Path -LiteralPath $javac)) {
            # Avoid Oracle's PATH forwarding executable: use an installed JDK bin.
            if ($java -match '\\javapath\\') { continue }
            return [pscustomobject]@{ Home = $candidate; Java = $java; Javac = $javac }
        }
    }
    throw 'JDK 17+ was not found. Set SNAKE_JAVA_HOME to the JDK installation directory.'
}
