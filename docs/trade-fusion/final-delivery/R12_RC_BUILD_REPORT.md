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

## 实际 GUI 与持久化验收（2026-11-12 20:0x）

使用受限 ACL 沙箱（仅当前用户完全控制，`icacls /inheritance:r`）与
`LOCALAPPDATA`/`APPDATA` 重定向启动 `BillingRC.exe`：

```text
firstLaunchWindow=PASS   mainWindowTitle=家庭成员登录
closeRequested=True      firstExit=True
relaunchWindow=PASS      relaunchTitle=家庭成员登录
billing.db 首次初始化（schema v17 / 93 表）
databaseHashBefore=databaseHashAfter（SHA-256 相同）
result=APP_IMAGE_DEPLOYMENT_TESTED
```

日志显示：迁移 v0→v17、首次初始化、完整性体检、服务就绪、自动备份均成功。
沙箱仅写入 `runtime-sandbox/LocalAppData/Billing`；未触碰 `%LOCALAPPDATA%\Billing`、
`data/billing.db`、`dist/Billing`、`release-personal/Billing`。
`RUNTIME_VERIFICATION.txt` 已归档。

## 状态

| 项 | 状态 |
|---|---|
| APP_IMAGE_BUILT | PASS |
| GUI 首次启动（真实窗口“家庭成员登录”） | PASS |
| 关闭/进程退出/再次启动 | PASS |
| 沙箱账本创建与重启哈希保持 | PASS |
| APP_IMAGE_DEPLOYMENT_TESTED | PASS |
| MSI/EXE 安装器 | NOT_VERIFIED（无 WiX） |
| 首次安装/重复安装 | NOT_VERIFIED |
| 升级/升级失败回滚 | NOT_VERIFIED |
| 卸载与数据保留 | NOT_VERIFIED |
| 多 Windows 用户隔离 | NOT_VERIFIED |
| 备份/恢复验收 | NOT_VERIFIED |

## 结论

R12-07 达到 `APP_IMAGE_BUILT / LAUNCH_SMOKE_PASS / INSTALLER_NOT_VERIFIED`，不是正式安装包，不得标记 RELEASE_READY。下一步需 WiX 或人工安装验收环境。
