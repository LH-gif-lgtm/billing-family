# PROJECT STATUS — Billing × 小管家商贸通融合工程

- 快照时间：2026-11-04 17:53（Asia/Shanghai）
- 分支：`feature/trade-fusion`（基于 `7fabe5ddcb45f673e11b6a4343d8f8e6177c56b2`）
- 产品名：**Billing**（未改名）
- 当前阶段：**P0 接管完成；P1 平台/商贸骨架启动**
- 总体结论：**功能融合尚未完成**；已完成安全接管、旧功能逐项登记、基线测试与第一批可测试领域基础类型。

## 1. 阶段门禁

| 阶段 | 状态 | 真实结果 |
| --- | --- | --- |
| P0 项目接管/保护/需求追踪/基线 | **COMPLETE** | 工作区/Git 审计完成；473 条旧条目登记；保护资产复核；基线失败项已修复；全量 1013/0/0/2 PASS；Mimosa 扫描 0 findings |
| P1 应用平台与数据骨架 | **IN_PROGRESS** | 金额/数量/单价、单据类型/子类、权限模块/操作、业务事件 ID 已有代码与单测；`biz_*` schema/幂等/审计未建 |
| P2 商贸主数据/单据/库存/往来/资金 | NOT_STARTED | 无业务表、无开单、无库存流水 |
| P3 复式会计/成本/期间 | NOT_STARTED | 无科目/凭证/总账/成本引擎 |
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
- 根 `backup/` 6 文件、`logs/` 29 文件、`config/` 1 文件未动；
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
- 当前全部 `implementation_status=NOT_STARTED`（这是事实，不是保守说法）。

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

## 3. P1 第一批真实代码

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

## 4. 明确未完成

- 没有 `biz_*` 数据库表；
- 没有采购/销售/库存/应收/收款业务服务；
- 没有复式会计/凭证/总账/成本引擎；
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
| 商贸 schema 尚未评审 | 高 | 先写 ADR-0002/0003，再建 V3；不在 P0 抢建空表 |
| 功能量巨大，易用“文档完成”冒充项目完成 | 高 | 每阶段只报真实代码/测试；未实现明确写 NOT_STARTED |
| 旧 23 账套/网店模块范围未确认 | 中 | OPEN_ISSUES；默认不迁移/不做联机假报 |

## 6. 回滚点

- Git 基线：`7fabe5ddcb45f673e11b6a4343d8f8e6177c56b2`；
- 新分支：`feature/trade-fusion`；
- 本阶段不改变数据库 schema、不改变正式发行目录；
- 如需回滚：删除本地分支或 `git reset --hard 7fabe5d` 仅影响源码/文档，不触碰受保护资产；
  但不得在未确认时执行，以免丢失本轮未提交工作。

## 7. 下一阶段

1. 归档 P0 全量测试最终结果与证据；
2. 评审并落地 `biz_*` schema 第一版（主数据 + 单据头/行 + 库存流水 + 往来 + 资金最小集）；
3. 建业务事件/幂等/审计持久化；
4. 实现 P2 纵向切片：货品 → 采购 → 入库 → 销售 → 出库 → 库存 → 应收 → 收款；
5. 用 25 库对账基线做迁移 staging；
6. 每个切片报告真实测试、对账差异、风险与回滚点。
