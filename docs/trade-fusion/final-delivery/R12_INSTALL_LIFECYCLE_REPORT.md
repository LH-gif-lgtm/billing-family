# R12-07e 安装生命周期预演报告（app-image）

日期：2026-11-13
分支：`feature/trade-fusion-p4-r1-closure`
候选：`build/r12-rc/app-image/BillingRC`（来源核对见 `R12_RC_PROVENANCE_REPORT.md`）
隔离根：`build/r12-lifecycle`

## 结果

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/release/Test-RcAppImageLifecycle.ps1
# exit 0
```

| 步骤 | 结果 |
|---|---|
| 复制安装到隔离目录（不写注册表/系统目录） | PASS |
| CLI `seed-demo --force` | exit 0，145 账单 / 4 账户 / 3 成员 / 66 分类 |
| CLI `check` | exit 0 |
| 首次启动 GUI | 窗口 PASS，标题“家庭成员登录”，可正常退出 |
| 首次启动后业务统计 | 与安装后一致（数量/金额字段不变） |
| 卸载程序文件（保留用户数据） | 程序目录删除，`billing.db` 保留 |
| 重装并读取 | 统计与安装后一致 |
| 重装后再次启动 GUI | 窗口 PASS，标题“家庭成员登录”，可正常退出 |
| 数据库哈希前后 | 一致 `D0366DE6…24B8` |
| 结论 | `APP_IMAGE_LIFECYCLE_TESTED` |

证据原文：`evidence/r12-install/LIFECYCLE_VERIFICATION.txt`。

## 未证明 / 限制

- 这不是 MSI/EXE 安装器验收。`Build-RcInstaller.ps1` 已准备好 jpackage MSI 命令，
  但本机无 WiX（`candle.exe`/`light.exe`），脚本记录：
  `installerStatus=BLOCKED`、`reason=WiX 3.x is not installed`，未安装任何全局工具。
- 未执行 Windows Installer 的新装、重复安装、升级、升级失败回滚、真正卸载入口。
- 多 Windows 用户与并行运行 `NOT_VERIFIED`（需第二个 Windows 用户或受控环境）。
- app-image 复制安装只证明“程序目录可移动、用户数据独立保留”，不能替代
  `INSTALLER_BUILT` / `INSTALL_LIFECYCLE_VERIFIED`。
