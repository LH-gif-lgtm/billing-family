@echo off
rem ============================================================================
rem Billing packaging script (clean staging, stage 18)
rem
rem Produces target\package-staging\Billing\ -- a portable folder containing:
rem   Billing.exe        launcher (bundled runtime; the target machine needs NO JDK)
rem   app\               application jar + dependencies
rem   runtime\           trimmed runtime produced by jlink
rem   empty data/backup/export/logs/temp/config/metadata directories
rem
rem DELIBERATE BREAKING CHANGE:
rem   This script NO LONGER writes to dist\Billing and NO LONGER preserves
rem   data/backup/config/export/logs from an old build. The formal dist folder
rem   may contain a real ledger and must be treated as a protected asset.
rem   Release packaging always builds into a clean staging directory.
rem
rem Two other deliberate choices:
rem   1) Locate %JAVA_HOME%\bin\jpackage by absolute path -- never rely on PATH (risk R-02);
rem   2) Every step fails loudly with a reason. Never "continue and ship half a product".
rem
rem NOTE: this file is intentionally ASCII-only. cmd.exe parses .bat files using the
rem console code page (GBK on Chinese Windows), so UTF-8 Chinese comments corrupt the
rem script itself -- verified the hard way. User-facing text lives in the app, not here.
rem ============================================================================
setlocal enabledelayedexpansion
chcp 65001 >nul 2>nul

set "SCRIPT_DIR=%~dp0"
rem this script lives in tools\package, so the project root is two levels up
cd /d "%SCRIPT_DIR%..\.." || (echo [ERROR] cannot enter project directory & exit /b 1)
if not exist pom.xml (echo [ERROR] pom.xml not found -- run this script from tools\package & exit /b 1)

set "STAGE=target\package-staging"
set "PACKAGE=%STAGE%\Billing"

echo [1/7] Checking toolchain...
if not defined JAVA_HOME (
    echo [ERROR] JAVA_HOME is not set. jpackage and jlink ship with the JDK, not the JRE.
    exit /b 1
)
set "JPACKAGE=%JAVA_HOME%\bin\jpackage.exe"
set "JLINK=%JAVA_HOME%\bin\jlink.exe"
if not exist "%JPACKAGE%" (
    echo [ERROR] not found: %JPACKAGE%
    echo         Requires JDK 21 ^(not a JRE^): jpackage is only bundled with the JDK.
    exit /b 1
)
if not exist "%JLINK%" (
    echo [ERROR] not found: %JLINK%
    exit /b 1
)
echo       JAVA_HOME=%JAVA_HOME%

echo [2/7] Building jar and copying dependencies...
call mvn -B -q clean package -DskipTests || (echo [ERROR] Maven build failed & exit /b 1)
call mvn -B -q dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target\app || (echo [ERROR] dependency copy failed & exit /b 1)
copy /y target\billing.jar target\app\ >nul || (echo [ERROR] copying billing.jar failed & exit /b 1)
dir /b target\app\junit*.jar >nul 2>nul && (echo [ERROR] test dependency junit leaked into runtime app & exit /b 1)
dir /b target\app\opentest4j*.jar >nul 2>nul && (echo [ERROR] test dependency opentest4j leaked into runtime app & exit /b 1)
dir /b target\app\apiguardian*.jar >nul 2>nul && (echo [ERROR] test dependency apiguardian leaked into runtime app & exit /b 1)
rem Read the same Maven-filtered version resource used by AppVersion and the jar manifest.
set "BILLING_BUILD_VERSION="
for /f "usebackq tokens=1,* delims==" %%A in ("target\classes\billing-version.properties") do (
    if "%%A"=="version" set "BILLING_BUILD_VERSION=%%B"
)
if not defined BILLING_BUILD_VERSION (echo [ERROR] build version resource missing & exit /b 1)
for /f "tokens=1 delims=-" %%A in ("!BILLING_BUILD_VERSION!") do set "BILLING_PACKAGE_VERSION=%%A"

echo [3/7] Building trimmed runtime (jlink)...
rem JavaFX modules come from the dependency jars on the class path (they are not JDK modules),
rem so the runtime only needs the JDK side: base, desktop, sql, logging, xml, management,
rem naming, unsupported. Note java.net.http is deliberately NOT included -- the app is offline.
if exist target\runtime rmdir /s /q target\runtime
"%JLINK%" --add-modules java.base,java.desktop,java.logging,java.sql,java.xml,java.management,java.naming,jdk.unsupported,java.scripting ^
          --strip-debug --no-header-files --no-man-pages --compress=zip-6 ^
          --output target\runtime || (echo [ERROR] jlink failed & exit /b 1)

echo [4/7] Refusing to package while Billing is running...
rem Check for a RUNNING PROCESS, not for the lock file. The lock file only proves
rem that some earlier run did not exit cleanly (killing the app leaves it behind,
rem while Windows releases the actual file lock as soon as the process ends).
tasklist /FI "IMAGENAME eq Billing.exe" 2>nul | "%SystemRoot%\System32\find.exe" /I "Billing.exe" >nul && (
    echo [ERROR] Billing.exe is running. Close the app, then run this script again.
    exit /b 1
)

echo [5/7] Building launcher into clean staging (dist is NOT touched)...
if exist "%STAGE%" rmdir /s /q "%STAGE%"
mkdir "%STAGE%" || (echo [ERROR] cannot create staging directory & exit /b 1)
"%JPACKAGE%" --type app-image ^
             --name Billing ^
             --app-version !BILLING_PACKAGE_VERSION! ^
             --input target\app ^
             --main-jar billing.jar ^
             --main-class com.billing.Launcher ^
             --runtime-image target\runtime ^
             --dest "%STAGE%" ^
             --description "Billing - offline family bookkeeping" ^
             || (echo [ERROR] jpackage failed & exit /b 1)

echo [6/7] Creating empty per-user folder structure...
if not exist "%PACKAGE%\data"     mkdir "%PACKAGE%\data"
if not exist "%PACKAGE%\backup"   mkdir "%PACKAGE%\backup"
if not exist "%PACKAGE%\export"   mkdir "%PACKAGE%\export"
if not exist "%PACKAGE%\logs"     mkdir "%PACKAGE%\logs"
if not exist "%PACKAGE%\temp"     mkdir "%PACKAGE%\temp"
if not exist "%PACKAGE%\config"   mkdir "%PACKAGE%\config"
if not exist "%PACKAGE%\metadata" mkdir "%PACKAGE%\metadata"

echo [7/7] Verifying package hygiene...
set "HYGIENE_FAIL=0"
for %%D in (data backup export logs temp config metadata) do (
    for /f "delims=" %%F in ('dir /b /a "%PACKAGE%\%%D" 2^>nul') do (
        echo [ERROR] user-data file in package: %%D\%%F
        set "HYGIENE_FAIL=1"
    )
)
for /f "delims=" %%F in ('dir /s /b /a-d "%PACKAGE%\*" 2^>nul') do (
    set "EXT=%%~xF"
    if /I "!EXT!"==".db"     set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".db-wal" set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".db-shm" set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".csv"    set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".xlsx"   set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".log"    set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
    if /I "!EXT!"==".gz"     set "HYGIENE_FAIL=1" & echo [ERROR] forbidden file in package: %%F
)
if "%HYGIENE_FAIL%"=="1" (
    echo [ERROR] package hygiene check failed; refusing to publish this staging folder.
    exit /b 1
)

echo.
echo      Clean candidate : %CD%\%PACKAGE%
echo      Formal dist     : %CD%\dist\Billing  (unchanged; may contain a real ledger)
echo      Copy the clean candidate to a target Windows machine and double-click Billing.exe.
echo      No JDK installation and no network access are required.
echo.
echo      Data is stored per Windows user under %%LOCALAPPDATA%%\Billing\data.
echo      The package contains no ledger, backup, export, log or real config.
exit /b 0
