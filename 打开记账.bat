@echo off
rem ============================================================================
rem  Billing 一键入口（双击本文件即可）
rem
rem  说明：本文件用 GBK 编码保存 —— 中文 Windows 的 cmd 按 GBK 解析批处理文件，
rem        用 UTF-8 保存会让中文注释与菜单把脚本本身弄坏（阶段 17 踩过）。
rem ============================================================================
setlocal enabledelayedexpansion
chcp 936 >nul 2>nul
cd /d "%~dp0"
title Billing 家庭记账

:menu
cls
echo.
echo   ============================================================
echo      Billing 家庭记账 - 完全离线
echo   ============================================================
echo.
echo      1  打开程序（推荐：用已打包的版本，不需要 JDK）
echo      2  从源码运行（需要 JDK 21 与 Maven）
echo      3  重新打包（生成 dist\Billing）
echo      4  运行全部测试
echo      5  打开项目文件夹
echo      6  打开使用手册
echo      7  打开开发文档（设计与进度）
echo      0  退出
echo.

if not exist "dist\Billing\Billing.exe" (
    echo   [提示] 还没有打包产物。选 3 可以打包，选 2 可以直接从源码运行。
    echo.
)

set /p choice=  请输入序号后回车：
if "%choice%"=="1" goto runpackaged
if "%choice%"=="2" goto runsource
if "%choice%"=="3" goto package
if "%choice%"=="4" goto tests
if "%choice%"=="5" goto openfolder
if "%choice%"=="6" goto manual
if "%choice%"=="7" goto docs
if "%choice%"=="0" goto end
goto menu

:runpackaged
if not exist "dist\Billing\Billing.exe" (
    echo.
    echo   [错误] 还没有打包产物：dist\Billing\Billing.exe
    echo          请先选 3 打包，或选 2 从源码运行。
    echo.
    pause
    goto menu
)
echo.
echo   正在启动 Billing ...
start "" "dist\Billing\Billing.exe"
goto end

:runsource
where mvn >nul 2>nul
if errorlevel 1 (
    echo.
    echo   [错误] 找不到 mvn 命令，无法从源码运行。
    echo          请先安装 JDK 21 与 Maven，或改用已打包的版本（选 1）。
    echo.
    pause
    goto menu
)
if not defined JAVA_HOME (
    echo.
    echo   [错误] 未设置 JAVA_HOME。请先设置它指向 JDK 21。
    echo.
    pause
    goto menu
)
echo.
echo   正在从源码启动（首次会下载依赖，需要联网）...
call mvn -q javafx:run
goto menu

:package
if not defined JAVA_HOME (
    echo.
    echo   [错误] 未设置 JAVA_HOME，打包需要 JDK 21（jpackage 与 jlink 都在 JDK 里）。
    echo.
    pause
    goto menu
)
echo.
echo   正在打包（会先跑一次构建，约 1-3 分钟）...
call tools\package\package.bat
echo.
pause
goto menu

:tests
echo.
echo   正在运行全部测试（约 1-2 分钟）...
call mvn -B clean verify
echo.
pause
goto menu

:openfolder
start "" "%~dp0"
goto menu

:manual
if exist "docs\操作手册.md" (
    start "" "docs\操作手册.md"
) else (
    echo.
    echo   [提示] 还没生成 docs\操作手册.md
    echo.
    pause
)
goto menu

:docs
if exist "docs\PROJECT_STATUS.md" (
    start "" "docs\PROJECT_STATUS.md"
) else (
    start "" "docs"
)
goto menu

:end
endlocal
exit /b 0
