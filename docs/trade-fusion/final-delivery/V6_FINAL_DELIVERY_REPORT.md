# V6.0 最终交付报告

- 日期：2026-11-17
- 分支：`feature/trade-fusion-p4-r1-closure`
- 工程/文档提交 HEAD：`5063dbb`（最后产品/证据提交；其后仅文档检查点）
- 候选 sourceCommit：`0eec14bf450272f30236c2aaa1a6135df60d4cfe`
- ZIP：`BillingRC-2.1.0-portable.zip`
- ZIP SHA-256：`468add903ff4d97d1ec5132382f3e542daaf49a17533c9f726532239b99a7823`（206 项）
- 应用 JAR SHA-256：`d247724ed9da4b1fb01c386fe9b530f2d98b8ad09eb6c4cbeaea70913b89bb9e`
- 运行时：Eclipse Temurin 21.0.13+9；Schema v17
- 状态：`ENGINEERING_COMPLETE`（当前授权范围）/ `RELEASE_CANDIDATE_PARTIAL`
- 未自动升级：`FINAL_RELEASE=PENDING_USER_APPROVAL` / `FORMAL_USER_DATA_ACCESS=DISABLED`
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=9153 head=e0d615a5a15cd66bf0d48fab439f4e32dd32213277705773ffc6c2c6960f5467`
- **V6.1 已取代本报告**：最新候选/审计见 `V61_FINAL_DELIVERY_REPORT.md`（ZIP `465a1d77…`）。

## 1. 本轮真正完成的产品变更

### 1.1 恢复安全（V6.0-A）

- 新增持久化恢复状态机 `RestoreState`：PREPARING → STAGED → SWITCH_PENDING →
  SWITCHED → COMMITTED / ROLLED_BACK / RECOVERY_REQUIRED；
- 恢复改为 **先 staging、校验完整性/schema/余额，再切换主库**；原库改名 `.replaced_` 保留；
- 新增启动守卫 `RestoreRecoveryGuard`：
  - 恢复已提交：校验主库后清理状态；
  - 切换中断：staging 有效则完成切换，否则回退 `.replaced_`；
  - **主库缺失但存在 `.replaced_`/staging 时失败关闭，绝不创建空账本**；
- 桌面端恢复后要求重启；启动阻断信息给出保留文件与人工恢复路径；
- 新增 `RestoreRecoveryGuardTest` **8/0/0/0**。

### 1.2 现代工作台正式集成（V6.0-B）

- 正式 `BillingApplication`/`ShellController` 导航新增：
  - **数据集（25）** → `/fxml/datasets.fxml` → `DatasetBrowser`
  - **智能库存** → `/fxml/decision_center.fxml` → `DecisionCenterView`
- 通过 `build-helper` 将既有现代生产类编入正式 JAR（dev 启动/引导类排除）；
- 同一套 `AppServices`/`SecuritySession`/`TradeServices`；无第二身份/权限/数据库；
- 最终 JAR 含 **17 个现代类 + 2 个正式 FXML**；ZIP 冒烟实际打开两个页面（exit 0）；
- 无 SyntheticWorld 回退；无未授权数据源。

### 1.3 25 数据集正式接入（V6.0-C）

- 25 个定义全部可执行/导出；正式上下文测试遍历全部 25 集；
- 数据集页新增 **导出 CSV**，写入 `%LOCALAPPDATA%\Billing\export`（BOM + 全量行）；
- 搜索/多字段排序/分页/汇总/权限/聚合前过滤沿用既有实现；
- 200/201/500/1005 行与导出逐行一致（V4.6/V4.9 证据 + 本轮正式上下文）。

### 1.4 智能库存正式集成（V6.0-D）

- 正式页面可用；参数保持 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`；
- 数据不足/冷启动明确提示；预测回测/WAPE/覆盖率可解释；
- 计算只读；采纳只生成采购**草稿**；无自动下单/付款/调拨；
- A–H 场景 11/0 + 引擎 48。

### 1.5 打印与 Windows（V6.0-F）

- 真实 A4 多页报表经 **Microsoft Print to PDF** 实际打印，输出 5 页 PDF（`build/print-test/v6-report-print.pdf`）；
- 页眉/页脚/页码/续页表头由 `ReportPrintService` 生成并验证；
- 系统真实 150% 缩放；ZIP 冒烟在 100/125/150/175/200% `glass.win.uiScale` 参数下均 exit 0；
- 双部署/备份恢复/损坏拒绝/错误配置/中文空格路径 PASS；
- 真实第二 Windows 用户：用户明确不提供 → `BLOCKED`（未创建账户/未提权）。

### 1.6 素材与许可证（V6.0-H）

- 13 张 PNG 经用户确认 **ChatGPT 为项目生成**；哈希/尺寸/用途逐项核对，未替换；
- `ASSET_PROVENANCE.md` 状态 `USER_CONFIRMED_AI_GENERATED`；
- 最终 LicenseAudit：**37/37 依赖 OK、Temurin OK、13 素材 OK、0 禁止项**；
- 现代内部模块按第一方项目模块审计，不计作第三方。

## 2. 最终候选与验收

| 项目 | 结果 |
|---|---|
| 两次独立构建 | ZIP `468add90…` 两次逐字节一致；JAR `d247724e…` |
| 来源核对 | `RC_PROVENANCE_VERIFIED`（243 哈希 / 0 失败，formalSourceDiff=UNCHANGED） |
| ZIP 载荷启动 | exit 0；Schema v17；主窗口；自动备份；干净关闭 |
| 现代页面冒烟 | DATASETS/INVENTORY_AI 均 exit 0，日志确认 FXML 加载 |
| 双部署/恢复/损坏/坏配置 | `PORTABLE_DEPLOYMENT_VERIFIED` |
| 中文/空格路径 | `PORTABLE_UNICODE_PATH_VERIFIED` |
| 正式全量 | **1342 / 0 / 0 / 23 skip**（2 符号链接需管理员 + 21 窗口用例已单独执行） |
| 真实窗口 GUI | `TradeGuiE2ETest` **21 / 0 / 0 / 0** |
| 现代 reactor | **340 / 0 / 0 / 0** |
| 新增专项 | 恢复守卫 8、现代集成 4、真实打印 1、数据集 CSV 1 |
| OSV | 37 运行时依赖 0 已知漏洞 |
| 安全控制 | BSG controls PASS；G0V2-14 taint PASS；CVE 例外门禁 PASS |
| 许可证 | 37/37 OK；素材 OK；运行时 OK |

## 3. 状态与剩余

- `ENGINEERING_COMPLETE`：A/B/C/D/E/F3/G4/H 的当前授权范围工程完成；
- `RELEASE_CANDIDATE_PARTIAL`：
  - F1 真实第二 Windows 用户 **BLOCKED**；
  - G2 G0-1/Mimosa **BLOCKED**（历史保持，未伪造 PASS）；
  - G1 R7-EXC-001 **PENDING_USER_DECISION**（未启用）；
  - F2 混合多显示器/多 DPI **NOT_VERIFIED**（单屏 150% + 5 档缩放参数通过）；
  - F4 1h/3h 长时 **PARTIAL**（100 轮短时 + 5000 轮扩展压测：0MB 堆增长、线程 5→5；1h/3h 未执行）；
  - F5 磁盘满/恢复全阶段强杀 **NOT_VERIFIED**；
  - C3 10000 行正式 ZIP 压测未单独执行（1005 行已验）。
- `FORMAL_USER_DATA_ACCESS=DISABLED`；`PRODUCTION_FINANCIAL_WRITES=PROHIBITED`；
- `FINAL_RELEASE=PENDING_USER_APPROVAL`；Q9 仍为临时参数。

## 4. 用户仍需决定

- **D** 真实家庭账本接入（建议先只读）；**E** 残余风险接受；
- **B** 有限家庭试点是否启动；
- R7-EXC-001 批准/拒绝/重构；
- G0-1 补偿接受或等待供应商；
- 真实第二 Windows 用户测试（用户已明确不提供 → 保持 BLOCKED）；
- 1h/3h 长时与磁盘满测试是否需要在真实设备补测。

详见 `V6_FINAL_GAP_TABLE.md` 与 `V51_FINAL_USER_DECISION_MATRIX.md`（C/Q7/Q9 状态已更新）。
