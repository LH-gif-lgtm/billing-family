# P3-A 会计政策、事件完整性与成本架构审查

- 日期：2026-11-05
- 起点：`4ec810b` / schema v7 / 66 表 / 1096 tests
- 本阶段：P3-A（设计审查 + 非单据业务事件落地）
- 结论：**P3-A 门禁通过**；正式法定会计政策、税务、历史成本和报表公式仍为 `BLOCKED`，只能用明确标记的 `TEST_POLICY` 推进 P3-B/P3-C 通用引擎，不能宣称合规。

## 1. 会计政策登记

| 项目 | 当前状态 | 本阶段处理 |
| --- | --- | --- |
| 适用地区/会计准则 | **BLOCKED**：用户未确认 | 不选择、不宣称任何准则；通用复式引擎仅按 `TEST_POLICY` |
| 科目体系/版本 | **BLOCKED**：无客户科目表 | P3-C 建 `TEST_CHART_V1`；正式科目待确认 |
| 记账本位币 | 暂定 CNY（`TEST_POLICY`） | 现有单据/资金账户均为 CNY；多币种未实现 |
| 会计年度/期间 | 暂定自然年 + 自然月（`TEST_POLICY`） | 复用 `biz_period`；期间关闭/反结账规则待 P3-D |
| 收入确认 | 暂定销售单过账时（`TEST_POLICY`） | 收款/退款/转账不得再次确认收入 |
| 采购/库存确认 | 暂定采购收货过账时（`TEST_POLICY`） | 采购成本按行金额；税不拆分 |
| 应收/应付 | 单据过账形成；收付款只核销（`TEST_POLICY`） | 已有 F2 实现 |
| 预收/预付 | 收付款未分配余额；后续核销（`TEST_POLICY`） | 已有 F2 实现；自动匹配未实现 |
| 退款 | 冲减原往来/退款义务，不计收入（`TEST_POLICY`） | 已有 F2 实现 |
| 抵销 | 只调 AR/AP，不产生资金流水（`TEST_POLICY`） | 已有 F2 实现 |
| 税种/税率/税额精度 | **BLOCKED**：无税务政策 | 不计算税；单据行金额视为含税/未税未区分，禁止用于申报 |
| 期初余额/历史转换 | **BLOCKED**：无历史成本证据 | 不导入、不伪造期初；真实数据不可逆结转禁止 |
| 财务报表公式 | **BLOCKED**：无准则/客户模板 | P3-E 只做通用校验报表，不宣称法定报表 |

`TEST_POLICY` 只用于开发和测试；任何正式账套启用前必须由用户/会计确认并形成版本化政策。

## 2. 库存成本政策（TEST_POLICY v1）

| 项 | 决定 | 理由/边界 |
| --- | --- | --- |
| 成本池范围 | **按 SKU + 仓库** | 与 `biz_stock_balance` 同粒度，调拨可估值；跨仓统一成本待确认 |
| 默认算法 | 移动加权平均（MAVG） | 采购/销售最常见；FIFO 按 SKU 配置启用 |
| FIFO 粒度 | SKU + 仓库成本层，不使用物理批次号 | 物理批次不等于成本层 |
| 算法版本 | `algorithm_version=1`，成本分录固化算法/版本 | 变更不覆盖历史 |
| 采购入库成本 | 行金额（2 位小数），不拆税 | 税务 BLOCKED |
| 采购退货成本 | 来源采购行成本；按数量比例，余差归最后一次 | 可追溯原成本 |
| 销售出库成本 | MAVG 当前均价 / FIFO 顺序耗层 | 成本分录记录来源层 |
| 销售退货成本 | 来源销售成本分录；MAVG 加回池 / FIFO 新建退货层 | 不用当前售价 |
| 调拨成本 | 源仓出库成本 = 目标仓入库成本 | 同价调拨；异价调拨后置 |
| 盘盈/其他入库 | 当前 MAVG；无成本池时取最近成本层；仍无则阻断 | 不凭空造 0 成本 |
| 盘亏/报损/领料 | 当前 MAVG / FIFO 耗层 | 与库存数量同事务 |
| 成本调整 | 独立调整记录，增加/减少池金额，保留原因/事件 | 需期间 OPEN |
| 舍入 | HALF_UP；金额到分；单价 6 位小数；余差归最后耗层/最后一次出库 | 数量与金额双核对 |
| 零数量剩余金额 | 必须归零；否则成本异常阻断 | 防止池残留 |
| 期间 | 单据日期期间必须 OPEN | 已关闭期间禁止成本调整 |
| 算法切换 | 有库存/成本分录时禁止切换；需专门重算/版本迁移 | 防止无痕覆盖 |

上述均为 `TEST_POLICY`，不是客户确认的正式成本政策。

## 3. 事件完整性审查

### 3.1 已有单据行事件（`biz_accounting_event`）

| 业务 | 事件来源 | 状态 |
| --- | --- | --- |
| 采购收货/退货 | 单据行 `.line` | 已实现 |
| 销售/销售退货 | 单据行 `.line` | 已实现 |
| 调拨/调拨撤销 | 单据行 `.line` / `.reversal` | 已实现 |
| 盘点、报损、领料、其他收发货 | 单据行 `.line` | 已实现 |
| 单据撤销 | 逐行 `.reversal` | 已实现 |

### 3.2 非单据业务事件（V8 `biz_accounting_operation_event`）

| 业务 | `source_type` | `event_type` | 状态 |
| --- | --- | --- | --- |
| 收款 | `PAYMENT` | `FUND_RECEIPT` | 已实现 |
| 付款 | `DISBURSEMENT` | `FUND_DISBURSEMENT` | 已实现 |
| 收款核销 | `SETTLEMENT_ALLOCATION` | `RECEIVABLE_ALLOCATION` | 已实现 |
| 付款核销 | `PAYABLE_ALLOCATION` | `PAYABLE_ALLOCATION` | 已实现 |
| 核销冲回 | `SETTLEMENT_ALLOCATION` / `PAYABLE_ALLOCATION` | `*_REVERSAL` | 已实现 |
| 退款执行 | `REFUND_LEDGER` | `REFUND_EXECUTED` | 已实现 |
| 退款冲正 | `REVERSAL` | `REFUND_REVERSAL` | 已实现 |
| 收付款冲正 | `REVERSAL` | `FUND_REVERSAL_RECEIPT/DISBURSEMENT` | 已实现 |
| 人工抵销 | `OFFSET` | `AR_AP_OFFSET` | 已实现 |
| 内部转账 | `FUND_TRANSFER` | `INTERNAL_FUND_TRANSFER` | 已实现 |
| 成本结转 | 由 P3-B `biz_cost_entry` 承载 | 待 P3-B | 未实现 |
| 凭证 | 由 P3-C `biz_voucher` 承载 | 待 P3-C | 未实现 |

事件唯一键：

- 单据事件：`(document_id, document_line_id, event_type, payload_version)`；
- 非单据事件：`(source_type, source_id, event_type, payload_version)`。

不同粒度明确分离，不强迫资金业务伪造单据行。

### 3.3 事件状态

- 资金/往来事件：`cost_status=NOT_APPLICABLE`、`journal_status=PENDING`；
- 单据行事件：`cost_status=PENDING`、`journal_status=PENDING`；
- 成本引擎完成后才允许把 `cost_status` 置 READY/FAILED；
- P3-C 制证完成后才允许把 `journal_status` 置 READY/FAILED；
- 当前没有任何事件被置 READY，不把“待制证”冒充“已入账”。

## 4. 历史事件补建设计（未实施）

目标：对 V8 之前已存在的业务事实补建事件，但不伪造成本/凭证。

计划：

1. `biz_event_backfill_batch`：批次 ID、范围、策略版本、开始/结束、状态、操作员、摘要；
2. 对 `biz_document.status='POSTED'` 且无 `.line` 事件的单据，按行补建；
3. 对已有收付款/核销/退款/抵销/转账但无 operation event 的记录，按业务表补建，parent_event 使用当时 `business_event_id`；
4. 唯一键阻止重复补建；批次记录逐表计数；
5. 无法恢复 parent event 的记录写入 `legacy_missing_parent` 证据，不伪造；
6. 补建只写事件，不生成成本/凭证；成本/凭证由 P3-B/C 再消费；
7. 失败整批回滚，可重试；不修改原业务发生时间；
8. 补建完成后核对事件数 = 业务事实数，差异报警。

当前未实施原因：尚无生产商贸数据；V8 上线前已过账单据撤销会被拒绝（OI-049），需在 P4 迁移演练时补建。

## 5. 成本引擎架构（P3-B）

新增表（计划）：

- `biz_cost_pool`：SKU+仓库 MAVG 池（数量、金额、算法、版本）；
- `biz_cost_layer`：FIFO 成本层（原始/剩余数量、原始/剩余金额、来源单据/行、顺序）；
- `biz_cost_entry`：每行成本结果（方向、数量、金额、单价、算法/版本、来源层、事件）；
- `biz_cost_config`：SKU 成本算法；
- `biz_cost_adjustment`：显式成本调整（原因、金额、操作员、事件）。

过账顺序（目标）：

1. 库存数量写入；
2. 成本引擎计算/写 `biz_cost_entry` 与池/层；
3. AR/AP/退款等业务后果；
4. 单据/会计事件；
5. 任一失败整体回滚，禁止“库存已动、成本缺失”。

## 6. 阻断项

| ID | 阻断项 | 影响 | 解除条件 |
| --- | --- | --- | --- |
| P3-BLK-01 | 适用地区/会计准则未确认 | 不能出法定报表/税务处理 | 用户/会计书面确认 |
| P3-BLK-02 | 正式科目表/版本未确认 | 不能定稿凭证科目 | 客户科目表 + 版本 |
| P3-BLK-03 | 税率/税额/发票规则未确认 | 不能算税、不能申报 | 税务政策/发票规则 |
| P3-BLK-04 | 历史库存成本缺失 | 不能对真实期初做不可逆结转 | 旧系统成本证据/客户确认 |
| P3-BLK-05 | 期初余额/历史转换规则未确认 | 不能迁移真实账套 | 迁移方案 + 对账 |
| P3-BLK-06 | 报表公式/格式无黄金样本 | 不能宣称法定报表 | 旧报表样本/准则模板 |
| P3-BLK-07 | 成本池仓库范围未获客户确认 | 跨仓成本可能不符合客户口径 | 客户确认；当前 TEST_POLICY=仓库 |
| P3-BLK-08 | 算法切换/重算规则未确认 | 历史成本可能被错误重算 | 版本化重算方案 + 审批 |

在这些阻断项解除前：

- 不使用真实经营数据做不可逆成本结转/期间结账；
- 不宣称法定合规；
- 所有测试只使用隔离临时库。

## 7. P3-A 门禁结果

- 会计政策矩阵已登记，未知项明确 `BLOCKED`；
- 成本架构和 TEST_POLICY 已登记；
- 非单据业务事件表 V8 + 事件服务 + 收付款/核销/退款/抵销/转账/冲正发射已实现；
- 事件完整性与历史补建设计已登记；
- 定向测试：`TradeAccountingOperationEventTest` 4/4，现有 F2/F3/schema 回归通过；
- 下一阶段允许进入 **P3-B 成本引擎**，仍限定 `TEST_POLICY` 与隔离库。
