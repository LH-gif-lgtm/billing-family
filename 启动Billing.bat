@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\launch\Start-Billing.ps1" %*
set "BILLING_EXIT=%ERRORLEVEL%"
if not "%BILLING_EXIT%"=="0" pause
exit /b %BILLING_EXIT%
