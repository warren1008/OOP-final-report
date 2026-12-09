@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run.ps1" -Mode InternetServer -Port 8080 %*
if errorlevel 1 pause
endlocal
