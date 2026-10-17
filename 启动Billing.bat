@echo off
setlocal

rem Billing one-click development launcher.
rem This file is intentionally ASCII-only so cmd.exe can parse it reliably
rem regardless of the Windows console code page.

cd /d "%~dp0"
title Billing - Source Launcher

set "MODE=auto"
set "CHECK_ONLY=0"
if /i "%~1"=="--source" set "MODE=source"
if /i "%~1"=="--packaged" set "MODE=packaged"
if /i "%~1"=="--check" set "CHECK_ONLY=1"

if not exist "pom.xml" (
    echo [ERROR] pom.xml was not found.
    echo         Keep this launcher in the Billing project root.
    pause
    exit /b 1
)

if /i "%MODE%"=="packaged" goto packaged

where mvn >nul 2>nul
if errorlevel 1 goto source_unavailable
where java >nul 2>nul
if errorlevel 1 goto source_unavailable

if "%CHECK_ONLY%"=="1" (
    echo Billing launcher check passed: source mode is available.
    exit /b 0
)

echo Starting Billing from the current source code...
echo Close the Billing window to stop this launcher.
echo.

call mvn -q javafx:run
set "BILLING_EXIT=%ERRORLEVEL%"

if not "%BILLING_EXIT%"=="0" (
    echo.
    echo [ERROR] Billing did not start or exited with code %BILLING_EXIT%.
    echo         Review the messages above for the exact cause.
    echo.
    pause
)

exit /b %BILLING_EXIT%

:source_unavailable
if /i "%MODE%"=="source" (
    echo [ERROR] Source mode requires JDK 21 and Maven in PATH.
    echo         Use this launcher without --source to allow packaged fallback.
    if "%CHECK_ONLY%"=="0" pause
    exit /b 1
)

:packaged
if not exist "dist\Billing\Billing.exe" (
    echo [ERROR] Neither source mode nor the packaged Billing.exe is available.
    echo         Expected file: dist\Billing\Billing.exe
    if "%CHECK_ONLY%"=="0" pause
    exit /b 1
)

if "%CHECK_ONLY%"=="1" (
    echo Billing launcher check passed: packaged fallback is available.
    exit /b 0
)

echo Development tools were not found. Starting packaged Billing...
start "" "dist\Billing\Billing.exe"
exit /b 0
