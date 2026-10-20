@echo off
setlocal

rem Billing latest-version launcher.
rem Default behavior: build current source, safely sync only the application JAR,
rem then start the existing portable app so its local ledger remains unchanged.

cd /d "%~dp0"
title Billing - Latest Version Launcher

if /i "%~1"=="--source" goto source
if /i "%~1"=="--packaged" goto packaged
if /i "%~1"=="--check" goto check

:latest
if not exist "pom.xml" goto missing_project
where mvn >nul 2>nul
if errorlevel 1 goto missing_maven
where java >nul 2>nul
if errorlevel 1 goto missing_java
if not exist "dist\Billing\Billing.exe" goto missing_packaged

tasklist /FI "IMAGENAME eq Billing.exe" 2>nul | find /I "Billing.exe" >nul
if not errorlevel 1 (
    echo [ERROR] Billing is already running.
    echo         Close it first so the latest application JAR can be installed safely.
    pause
    exit /b 1
)

echo Building the current source code...
call mvn -B -q -DskipTests package
if errorlevel 1 goto build_failed
if not exist "target\billing.jar" goto missing_jar

if not exist "dist\Billing\app" mkdir "dist\Billing\app"
if exist "dist\Billing\app\billing.jar" (
    fc /b "target\billing.jar" "dist\Billing\app\billing.jar" >nul 2>nul
    if not errorlevel 1 goto launch
    copy /y "dist\Billing\app\billing.jar" "dist\Billing\app\billing.jar.previous" >nul
    if errorlevel 1 goto backup_failed
)

copy /y "target\billing.jar" "dist\Billing\app\billing.jar" >nul
if errorlevel 1 goto sync_failed

:launch
echo Starting the latest Billing build...
start "" "dist\Billing\Billing.exe"
exit /b 0

:source
where mvn >nul 2>nul
if errorlevel 1 goto missing_maven
where java >nul 2>nul
if errorlevel 1 goto missing_java
echo Starting directly from the current source tree...
call mvn -q javafx:run
set "BILLING_EXIT=%ERRORLEVEL%"
if not "%BILLING_EXIT%"=="0" pause
exit /b %BILLING_EXIT%

:packaged
if not exist "dist\Billing\Billing.exe" goto missing_packaged
echo Starting the installed portable package without rebuilding...
start "" "dist\Billing\Billing.exe"
exit /b 0

:check
echo Project root: %CD%
if exist "pom.xml" (echo [OK] Source project found.) else (echo [ERROR] pom.xml missing.)
where mvn >nul 2>nul && (echo [OK] Maven found.) || (echo [ERROR] Maven missing.)
where java >nul 2>nul && (echo [OK] Java found.) || (echo [ERROR] Java missing.)
if exist "dist\Billing\Billing.exe" (echo [OK] Portable launcher found.) else (echo [ERROR] Billing.exe missing.)
exit /b 0

:missing_project
echo [ERROR] pom.xml was not found. Keep this file in the Billing project root.
goto failed
:missing_maven
echo [ERROR] Maven was not found. The launcher will not silently open an old build.
echo         Install Maven or use --packaged explicitly if you accept the installed version.
goto failed
:missing_java
echo [ERROR] Java was not found. JDK 21 is required to build the latest version.
goto failed
:missing_packaged
echo [ERROR] dist\Billing\Billing.exe was not found.
goto failed
:build_failed
echo [ERROR] The latest source build failed. The installed package was not changed.
goto failed
:missing_jar
echo [ERROR] target\billing.jar was not produced. The installed package was not changed.
goto failed
:backup_failed
echo [ERROR] Could not back up the installed JAR. No replacement was attempted.
goto failed
:sync_failed
echo [ERROR] Could not install the latest JAR. Restore billing.jar.previous if needed.
goto failed
:failed
pause
exit /b 1
