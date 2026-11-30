@echo off
call "%~dp0build.cmd" -Prototype -Capture %*
exit /b %errorlevel%
