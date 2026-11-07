# PROJECT STATUS — Billing × 小管家商贸通融合工程

- 快照时间：2026-11-05（Asia/Shanghai）
- 分支：`feature/trade-fusion`（P2 起点 `fee6505`）
- 产品名：**Billing**（未改名）
- 当前阶段：**P3-FINAL F1-F4 代码门禁通过；F5 黄金样本已开始；P3 整体验收仍未通过**
- 总体结论：**融合工程未完成**；schema v12 / 82 表；凭证生命周期、职责分离、手工/调整凭证、成本替代更正、政策边界已实现；正式准则/税务/历史成本/法定报表/旧系统 ETL/UI/正式发行仍未完成。

## 1. 阶段门禁

| 阶段 | 状态 | 真实结果 |
| --- | --- | --- |
| P0 项目接管/保护/需求追踪/基线 | **COMPLETE** | 工作区/Git 审计完成；473 条旧条目登记；保护资产复核；基线失败项已修复；全量 1013/0/0/2 PASS；Mimosa 扫描 0 findings |
| P1 应用平台与数据骨架 | **P1-V3 COMPLETE** | V3 迁移（14 表/总 34 表）、主数据 Repository、SQLite 幂等、业务事件/审计、备份并发修复；全量 1046/0/0/2 PASS |
| P2 商贸主数据/单据/库存/往来/资金 | **P2-R-FINAL F1/F2/F3 PASS** | V4-V7 核心；F1 盘点/调拨/领料；F2 预收预付/供应商退款/冲正/抵销/内部转账；F3 逐行会计事件与 P3 准入；全量 1096/0/0/2 PASS；P3 未开始 |
| P3 复式会计/成本/期间 | **IN_PROGRESS（F1-F4 PASS；F5 已开始；整体未验收）** | V8-V12：非单据事件、成本引擎、科目/凭证/总账、凭证生命周期/职责分离、手工/调整凭证、FIFO 替代成本、政策边界；全量 1125/0/0/2 PASS；正式政策/税务/历史成本/法定报表仍阻断 |
| P4 旧系统兼容与迁移 | NOT_STARTED | 映射草案与对账基线已有；ETL 未实现 |
| P5 现代 UI/报表设计器/智能中心 | NOT_STARTED | 商贸页面/报表引擎未做 |
| P6 Windows 交付/灾难恢复 | NOT_STARTED | 沿用家庭版 app-image；商贸安装/升级未做 |

## 2. P0 已完成事项

### 2.1 工作区与 Git

- 当前分支从 `security/windows-user-isolation-v1` 的 `7fabe5d` 切出；
- 切分支前 `git diff` 为 0（无已跟踪源码/文档改动）；
- 未跟踪项：`billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`；
- 未执行 `push`、未改远程、未 reset/rebase/clean；
- 未发现 `billing(1).zip`（当前根目录不存在该文件）。

### 2.2 受保护资产

详见 `PROTECTED_ASSETS.md`：

- `release-personal/Billing/` 188 文件，关键哈希与清理基线一致；
- `dist/Billing/` 213 文件、`dist/Billing.pre-final-20261101/` 214 文件，未动；
- 根 `data/billing.db` 哈希 `c00d9065…a9d5ae` 与清理前一致；4 笔账单；
- 根 `backup/` 6 文件、`config/` 1 文件未动；根 `logs/` 在 P1-V3 测试中发生已记录变化（P0 时 29 → 31 文件，见 `PROTECTED_ASSETS.md` 第 5 节）；
- 旧系统原始 112 文件：**112/112 SHA-256 一致，0 bad，0 missing**；
- 旧工作副本与 clean 分析副本保持分离。

### 2.3 旧功能逐项登记

- `LEGACY_ASSET_REGISTER.csv`：**473 条**；
  - 17 类单据（含 1 个期初伪类型）；
  - 32 条子类记录（31 个业务子类 + 1 个期初伪子类）；
  - 148 项权限；
  - 114 个报表；
  - 14 个 `.apt`；
  - 20 个布局文件；
  - 34 个 Excel 模板；
  - 94 个旧窗体。
- 每项有 `asset_id`、旧 ID、名称、证据源、证据等级、实现状态、目标模块；
- 当前 467 条 `NOT_STARTED`、6 条采购/销售收货退货 `IN_PROGRESS`、0 条 `ACCEPTED`；

### 2.4 基线测试

首次 `mvn -B clean verify`：

- **993 tests, 0 failures, 1 error, 2 skipped → BUILD FAILURE**；
- 失败：`PersonalReleaseAcceptanceTest.openPersonalLedger`，报“该成员已经完成登录凭据设置”；
- 根因：该测试默认直接打开真实 `%LOCALAPPDATA%\Billing`，当真实 PIN 与硬编码值不同时，
  登录失败后误走“首次设置凭据”，触发该错误；
- 修复：默认使用 JUnit 临时 LOCALAPPDATA；真实用户根验收必须显式设置
  `BILLING_ACCEPTANCE_REAL_USER=1` + `BILLING_ACCEPTANCE_PIN`；
- 隔离重跑该测试：**1/1 PASS**；
- 全量重跑：**1013 tests, 0 failures, 0 errors, 2 skipped → BUILD SUCCESS**（3 分 32 秒）；
- 全量过程中还暴露并修复了备份并发缺陷：`VACUUM INTO` 改在独立短连接执行，
  避免另一线程未提交事务导致 `cannot VACUUM from within a transaction`；
- `target/billing.jar` SHA-256：`5620e17854d19ca5af4aea8874e149c9011f478ad23bc1804d792d7c98169ebc`；
- 详见 `BASELINE_TEST_REPORT.md`。

### 2.5 真实账本影响说明

首次基线测试因上述旧测试设计，曾打开真实 `%LOCALAPPDATA%\Billing\data\billing.db`。
事后只读检查：

```text
PRAGMA quick_check = ok
txn = 4
account = 1
schema_version = 2
owner_sid / database_uuid 未变
```

未发现逻辑数据变化；但不能声称“文件字节绝对未变”（SQLite 打开/关闭可能触发 WAL 检查点）。
该风险已通过测试隔离修复；后续默认测试不再打开真实用户根。详见 OI-021。

### 2.6 安全扫描

- Mimosa 扫描（提交 `561fd68` 后，depth=normal）：**findings 0**，依赖风险 **0 个受影响包**；
- scanId：`scan-2026-11-04T10-08-07.640Z-cf5eba63fd60`；
- seal：`sha256:61c54c6cf4b4431753195f5def60bb09db924f6dcc6f9d879dff43d008e1e9ff`；
- 证据：`evidence/MIMOSA_SCAN.txt`；
- 0 findings 只代表本次扫描范围，不等于“项目绝对安全”。

## 3. P0 基础类型与 P1-V3 交付

| 文件 | 作用 | 测试 |
| --- | --- | --- |
| `trade/domain/TradeAmount.java` | 商贸金额，2 位小数，signed，整数分 | `TradeValueTypesTest` |
| `trade/domain/Quantity.java` | 数量，4 位小数，signed | 同上 |
| `trade/domain/UnitPrice.java` | 单价，6 位小数，非负；显式舍入乘法 | 同上 |
| `trade/domain/TradeDocumentType.java` | 17 类单据稳定映射 | `TradeDocumentCatalogTest` |
| `trade/domain/TradeDocumentSubtype.java` | 32 条子类（31 业务 + 1 伪） | 同上 |
| `trade/domain/TradeDocumentStatus.java` | 旧 0/1 状态映射（推断） | 同上 |
| `trade/security/TradeOperation.java` | 旧 12 操作位 | 同上 |
| `trade/security/TradeModule.java` | 旧 15 模块组 | 同上 |
| `platform/event/BusinessEventId.java` | 业务事件 UUID | `BusinessEventIdTest` |
| `platform/error/ErrorCategory.java` | 稳定错误分类 | `ErrorClassifierTest` |
| `platform/error/ErrorClassifier.java` | 现有异常 → 错误分类 | 同上 |
| `platform/idempotency/IdempotencyKey.java` | 幂等键校验 | `IdempotencyKeyTest` |
| `platform/idempotency/IdempotencyRecord.java` | 幂等登记记录 | 同上 |
| `platform/idempotency/IdempotencyStore.java` | 持久化接口（V3 实现） | 键/记录校验测试 |

测试结果（定向）：

```text
ArchitectureTest              10/10 PASS
ErrorClassifierTest            2/2  PASS
BusinessEventIdTest            2/2  PASS
IdempotencyKeyTest             3/3  PASS
TradeDocumentCatalogTest       5/5  PASS
TradeValueTypesTest            8/8  PASS
合计                          30/30 PASS
```

### 3.1 P1-V3 实际交付

- **V3 迁移**：`V3__trade_foundation.sql`，14 张新表，schema 从 2 升到 3，总表 34；
- 主数据：单一经营主体、仓库、单位/固定换算、商品/SKU/条码、往来单位及角色、商贸资金账户；
- 幂等：`platform_idempotency` + `SqliteIdempotencyStore` + `IdempotencyService`（同事务、重启可识别、并发只执行一次）；
- 审计：`biz_business_event` + `biz_audit_event` + `TradeAuditService`（敏感键拒绝）；
- 最小主数据服务：`TradeMasterDataService` 把“仓库写入 + 事件 + 审计”放在同一事务；
- 备份：`DbSnapshot` 不再复用写连接执行 checkpoint，`VACUUM INTO` 使用独立短连接；
- UI 稳定性：`DashboardController`/`TxnListController` 在初始化时捕获 `AppServices`，避免后台任务读取新的全局上下文；
- 测试：`P1_V3_TEST_REPORT.md`；全量 **1046/0/0/2 PASS**（3 分 44 秒）；
- 安全扫描（最终）：Mimosa **0 findings / 0 依赖风险**；
  scanId `scan-2026-11-04T11-29-44.390Z-bf55b5095cda`，
  seal `sha256:ccf47dd7b3f1663a4d3378ce5ff10be3f684a49c6fb37298374aaa0b96d09dbb`；
  0 findings 不等于项目绝对安全。

### 3.2 明确不是已完成

- 没有采购/销售/库存流水/应收/收款业务；
- 没有复式会计/凭证/总账/成本引擎；
- 没有旧 Access ETL、114 报表、34 模板、20 布局；
- 没有商贸 UI；
- 商贸操作员/权限未建；
- 473 条旧资产：6 条 `IN_PROGRESS`，467 条 `NOT_STARTED`，0 条 `ACCEPTED`。

### 3.3 P2 核心纵向切片

- V4：16 张表（总 50），单据/行/状态历史/关联、操作员权限、期间、编号、库存流水/结存、待成本/待制证、应收/收款/核销/资金流水；
- 状态机：DRAFT→SUBMITTED→APPROVED→POSTED→VOIDED；
- 采购收货：审核后入库、库存增加、待成本/待制证、事件/审计、幂等；
- 销售出库：库存减少、负库存拒绝、应收形成、待成本；
- 退货：采购/销售退货按来源行累计上限，销售退货（未收款）冲减应收；
- 撤销：采购库存回退；已收款销售撤销拒绝；
- 收款：独立收款单 + 资金流水；
- 核销：部分核销、一笔收款多应收、多笔收款一应收、未分配收款、超额/重复拦截；
- 全量：**1057/0/0/2 PASS**（3 分 44 秒）；
- 详见 `P2_CORE_TEST_REPORT.md`。

### 3.4 P2-R 已补强

- 应付、供应商付款、付款核销（部分/全额、一对一/多对一）；
- 销售退货退款义务、部分/全额退款、退款资金 OUT；
- 采购撤销同步撤销未付款应付；采购退货调整应付；
- 库存/应收/应付反向关系与退款分离；
- 事件契约字段（payload_version/source/cost_status/journal_status/event_payload）；
- 采购/销售订单与部分收货/发货、订单关闭；
- 仓库调拨（来源 OUT + 目标 IN，数量守恒）及撤销；
- 盘点（账面快照/实盘/差异/过期检测）、盘盈盘亏；
- 领料出库/撤销；其他收发货/报损通过统一过账。

### 3.5 P2-R 仍明确未完成

- 17 类单据中只有采购/销售及退货子类型可过账；
- 预付款/预收款自动分配到未来单据；
- 人工应收应付抵销；
- 付款撤销/冲正、退款撤销、已付款采购退货退款；
- 成本/FIFO/移动加权/毛利、正式会计凭证未实现；
- 调价、报损报溢独立单据、盘点审核人字段未完成；
- 调拨成本池规则未完成；
- 商贸 UI/报表/迁移/安装交付未实现；
- 473 条旧资产：6 条 `IN_PROGRESS`，467 条 `NOT_STARTED`，0 条 `ACCEPTED`。

## 4. 明确未完成

- 没有调价、报损报溢独立单据；
- 没有预收/预付自动分配与人工应收应付抵销；
- 没有付款撤销/退款撤销/已付款采购退货退款；
- 盘点/调拨/领料已接入；调价/报损报溢独立单据未完成；
- 没有复式会计/凭证/总账/成本引擎；仅有待成本/待制证记录；
- 没有旧 Access ETL；
- 没有商贸 UI/报表设计器；
- 没有 114 报表公式、14 `.apt` 内容、20 布局解码；
- 没有 Windows 安装器/升级/卸载/商贸备份策略；
- 没有把旧系统 148 权限还原成角色矩阵。

## 5. 当前风险

| 风险 | 级别 | 处理 |
| --- | --- | --- |
| 旧报表公式/成本口径缺失 | 高 | 登记 BLOCKED；需黄金样本/客户确认；不猜公式 |
| 真实账本曾被旧测试打开 | 中 | 已隔离测试；只读 quick_check 通过；后续复核 |
| P1-V3 测试曾写项目根 `logs/` | 中 | 已记录哈希变化；Surefire 已改到 `target/test-logs`；旧日志内容无法证明未变 |
| P2-R 的盘点与 R5 资金扩展未完成 | 高 | 登记 OPEN；不把核心切片写成 P2-R 整体完成 |
| 成本/正式会计未实现 | 高 | P3 前保持 PENDING；不生成假凭证 |
| 功能量巨大，易用“文档完成”冒充项目完成 | 高 | 每阶段只报真实代码/测试；未实现明确写 NOT_STARTED |
| 旧 23 账套/网店模块范围未确认 | 中 | OPEN_ISSUES；默认不迁移/不做联机假报 |

## 6. 回滚点

- Git 基线：`4cc2d25`（P2-R 开始前）；
- 新分支：`feature/trade-fusion`；
- V3/V4/V5 迁移可通过迁移前自动备份恢复；回滚代码可回到 `4cc2d25`；
- 本阶段不改正式发行目录；`dist/`、`release-personal/` 关键哈希未变；
- 根 `logs/` 有已记录测试写入变化，不能按“完全未动”回滚/覆盖；
- 如需回滚源码：仅影响本地分支；不得在未确认时执行 `git reset --hard`。

## 7. 下一阶段

1. 补齐 R3：采购/销售订单、部分收货/发货、订单关闭；
2. 补齐 R4：调拨/盘点/报损/领料/调价与资金内部转账；
3. 预收/预付自动分配、人工应收应付抵销、付款/退款撤销；
4. P3 成本引擎（移动加权/FIFO）与正式会计凭证/总账/期间；
5. 用 25 库对账基线做 staging ETL；
6. 商贸 UI/报表设计器/迁移导入。

## P4-R1 更新（2026-11-07）

- 分支：`feature/trade-fusion-p4-ui`
- 身份绑定：`TradeIdentityService` + 工作台“绑定当前身份”按钮
- 基础资料：单位/商品/SKU/供应商/资金账户创建服务
- 新增测试：6（身份 4 + 主数据 2）
- 全量：1131 / 0 / 0 / 2
- 未完成：基础资料写表单、采购订单/审核/入库 UI、GUI E2E
- P4-R1 状态：PARTIAL / PURCHASE GUI BLOCKED

## P4-R1-CLOSURE 更新（2026-11-07）

- V13：identity 唯一索引 + 订单提交/审核留痕
- 审核职责分离：服务层测试通过
- 全量：1132 / 0 / 0 / 2
- 基础资料/采购/入库 GUI：未实现
- P4-R1-CLOSURE：PARTIAL / PURCHASE GUI BLOCKED
