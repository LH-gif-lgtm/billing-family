# WiX 本地构建与隔离安装验收计划

日期：2026-11-13
现状：JDK 21.0.11 的 `jpackage` 可用；`candle.exe`、`light.exe`、`wix.exe` 均 **NOT_FOUND**；
因此 `Build-RcInstaller.ps1` 当前输出 `installerStatus=BLOCKED`，未构建 MSI/EXE。

## 1. 版本与兼容性（已核实）

- `jpackage --version` = **21.0.11**。
- JDK 21 官方打包文档：Windows 的 `exe` / `msi` 要求 **WiX 3.0 or later**。
  （Oracle JDK 21 `jpackage` Packaging Overview / Pre-Reqs）
- JDK 21 `jdk.jpackage` 生成的 WiX 源使用
  `xmlns="http://schemas.microsoft.com/wix/2006/wi"`，即 **WiX 3 语法**；因此本机应使用
  **WiX 3.x**，不要用 WiX 4 的 `wix.exe` 替代。
- 推荐版本：**WiX Toolset 3.14.1**（GitHub release tag `wix3141rtm`，资产
  `wix314-binaries.zip`）。该版本是 WiX 3 的最终维护版本；实际下载后必须记录 SHA-256。
- 前置运行库：Windows 上的 WiX 3 工具需要 .NET Framework 3.5/4.x。执行前先检查；
  若系统未启用 .NET 3.5，需要用户决定是否启用 Windows 功能（ZCode 不自动改动）。

## 2. 最小化、非全局安装方案（需用户批准后执行）

不使用 `wix314.exe` 安装器（会写系统），而是下载二进制 ZIP 到仓库 `build` 下，进程级 PATH：

```powershell
# 仅在用户批准后执行
$dir = "build\tools\wix314"
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$url = "https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip"
# 只允许 https，且 host 必须是 github.com（下载前校验）
$zip = "build\tools\wix314-binaries.zip"
Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
Get-FileHash $zip -Algorithm SHA256
Expand-Archive -Path $zip -DestinationPath $dir -Force
Get-ChildItem $dir -Filter "candle.exe"
Get-ChildItem $dir -Filter "light.exe"
```

验证与构建（只影响当前 PowerShell 进程）：

```powershell
$env:PATH = (Resolve-Path "build\tools\wix314").Path + ";" + $env:PATH
candle.exe -?
light.exe -?
powershell -NoProfile -ExecutionPolicy Bypass -File tools\release\Build-RcInstaller.ps1
```

`Build-RcInstaller.ps1` 会：
- 检测 `candle.exe`/`light.exe`；缺失时写 `INSTALLER_STATUS.txt` 并以 2 退出；
- 存在时用 `jpackage --type msi` 调用候选输入，输出到 `build\r12-installer`；
- 固定 `--win-upgrade-uuid 75453E03-80E2-4682-96C3-66652429C9B9`，保证升级识别；
- 记录 MSI 路径与 SHA-256；不自动安装 MSI。

不执行：不运行 `wix314.exe`、不写全局 PATH、不装服务、不改系统策略、不安装 MSI。

## 3. 隔离 MSI 安装/升级/卸载验收矩阵

**必须使用独立的 Windows 测试用户或干净 VM/Windows Sandbox。** 不得在当前真实用户配置上
安装：jpackage 的 per-user MSI 会写 `%LOCALAPPDATA%\Billing`，可能与真实账本冲突。

> 2026-11-13 实测补充：per-user MSI 的默认 `%LOCALAPPDATA%\Billing` 与账本根目录冲突；
> 自定义 per-user 子目录又被 WiX ICE64 拒绝。因此当前候选改为 **per-machine**
> （`Program Files\Billing`，`ALLUSERS=1`），安装需要管理员。详见
> `R12_INSTALLER_BUILD_REPORT.md`。管理员安装/升级/卸载仍需独立环境验收。

| 场景 | 步骤 | 通过标准 | 回滚 |
|---|---|---|---|
| 新装 | `msiexec /i Billing-2.1.0.msi /qn /norestart` | 退出 0；程序菜单/快捷方式存在；首次启动登录窗口 | `msiexec /x` |
| 重复安装 | 再次安装同版本 | 不破坏现有数据；退出 0 或明确“已安装” | 卸载 |
| 首次登录/业务 | 合成数据 seed → GUI 登录 → 记一笔 → 退出 → 重启读取 | 统计一致；账本在测试用户 `%LOCALAPPDATA%` | 删除测试用户数据 |
| 升级 | 安装 2.1.0 → 安装 2.1.1（同 UpgradeCode） | 版本更新；数据保留；启动正常 | 卸载新版本，重装旧 MSI |
| 升级失败回滚 | 注入无效升级包/中断 | 旧版本仍可用；账本不损坏 | 重装旧 MSI；恢复升级前快照 |
| 卸载保留 | `msiexec /x` | 程序移除；`%LOCALAPPDATA%\Billing` 数据保留 | 重装 |
| 重装 | 卸载后重装 | 旧账本可读取 | 删除测试数据 |
| 多用户 | 用户 A/B 分别安装/运行 | 各自 `%LOCALAPPDATA%` 隔离；互不可读 | 分别卸载 |
| 并行 | 两个用户同时运行 | 不共享账本；文件锁不互相破坏 | 关闭进程 |

MSI 产物验收只到 `INSTALLER_BUILT`；全部矩阵通过才是 `INSTALL_LIFECYCLE_VERIFIED`，
仍需发行批准才是 `RELEASE_APPROVED`。

可用辅助脚本（默认 dry-run，不自动提权）：

```powershell
powershell -File tools/release/Test-RcMsiEnvironment.ps1
```

干净 VM/测试用户必须先输出 `MSI_ENV_READY`（管理员、无真实账本、无旧 Billing 安装）；
否则 `Invoke-RcMsiLifecycle.ps1 -Run` 会拒绝或应停止。当前开发机输出 `MSI_ENV_NOT_READY`
（非管理员 + 真实账本存在），已归档 `evidence/r12-install/MSI_ENVIRONMENT.txt`。

```powershell
powershell -File tools/release/Invoke-RcMsiLifecycle.ps1
```

`-Run` 仅允许在已提升的干净测试机/测试用户执行；若检测到当前用户已有真实
`%LOCALAPPDATA%\Billing\data\billing.db`，脚本拒绝安装。当前开发机就是此情况，
不得在本机执行 `-Run`。

## 4. 回滚与数据保护

- 测试用户/VM 内操作；不触碰当前用户的真实 `%LOCALAPPDATA%\Billing`。
- 每次安装/升级前复制测试账本快照；失败时恢复快照。
- 卸载只移程序，不删账本；若需删除测试数据，先确认目录属于测试用户。
- 保留 MSI、构建日志、安装日志（`msiexec /l*v`）和升级前后统计。
