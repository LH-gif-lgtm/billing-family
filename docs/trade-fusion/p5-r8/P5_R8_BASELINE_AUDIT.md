# P5-R8 接管基线

- 日期：2026-11-10
- 分支：`feature/trade-fusion-p4-r1-closure`
- 接管 HEAD：`8451f32ec07d7b2c95dee8428d44483de0e1fd6b`
- Schema：V17 / 93 张表（以当前迁移和迁移测试为准）
- 成本算法：正式 `MOVING_AVERAGE`，保留 `FIFO`；不引入 `weighted_fifo`

## 1. 工作区状态

接管时已跟踪修改仅 3 个文件：

| 文件 | 状态 | 内容 |
|---|---|---|
| `src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java` | 修改 | R7 遗留的原生保存矩阵增强：空文件名、非法名、非法路径、覆盖确认/拒绝、拒绝目录、锁定目标与清理断言 |
| `src/test/resources/ui/native-save-picker.ps1` | 修改 | 原生选择器场景脚本，支持场景分支、拥有对话框枚举、按钮识别与 DPI 上下文 |
| `tools/trade/R6CallGraph.java` | 修改 | R7 调用图工具的小幅修订 |

未跟踪内容包括 R7 工具（`R7GateTest.mjs`、`R7GitGate.mjs`、`R7SqlCheck.java`）、`docs/trade-fusion/p5-modernization/p5-0-r7/`、原型证据，以及用户原有目录 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`。这些内容全部保留，不做清理。

## 2. R7 已完成事项

| 项 | 结论 | 来源 |
|---|---|---|
| 安全分析 | 独立调用图 418 文件、12,911 条边、8,655 条跨文件边；Mimosa 628/628、0 findings，但 `partial/inconclusive` | `P5_R7_INTERPROCEDURAL_SECURITY_REPORT.md` |
| Git Hook 根因 | 可复现同步 `maxBuffer` 导致 ENOBUFS/截断；候选双流落盘工具在隔离仓库通过危险/安全矩阵，但未部署原宿主 | `P5_R7_GIT_HOOK_ROOT_CAUSE_REPORT.md` |
| Windows 符号链接 | 当前账号无 `SeCreateSymbolicLinkPrivilege`，Developer Mode 无值；原 2/2 测试仍 SKIPPED | `P5_R7_WINDOWS_SYMLINK_REPORT.md` |
| 测试 | R7 隔离验证 1297 / 1276 / 0 / 0 / 21；权限专项 102/102 | `P5_R7_TEST_REPORT.md` |
| 保护资产 | 6/6、112/112、31/31；955 个原未跟踪文件不变 | `P5_R7_ASSET_AUDIT.md` |
| P5-1 原型 | 八中心原型通过 14/14，含真实 Stage；合成数据、权限/仓/成本边界通过 | `P5_1_FINAL_ACCEPTANCE.md` |

## 3. R7 仍未闭环

| 项 | 状态 | 本轮处理 |
|---|---|---|
| 原 ZCode Hook 部署 | BLOCKED | 不改私有宿主；只补可复核工具和证据 |
| 符号链接真实执行 | NOT_VERIFIED | 当前系统无权限，不改系统策略 |
| Mimosa 完整调用图 | PARTIAL / INCONCLUSIVE | 如实记录，不用 0 findings 冒充通过 |
| Logback CVE-2026-13006 | 受影响版本，当前无 Janino 可达路径 | 只记录复核，不随意升级 |
| 正式提交 | R7 暂停 | R8 按实际完成的文件分组提交 |

## 4. R8 本轮新增

- 原型新增 `DemoScenario`、`SyntheticScenarioProvider`、仓库场景切换和顶栏“场景”菜单。
- 合成场景包含：全新空账本、正常经营、销售旺季、库存积压、低库存补货、应收逾期、供应商付款、大量退货、多仓调拨、财务异常排查。
- 场景切换仅限演示管理员，重建当前内存状态，不写文件、不连数据库、不调用正式服务。
- 原型边界测试新增 `demoScenariosResetIsolatedStateAndRemainAdminOnly`，验证非管理员拒绝、场景重建清空改动、NORMAL 可恢复基础数据。
- 原型离线测试：15 项，11 项边界测试通过，4 项真实 Stage 按环境变量跳过，BUILD SUCCESS。

## 5. 当前提交与剩余

| 提交 | 内容 |
|---|---|
| `1869225` | 原型演示场景切换、隔离重置、权限边界测试和基线/场景文档 |
| `4dcb0af` | 真实 JavaFX 场景切换验收与截图证据 |

真实 Stage 原型测试：16/16 通过，BUILD SUCCESS。  
R6/R7 的原生导出矩阵增强与调用图工具修订继续保留在工作区，不并入场景提交。  
安全门禁仍需按原任务分别闭环，不能因原型进展而放宽。

## 6. 结论

R8 从 R7 的 BLOCKED 安全基线接管。产品原型已具备八中心能力，本轮先补齐演示场景切换与隔离重置能力；安全门禁仍需按原任务分别闭环，不能因原型进展而放宽。
