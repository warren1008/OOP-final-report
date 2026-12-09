param([switch]$NoClient,[string]$ReadyFile,[int]$StopAfterSeconds=0,[string]$JdkHome)
$ErrorActionPreference='Stop'
[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false)
$OutputEncoding=[Console]::OutputEncoding
$snakeProject=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'ProcessJob.ps1')
$snakeBuilt=& (Join-Path $PSScriptRoot 'build.ps1') -JdkHome $JdkHome -PassThru
$snakeVersion='2026.12.0'
$snakeExpected='D0E5EA55D46D0D28E5B55029F5A960B08751594634EB75E43652AEEB0082BCBA'
$snakeTools=Join-Path $snakeProject 'build\tools'
New-Item -ItemType Directory -Path $snakeTools -Force | Out-Null
$snakeTunnel=Join-Path $snakeTools ('cloudflared-'+$snakeVersion+'.exe')
if(-not (Test-Path -LiteralPath $snakeTunnel)) {
    Write-Host '第一次開房，正在下載 Cloudflare 官方連線工具（約 56 MB），請稍等。'
    [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
    Invoke-WebRequest -UseBasicParsing -Uri ('https://github.com/cloudflare/cloudflared/releases/download/'+$snakeVersion+'/cloudflared-windows-amd64.exe') -OutFile $snakeTunnel
}
if((Get-FileHash -LiteralPath $snakeTunnel -Algorithm SHA256).Hash -ne $snakeExpected) {
    throw '連線工具的檔案檢查不符，已停止執行。請保留錯誤訊息，不要自行略過檢查。'
}
$snakeRun=Join-Path $snakeProject ('build\online-host\'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $snakeRun -Force | Out-Null
$snakeKeyBytes=New-Object byte[] 24
$snakeRandom=[Security.Cryptography.RandomNumberGenerator]::Create()
try {$snakeRandom.GetBytes($snakeKeyBytes)} finally {$snakeRandom.Dispose()}
$snakePassword=[Convert]::ToBase64String($snakeKeyBytes)
$snakeOldKey=$env:ARENA_CREATE_KEY;$snakeOldBind=$env:ARENA_BIND;$snakeOldUrl=$env:ARENA_ROOM_URL
$snakeProcesses=New-Object System.Collections.Generic.List[System.Diagnostics.Process]
$snakeJob=New-Object SnakeHostJob
try {
    $env:ARENA_CREATE_KEY=$snakePassword;$env:ARENA_BIND='127.0.0.1'
    $snakeBackendOut=Join-Path $snakeRun 'service.out.txt';$snakeBackendErr=Join-Path $snakeRun 'service.err.txt'
    $snakeServer=Start-Process -FilePath $snakeBuilt.Java -ArgumentList @('-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-cp',('"'+$snakeBuilt.Classes+'"'),'arena.InternetRoomServer','0') -PassThru -WindowStyle Hidden -RedirectStandardOutput $snakeBackendOut -RedirectStandardError $snakeBackendErr
    $snakeProcesses.Add($snakeServer);$snakeJob.Add($snakeServer)
    $snakeDeadline=[DateTime]::UtcNow.AddSeconds(20);$snakePort=0
    while([DateTime]::UtcNow -lt $snakeDeadline -and -not $snakeServer.HasExited) {
        $snakeText=Get-Content -LiteralPath $snakeBackendOut -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
        if($snakeText -match '連線埠\s+(\d+)'){$snakePort=[int]$Matches[1];break}
        Start-Sleep -Milliseconds 150
    }
    if($snakePort -eq 0){throw ('房間服務沒有啟動。請查看 '+$snakeBackendErr)}
    $snakeTunnelOut=Join-Path $snakeRun 'tunnel.out.txt';$snakeTunnelErr=Join-Path $snakeRun 'tunnel.err.txt'
    Write-Host '正在取得這次的跨網路網址，通常需要幾秒鐘。'
    $snakePublic=''
    for($snakeAttempt=1;$snakeAttempt -le 3;$snakeAttempt++) {
        $snakeTunnelOut=Join-Path $snakeRun ('tunnel-'+$snakeAttempt+'.out.txt');$snakeTunnelErr=Join-Path $snakeRun ('tunnel-'+$snakeAttempt+'.err.txt')
        $snakeProxy=Start-Process -FilePath $snakeTunnel -ArgumentList @('tunnel','--no-autoupdate','--protocol','http2','--url',('http://127.0.0.1:'+$snakePort)) -PassThru -WindowStyle Hidden -WorkingDirectory $snakeRun -RedirectStandardOutput $snakeTunnelOut -RedirectStandardError $snakeTunnelErr
        $snakeProcesses.Add($snakeProxy);$snakeJob.Add($snakeProxy)
        $snakeDeadline=[DateTime]::UtcNow.AddSeconds(75)
        while([DateTime]::UtcNow -lt $snakeDeadline -and -not $snakeProxy.HasExited) {
            $snakeText=Get-Content -LiteralPath $snakeTunnelErr -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
            if($snakeText -match 'https://[a-z0-9-]+\.trycloudflare\.com'){$snakePublic=$Matches[0];break}
            Start-Sleep -Milliseconds 250
        }
        if($snakePublic){break}
        if(-not $snakeProxy.HasExited){Stop-Process -Id $snakeProxy.Id -ErrorAction SilentlyContinue}
        $snakeText=Get-Content -LiteralPath $snakeTunnelErr -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
        if($snakeText -match 'status 429' -and $snakeAttempt -lt 3) {
            $snakeDelay=15*$snakeAttempt
            Write-Host ('公開通道目前忙線（429），等待 '+$snakeDelay+' 秒後再試。')
            Start-Sleep -Seconds $snakeDelay
        } else {break}
    }
    if(-not $snakePublic) {
        if($snakeText -match 'status 429'){throw ('公開通道持續忙線（429），本次沒有成功開放外網。請稍後重試，日誌：'+$snakeTunnelErr)}
        throw ('暫時拿不到公開網址，可能是通道服務或網路限制。請保留 '+$snakeTunnelErr)
    }
    # A printed URL may precede DNS propagation or connector readiness.
    $snakeDeadline=[DateTime]::UtcNow.AddSeconds(60);$snakeHealthy=$false
    while([DateTime]::UtcNow -lt $snakeDeadline -and -not $snakeProxy.HasExited) {
        try {$snakeReply=Invoke-WebRequest -UseBasicParsing -Uri ($snakePublic+'/healthz') -TimeoutSec 5;if($snakeReply.Content -match 'Snake rooms ready'){$snakeHealthy=$true;break}} catch {}
        Start-Sleep -Milliseconds 700
    }
    if(-not $snakeHealthy){throw '公開通道尚未就緒，請保留連線工具日誌後再試。'}
    $env:ARENA_ROOM_URL=$snakePublic
    if($ReadyFile) {
        # Only automated tests use this private, ignored runtime record. Never commit or share it.
        @{Url=$snakePublic;Key=$snakePassword;Port=$snakePort;ServerPid=$snakeServer.Id;TunnelPid=$snakeProxy.Id;Run=$snakeRun;Classes=$snakeBuilt.Classes} | ConvertTo-Json | Set-Content -LiteralPath $ReadyFile -Encoding UTF8
    }
    Write-Host ''
    Write-Host ('跨網路服務已就緒：'+$snakePublic)
    Write-Host '房主請在遊戲填名字、建立房間，再把「房間資訊」的網址與房號傳給朋友。'
    Write-Host '開房密碼已替這次的房主準備好，不必告訴訪客。每次重開會換網址。'
    Write-Host '這個視窗和房主電腦請保持開著；結束後會一起清理服務與公開通道。'
    $snakeClient=$null
    if(-not $NoClient) {
        $snakeClient=Start-Process -FilePath $snakeBuilt.Java -ArgumentList @('-Dfile.encoding=UTF-8','-Darena.internet.open=true','-cp',('"'+$snakeBuilt.Classes+'"'),'arena.ArenaClient') -PassThru -WindowStyle Normal
        $snakeProcesses.Add($snakeClient);$snakeJob.Add($snakeClient)
    }
    $snakeEnd=if($StopAfterSeconds -gt 0){[DateTime]::UtcNow.AddSeconds($StopAfterSeconds)}else{[DateTime]::MaxValue}
    while([DateTime]::UtcNow -lt $snakeEnd) {
        if($snakeServer.HasExited -or $snakeProxy.HasExited){throw '房間服務或公開通道已中斷，請重新開房。'}
        if($snakeClient -and $snakeClient.HasExited){break}
        Start-Sleep -Milliseconds 250
    }
} finally {
    foreach($snakeProcess in $snakeProcesses){try {if(-not $snakeProcess.HasExited){Stop-Process -Id $snakeProcess.Id -ErrorAction SilentlyContinue}}catch{}}
    $snakeJob.Dispose()
    $env:ARENA_CREATE_KEY=$snakeOldKey;$env:ARENA_BIND=$snakeOldBind;$env:ARENA_ROOM_URL=$snakeOldUrl
    Write-Host '本次房間服務與公開通道已結束。'
}
