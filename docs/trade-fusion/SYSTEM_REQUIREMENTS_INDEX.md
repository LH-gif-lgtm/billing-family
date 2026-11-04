# SYSTEM REQUIREMENTS INDEX — 主提示词 T1.x 追踪

- 日期：2026-11-04
- 来源：用户批准的《Billing × 小管家商贸通：全量融合重构工程主提示词 V1.0》
- 说明：本表是主提示词系统级要求的**执行追踪**，不替代逐项旧功能登记（见 `LEGACY_ASSET_REGISTER.csv`）。
- 状态：`NOT_STARTED` / `IN_PROGRESS` / `TESTED` / `ACCEPTED` / `BLOCKED`

| ID | 系统级要求 | 当前实现 | 验收证据 | 状态 |
| --- | --- | --- | --- | --- |
| T1.1 | 单机离线 Windows 桌面，统一安装/入口/身份/权限/审计 | 现有 Billing 2.1.0 app-image + JavaFX/SQLite；Windows 用户隔离已验收 | `docs/personal-release/`、`docs/windows-user-isolation-remediation/` | ACCEPTED（家庭版范围） |
| T1.2 | 完整保留 Billing 家庭财务功能与安全 | 家庭账本/预算/固定账单/报表/导入导出/备份/PIN/隐私授权均在 | 1013 项全量测试（993 既有 + 20 新增） | ACCEPTED（家庭版范围） |
| T1.3 | 商贸 ERP/进销存：主数据、17 类单据、采购销售库存往来资金闭环 | V4/V5/V6 已打通采购收货→入库→销售出库→应收→收款核销；应付/订单/其余单据未完成 | `P2_CORE_TEST_REPORT.md`、`TradeBusinessFlowTest` | IN_PROGRESS（核心切片） |
| T1.4 | 商贸完整财务会计：复式记账、凭证、总账、试算、资产负债表/利润表/现金流量表、税务、成本 | 未开始 | 无 | NOT_STARTED |
| T1.5 | 专业报表/报表设计器（114 样式 + 14 `.apt` + 20 布局） | 旧目录已登记；公式/布局 BLOCKED | `LEGACY_ASSET_REGISTER.csv` | BLOCKED（公式） |
| T1.6 | 迁移/导入导出：25 库迁移、34 Excel 模板、可核对可回退 | 迁移映射草案已有；ETL 未实现 | `LEGACY_DATA_MIGRATION_MAPPING.md` | NOT_STARTED |
| T1.7 | 现代经营分析（智能中心） | 家庭版智能分析已有；商贸未接 | `docs/phase4/` 现有测试 | IN_PROGRESS（仅家庭） |
| T1.8 | 统一身份/权限/审计；操作员顺序使用 | 家庭身份/审计已有；商贸操作员表/权限 Service/审计已建；无商贸 UI 操作员管理 | `V2__family_security.sql`、`TradeBusinessFlowTest`、`TradeAuditServiceTest` | IN_PROGRESS |
| T1.9 | 家庭/商贸独立核算、授权、资金域；跨域往来双侧关联/审批/审计/恢复 | ADR-0001/0002/0004 已定边界；V3 无跨域外键；跨域资金未实现 | ADR 文档、`TradeSchemaV3Test` | NOT_STARTED（仅边界） |
| T1.10 | 多仓库、部门、员工、应用操作员 | 旧数据仅 1 仓库；员工 0 行；商贸表未建 | `LEGACY_BUSINESS_RULES.md` | NOT_STARTED |
| T1.11 | 全离线核心可用；网店/快递/税务联机为可选，离线不假报成功 | 现有 Billing 离线硬约束/架构测试有效 | `ArchitectureTest` T-Arch-05 | ACCEPTED（家庭版范围） |
| T1.12 | Windows 安装/升级/卸载/备份恢复/打印/灾难恢复 | 家庭版 app-image/备份恢复/打印已有；商贸与安装器未做 | `docs/personal-release/`、P6 未开始 | IN_PROGRESS |

## 1. 验收口径

- **ACCEPTED**：有可复现测试/验收证据，且范围明确；不把“家庭版已验收”外推到商贸。
- **TESTED**：有自动化测试，但尚未完成业务验收。
- **IN_PROGRESS**：已有真实代码/设计，但功能不完整。
- **BLOCKED**：缺少外部证据（旧 UI/报表公式/Access 查询），不是开发偷懒。
- **NOT_STARTED**：没有实现，不得在报告中写成“已完成”。

## 2. 与旧功能登记的关系

| 层级 | 文件 | 用途 |
| --- | --- | --- |
| 系统级 | 本文件 T1.1–T1.12 | 产品/架构级要求 |
| 功能级 | `LEGACY_COVERAGE_MATRIX.md` | 13 个业务域 |
| 条目级 | `LEGACY_ASSET_REGISTER.csv` | 473 个旧条目逐一追踪 |

## 3. 下一步门禁

1. T1.3 的 P2 核心切片已跑通；应付/订单拆分/其余单据类型仍是后续门禁，不得宣称完整 ERP。
2. T1.4 进入 P3 前，必须先确定会计科目/期间/税务政策（OI-010），不得硬编码猜测。
3. T1.5 的 114 报表在取得黄金样本前只能做通用查询引擎，不得宣称“114 报表已复刻”。
4. T1.6 的迁移必须先跑 staging + 对账，再允许写入正式候选库。
5. T1.9 的跨域桥接必须先有双侧授权与审计测试，不能先做“管理员直通”。
