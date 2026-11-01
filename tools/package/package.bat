@echo off
rem ============================================================================
rem Billing packaging script (stage 17)
rem
rem Produces dist\Billing\ -- a portable folder containing:
rem   Billing.exe        launcher (bundled runtime; the target machine needs NO JDK)
rem   app\               application jar + dependencies
rem   runtime\           trimmed runtime produced by jlink
rem   data\ backup\ export\ logs\ config\
rem
rem Two deliberate choices:
rem   1) Locate %JAVA_HOME%\bin\jpackage by absolute path -- never rely on PATH (risk R-02);
rem   2) Every step fails loudly with a reason. Never "continue and ship half a product".
rem
rem NOTE: this file is intentionally ASCII-only. cmd.exe parses .bat files using the
rem console code page (GBK on Chinese Windows), so UTF-8 Chinese comments corrupt the
rem script itself -- verified the hard way. User-facing text lives in the app, not here.
rem
rem NOTE 2 (data safety): packaging must NEVER delete the ledger. An earlier version
rem rebuilt dist\Billing from scratch (rmdir /s /q dist\Billing), which also removed
rem data\ backup\ config\ export\ logs\ -- and the README tells users to keep their
rem real ledger in dist\Billing\data\. One "let me repackage" would have destroyed
rem their entire bookkeeping history and its backups. Only the program parts are
rem replaced now; the data folders are preserved untouched.
rem ============================================================================
setlocal enabledelayedexpansion
chcp 65001 >nul 2>nul

set "SCRIPT_DIR=%~dp0"
rem this script lives in tools\package, so the project root is two levels up
cd /d "%SCRIPT_DIR%..\.." || (echo [ERROR] cannot enter project directory & exit /b 1)
if not exist pom.xml (echo [ERROR] pom.xml not found -- run this script from tools\package & exit /b 1)

echo [1/6] Checking toolchain...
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

echo [2/6] Building jar and copying dependencies...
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

echo [3/6] Building trimmed runtime (jlink)...
rem JavaFX modules come from the dependency jars on the class path (they are not JDK modules),
rem so the runtime only needs the JDK side: base, desktop, sql, logging, xml, management,
rem naming, unsupported. Note java.net.http is deliberately NOT included -- the app is offline.
if exist target\runtime rmdir /s /q target\runtime
"%JLINK%" --add-modules java.base,java.desktop,java.logging,java.sql,java.xml,java.management,java.naming,jdk.unsupported,java.scripting ^
          --strip-debug --no-header-files --no-man-pages --compress=zip-6 ^
          --output target\runtime || (echo [ERROR] jlink failed & exit /b 1)

echo [4/6] Building launcher (jpackage --type app-image, no WiX needed)...
rem Refuse to run while the app is open: locked files make jpackage fail with an
rem obscure error, and a half-written dist folder is worse than no folder at all.
rem
rem Check for a RUNNING PROCESS, not for the lock file. The lock file only proves
rem that some earlier run did not exit cleanly (killing the app leaves it behind,
rem while Windows releases the actual file lock as soon as the process ends).
rem Using the lock file as the signal made repackaging fail after any unclean exit,
rem with a message that blamed a running app that was not running.
tasklist /FI "IMAGENAME eq Billing.exe" 2>nul | "%SystemRoot%\System32\find.exe" /I "Billing.exe" >nul && (
    echo [ERROR] Billing.exe is running. Close the app, then run this script again.
    exit /b 1
)
rem jpackage refuses to write into an existing app-image folder, so dist\Billing has
rem to be rebuilt from scratch. The DATA folders are moved aside first and moved back
rem afterwards -- the ledger, its backups and the settings must survive repackaging.
if exist "dist\Billing" (
    if exist "dist\_keep" rmdir /s /q "dist\_keep"
    mkdir "dist\_keep"
    for %%D in (data backup config export logs) do (
        if exist "dist\Billing\%%D" move "dist\Billing\%%D" "dist\_keep\%%D" >nul
    )
    if exist "dist\_keep\data\billing.db" echo       NOTE: existing ledger found -- it will be restored unchanged.
    attrib -r -s -h "dist\Billing\Billing.exe" >nul 2>nul
    rmdir /s /q "dist\Billing"
)
"%JPACKAGE%" --type app-image ^
             --name Billing ^
             --app-version !BILLING_PACKAGE_VERSION! ^
             --input target\app ^
             --main-jar billing.jar ^
             --main-class com.billing.Launcher ^
             --runtime-image target\runtime ^
             --dest dist ^
             --description "Billing - offline family bookkeeping" ^
             || (echo [ERROR] jpackage failed & exit /b 1)
rem Put the data folders back (in place of the empty ones jpackage may have created)
if exist "dist\_keep" (
    for %%D in (data backup config export logs) do (
        if exist "dist\_keep\%%D" (
            if exist "dist\Billing\%%D" rmdir /s /q "dist\Billing\%%D"
            move "dist\_keep\%%D" "dist\Billing\%%D" >nul
        )
    )
    rmdir /s /q "dist\_keep"
)

echo [5/6] Creating portable folder structure...
if not exist dist\Billing\data   mkdir dist\Billing\data
if not exist dist\Billing\backup mkdir dist\Billing\backup
if not exist dist\Billing\export mkdir dist\Billing\export
if not exist dist\Billing\logs   mkdir dist\Billing\logs
if not exist dist\Billing\config mkdir dist\Billing\config

echo [6/6] Done.
echo.
echo      Portable folder : %CD%\dist\Billing
echo      Copy the whole Billing folder to any Windows machine and double-click Billing.exe
echo      (no JDK installation, no network access required).
echo.
echo      Data is stored in Billing\data. If that folder is not writable the app says so
echo      explicitly and falls back to %%LOCALAPPDATA%%\Billing\data -- never silently.
exit /b 0
