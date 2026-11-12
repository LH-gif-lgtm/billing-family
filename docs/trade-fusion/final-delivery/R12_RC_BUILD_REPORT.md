# R12-07 Windows 隔离 RC 构建报告

## 工具链实测（2026-11-12）

```text
JAVA_HOME=C:\Program Files\Java\jdk-21.0.11（JDK，非仅 JRE）
jpackage --version = 21.0.11
jlink --version    = 21.0.11
PATH 上的 java 为 JRE javapath；必须显式使用 JDK 路径
WiX（MSI/EXE 安装器依赖）未发现
```

## 构建

脚本：`tools/release/Build-RcCandidate.ps1`（仅写仓库 `build/r12-rc`，拒绝其他路径）。

```text
mvn -B -DskipTests package dependency:copy-dependencies → BUILD SUCCESS
jpackage --type app-image --name BillingRC → APP_IMAGE_BUILT
产物：build/r12-rc/app-image/BillingRC/{BillingRC.exe, app/, runtime/}
大小：约 176 MB（含 Java 21 Runtime）
MANIFEST.txt / SHA256SUMS.txt（217 个文件）/ STATUS.txt 已归档
```

## 启动冒烟（隔离沙箱）

以 `LOCALAPPDATA`/`APPDATA` 指向 `build/r12-rc/sandbox` 启动：

```text
launchAlive=True（8 秒后仍在运行，由测试主动终止）
沙箱写入：sandbox/LocalAppData/Billing/config/app.properties、temp/jna*.dll
```

未触碰 `%LOCALAPPDATA%\Billing`、`data/billing.db`、`dist/Billing`、`release-personal/Billing`。GUI 仅以进程存活判定，未做人工视觉审查。

## 状态

| 项 | 状态 |
|---|---|
| APP_IMAGE_BUILT | PASS |
| LAUNCH_SMOKE（进程存活/沙箱隔离） | PASS |
| MSI/EXE 安装器 | NOT_VERIFIED（无 WiX） |
| 首次安装/重复安装 | NOT_VERIFIED |
| 升级/升级失败回滚 | NOT_VERIFIED |
| 卸载与数据保留 | NOT_VERIFIED |
| 多 Windows 用户隔离 | NOT_VERIFIED |
| 备份/恢复验收 | NOT_VERIFIED |

## 结论

R12-07 达到 `APP_IMAGE_BUILT / LAUNCH_SMOKE_PASS / INSTALLER_NOT_VERIFIED`，不是正式安装包，不得标记 RELEASE_READY。下一步需 WiX 或人工安装验收环境。
