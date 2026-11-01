# Billing V2.0 — R-P2-6 授权竞态专项最终归档报告

- 归档时间：2026-11-01
- 授权：用户「R-P2-6 最终归档执行任务书」（两笔受控提交 + 提交后全新克隆验收）
- 红线遵守：未改代码/测试/Schema/迁移/RestoreService；未动历史标签与发行包；未触碰真实数据/PIN/私人截图/P0 现场；未启动第五阶段

## 1. 授权与执行范围

仅对已验收的 14 项变更执行归档：7 生产 + 2 测试适配 + 1 新增测试（第一笔）；4 份文档（第二笔）。

## 2. 提交前基线

分支 `phase4-local-intelligence`，HEAD `a9e1256`，工作区恰 14 项（逐路径核对），暂存区空，`git diff --check` 0，无意外/受保护文件变更，标签 `92f4f0d`、发行包 `2045df44a0b8…` 未动。

## 3. 两笔受控提交

| # | 完整哈希 | 信息 | 文件数 |
|---|---|---|---:|
| 第一笔 | `29b3b71f5fc0a08af7f39ff77a75ff11c39775eb` | `fix(security): bind import actors and force relogin on switch failure` | **10**（7 生产：SecuritySession、ShellController、DataSafetyController、DataSafetyViewModel、ImportExportViewModel、ImportWizardDialog、ImportExportController；3 测试：BackupSettingAuditTest、ImportExportUiTest、SessionRaceSecurityTest 新增）——509+/52− |
| 第二笔 | `fb1f538436edf818c0c157e5144176f730b7544f` | `docs(phase4): archive authorization race acceptance` | **4**（RACE_DESIGN、RACE_FINAL_REVIEW、RACE_IMPLEMENTATION_TASK、RACE_ACCEPTANCE） |

暂存均为显式逐文件；`--cached --check` 0；两笔分离（代码/文档）。

## 4. 提交后状态

工作区干净（0 条目），暂存区空，提交链 `a9e1256 → 29b3b71 → fb1f538`；14 项全部进入 HEAD（10+4 核对）。

## 5. 全新克隆验收（最终 HEAD）

- 路径：`%TEMP%\billing-race-final-clone-20261101`
- 克隆 HEAD `fb1f538` = 原仓库 HEAD（一致）；工作区干净；未复用原 target/产物
- `mvn -B clean verify`：**BUILD SUCCESS（2m46s）**
- Surefire XML 实测：**91 套件 / 888 tests / 0 失败 / 0 错误 / 0 跳过**（与工作区验收一致）

## 6. 安全边界复核

D1 精确吊销 / D2 八写绑定 / F-1 导入绑定 / F-2 强制重登录——保持；R-P2-3/4/5/8 既有专项零回归（888 全绿含全部家族）；Schema/Migrator/V1/RestoreService 零变化；标签与发行包不变；真实数据零接触。

## 7. 状态区分（不得混同）

| 项 | 状态 |
|---|---|
| 自动化测试（888 全绿，含提交后克隆） | **已通过** |
| JavaFX 桌面人工验收（切换/重登录对话框/恢复期提示） | **未完成**（后续专项） |
| Mimosa `scanner_enobufs` | **未形成完整扫描结论**（不宣称通过） |
| TOCTOU | 已接受残余风险 |
| F2 吊销失败窄窗排队任务 | 已接受残余（审计如实、12h 兜底） |
| **F-3 导出路径出队身份** | **独立候选问题，本轮未处理**（非特权操作、零写入风险） |
| Windows 环境限制项（文件符号链接等） | 未实测 |

## 8. 最终建议

**建议正式关闭 R-P2-6**。第五阶段尚未启动；后续待办（桌面人工验收、F-3 评估、Mimosa 完整扫描、第四阶段最终综合验收）需独立授权。
