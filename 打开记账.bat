@echo off
setlocal
cd /d "%~dp0"
call "启动Billing.bat" %*
exit /b %ERRORLEVEL%
