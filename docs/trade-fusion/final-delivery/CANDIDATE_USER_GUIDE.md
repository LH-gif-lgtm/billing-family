# Billing 本地离线版 · 候选使用与故障恢复说明

更新：2026-11-13
适用对象：`build/r12-rc` 隔离候选（app-image） tester 与最终用户试用前阅读。
**重要**：这是隔离候选说明，不是正式发行版。不得把真实账本、真实旧库或正式安装目录用于本候选试验。

## 1. 当前可用范围（必须如实告知）

| 能力 | 候选状态 |
|---|---|
| 家庭成员登录、家庭记账、账户/预算/账单等家庭功能 | 可用（既有正式应用，RC 已实测启动与持久化） |
| 本地 SQLite 账本、自动备份、完整性体检 | 可用 |
| 商贸/报表/智能库存的统一现代化入口 | 原型/合成演示；**尚未接入正式账本** |
| 真实旧系统 MDB 迁移 | **不承诺**：范围变更待确认；解码 NOT_VERIFIED，仅接受合成夹具预演 |
| MSI/EXE 安装器、升级/回滚 | MSI 已构建为候选，但生命周期 **推迟 / NOT_VERIFIED**；本轮优先 ZIP 便携 |
| 期初建账 | 仅隔离计划/校验（现金/应收/应付/库存/权益）；**无期初余额向导**，不得直接改库 |
| D-08～D-11 财务政策 | 已选并隔离实现，**未进入本候选 jar**；正式会计待验 |
| 多 Windows 用户/并行运行验收 | **未验证** |

## 2. 运行要求

- Windows 10/11 x64。
- 无需安装 Java、Maven 或数据库；候选自带运行时。
- 完全离线运行，不需要网络。

## 2.1 两种安装形态

| 形态 | 使用方式 | 权限/数据 |
|---|---|---|
| 便携 app-image | 复制 `BillingRC` 文件夹，双击 `BillingRC.exe` | 无需管理员；数据在 `%LOCALAPPDATA%\Billing` |
| 便携 ZIP | 解压 `BillingRC-2.1.0-portable.zip`，双击 `BillingRC\BillingRC.exe` | 无需管理员；含 `USER_GUIDE.md` |
| MSI 安装包 | `Billing-2.1.0.msi` | per-machine，安装到 `Program Files\Billing`，需要管理员；数据仍在各用户 `%LOCALAPPDATA%\Billing` |

MSI 当前未签名；安装/升级/卸载生命周期尚未完成正式验收。本轮优先使用 ZIP
便携候选；没有管理员环境时继续使用 app-image。

## 3. 首次启动

1. 将 `BillingRC` 文件夹整体复制到本机任意可写目录（例如 `D:\Apps\BillingRC`）。
2. 双击 `BillingRC.exe`。
3. 出现“家庭成员登录”窗口即启动成功。
4. 账本、备份、日志都在当前 Windows 用户的：
   `%LOCALAPPDATA%\Billing\`
   - `data\billing.db`：账本（不要手工编辑）
   - `backup\`：备份
   - `logs\`：日志
   - `export\`：导出
   - `temp\`：临时文件

不同 Windows 用户使用各自的 `%LOCALAPPDATA%`，默认互不可见。

## 4. 日常备份与恢复

### 4.1 图形界面

在应用内使用“备份/恢复”入口：

- **备份**：生成一致性快照，写入备份目录并登记。
- **恢复**：先自动生成恢复前快照，再替换当前账本；失败会回滚。
- 恢复必须手工输入确认词「恢复」，不能一键误操作。

### 4.2 命令行诊断（需要 JDK 21，仅管理员/维护使用）

在候选目录执行：

```bat
java -cp "app\billing.jar;app\lib\*" com.billing.cli.BillingCli stats
java -cp "app\billing.jar;app\lib\*" com.billing.cli.BillingCli check
java -cp "app\billing.jar;app\lib\*" com.billing.cli.BillingCli backup
java -cp "app\billing.jar;app\lib\*" com.billing.cli.BillingCli backups
java -cp "app\billing.jar;app\lib\*" com.billing.cli.BillingCli restore <备份文件名>
```

`restore` 会提示输入「恢复」；输入其他内容即取消，账本不变。

> 候选自带运行时不含 `java.exe`，因此命令行诊断需要系统 JDK；普通用户只用图形界面。

## 5. 更新、重装与卸载

- **更新/重装程序**：退出应用，替换 `BillingRC` 程序文件夹或安装新 MSI，保留 `%LOCALAPPDATA%\Billing`。
- **卸载程序**：app-image 删除程序文件夹；MSI 使用“应用和功能”卸载。账本与备份仍保留在 `%LOCALAPPDATA%\Billing`。
- **彻底清除**：确认已另行备份后，再手动删除 `%LOCALAPPDATA%\Billing`。这是不可恢复操作。
- 已实测：复制安装 → 写入 145 笔合成账单 → 删除程序目录 → 重装 → 统计与数据保留。
  该测试是 app-image 复制安装，不是 MSI 安装器验收。

## 6. 启动/数据故障排查

| 现象 | 处理 |
|---|---|
| 双击无窗口 | 查看 `%LOCALAPPDATA%\Billing\logs`；确认杀毒软件未隔离 `BillingRC.exe` |
| 提示账本被占用 | 关闭所有 BillingRC 进程后重试；不要删除 `billing.db-wal`/`-shm` |
| 体检失败 | 先 `backup` 保留现场，再运行 `check`，把日志与输出一起保存 |
| 恢复失败 | 应用会回滚到恢复前快照；不要反复重试，先检查备份文件完整性与磁盘空间 |
| 磁盘空间不足 | 清理 `temp` 与旧备份前先确认最新可用备份 |
| 想迁移旧系统 | 当前**不承诺真实 MDB 迁移**（范围变更待确认）；仅可在隔离预演页加载合成夹具 |

## 7. 安全与数据保护

- 不要把真实账本复制到候选沙箱或测试目录。
- 不要用本候选替换现有正式安装目录 `dist/Billing` 或 `release-personal/Billing`。
- 不要删除原始备份；恢复前先保留一份可用的最新备份。
- 候选未取得 Gate 0、财务政策和发行批准，不得用于正式经营记账。

## 8. 已知限制

- MSI 已构建为候选，但安装/升级/回滚生命周期 **NOT_VERIFIED**；本轮优先 ZIP 便携。
- 商贸/报表/智能库存的正式数据接入与统一入口尚未交付。
- 真实 MDB 解析、字段兼容、编码与精度均 NOT_VERIFIED；真实迁移范围待确认。
- 期初建账只有隔离计划/校验，没有期初余额写入向导。
- 多 Windows 用户与并行运行未验证。
- D-08～D-11 已选并隔离实现，但未进入本候选 jar；报表口径不得作为正式会计结论。
