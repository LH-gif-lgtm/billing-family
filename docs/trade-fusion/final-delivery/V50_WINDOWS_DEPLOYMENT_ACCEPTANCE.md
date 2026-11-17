# V5.0 Windows 便携部署与升级验收

- 日期：2026-11-17
- 候选 ZIP：`BillingRC-2.1.0-portable.zip`
- ZIP SHA-256：`e32d7e8795160f151ee358097fb48fb447edfebbec608fe7d0a82de477383c0e`
- 结果：**PORTABLE_DEPLOYMENT_VERIFIED / PORTABLE_UNICODE_PATH_VERIFIED**

## 1. 双部署与隔离（`Test-RcPortableAcceptance.ps1`）

| 检查 | 结果 |
|---|---|
| A/B 两份独立解压部署 | PASS |
| A 首次登录窗口 | PASS（标题「家庭成员登录」） |
| A 种子数据（145 账单/3 成员/4 账户） | PASS |
| A 重启后数据保持 | PASS（145 不变） |
| A 备份（MANUAL） | PASS（`backup_2026-11-17_152707_MANUAL.db`） |
| A 恢复 | PASS（恢复后 145 不变） |
| B 与 A 数据目录/数据库哈希不同 | PASS（B 仍为 0 账单；无交叉共享） |
| A 同版本程序替换（A2） | PASS（145 保留；程序目录无数据库） |
| A 导出 | PASS（`EXPORT_OK rows=144 bytes=13754 bom=true header=true`） |
| 损坏实时库 | PASS（exit 2；文件大小 1 409 024 不变；未覆盖） |
| 坏 data.dir 配置 | PASS（exit 5；数据隔离检查拒绝外部路径；修复后恢复 145） |
| 真实账本元数据 | **未变化**（`realLedgerPresent=True`，未访问） |

## 2. 中文/空格路径（`Test-PortableUnicodePath.ps1`）

- 路径示例：`%TEMP%\Billing 便携 中文 空格 <随机>\程序 目录\BillingRC`；
- 种子/统计/检查 CLI 均 exit 0；
- 数据库位于数据目录，程序目录无数据库；
- 真实 GUI 窗口 PASS（标题「家庭成员登录」）；
- 结果：**PORTABLE_UNICODE_PATH_VERIFIED**。

## 3. 升级与回滚

| 项目 | 状态 | 说明 |
|---|---|---|
| 同版本程序替换（A2） | PASS | 替换 app-image 后数据/备份保留 |
| 旧版本 → 新版本原位升级 | 历史沿用 | 正式 `Migrator` 版本化迁移；V1–V3 证据覆盖 v0→v17、迁移失败不破坏；本轮正式源码未变，未重复构造旧候选 |
| 程序文件回滚 | PASS（同版本替换验证） | 旧 app-image 归档于 `build/archive/` |
| 数据库 Schema 回滚 | **不支持** | 只允许通过已验证备份恢复实现回滚；禁止无验证降级 |
| 备份恢复回滚 | PASS | 便携验收 A 备份→恢复 145；V4.9 故障注入覆盖损坏拒绝/错误确认拒绝 |

## 4. Windows 用户隔离与 ACL

| 检查 | 结果 |
|---|---|
| 数据根位于当前用户 `%LOCALAPPDATA%` 沙箱 | PASS |
| 程序目录不写数据库 | PASS（两套部署均验证） |
| ACL 收紧（icacls 仅当前用户） | 测试沙箱执行；真实部署由启动守卫校验 |
| 真实第二 Windows 用户 | **BLOCKED**（环境无第二用户；未创建系统账户/未提权） |
| 真实账本 | 未访问；`realLedgerMetadataUnchanged=True` |

## 5. DPI / 显示

- 当前实测环境：Windows 11，单显示器；系统应用 DPI = **144（150% 缩放）**，逻辑分辨率 1707×1067；
- 本轮全部真实 Stage 测试（壳 4、统一入口 1、决策 2、数据集 1）均在 150% 缩放下执行并通过；
- 多显示器/混合 DPI/其它比例矩阵未执行 → **NOT_VERIFIED**；
- 不把“150% 单环境通过”写成 DPI 矩阵 PASS。

## 6. 结论

- Windows 便携 ZIP 可干净解压、启动、登录、备份、恢复、导出、损坏拒绝、坏配置失败关闭；
- 两份部署完全隔离；中文/空格路径通过；真实账本未触碰；
- 真实双用户与多 DPI 保持 BLOCKED/NOT_VERIFIED。
