# P3C-P1 旧 Access 数据库完整只读审计

- 执行日期：2026-11-06
- 方式：原始文件只读哈希；临时目录独立副本（25.mdb）只读 ODBC/ADO 查询；数据库密码仅内存/临时进程使用，不落盘、不写入本报告/日志/Git。
- 结论：**PARTIAL**。25 账套结构与主要经营数据已恢复；23/XGJMini/AccSet 只完成结构/行数审计；17 类单据中仅采购/销售有实际发生证据，其余类型仍缺实际样本。

## 1. 数据源识别

| 来源 | 路径 | 大小 | SHA-256 | 识别 |
|---|---|---:|---|---|
| 25 账套 | `DATA/25/25.mdb` | 12,197,888 | `8f13110db8975f77ab55f4a7b321a181e16bd4fdd1bc0c998ea4885e23a0a8a4` | Jet4，数据库密码；当前主营账套 |
| 23 账套 | `DATA/23/23.mdb` | 12,255,232 | `7e7ccb17fc30fd312bf1fadf6173740ff57b9c738e18d46e49fc33a5a9340bdd` | 历史/归档账套（按文件名，实际用途未确认） |
| AccSet | `DATA/AccSet.mdb` | 102,400 | `05e0b8b63f5e319478dc6df9a7776ab5f36e89bce0bf3ee9d648e72afa14996e` | 账套管理配置 |
| XGJMini（运行） | `DATA/XGJMini/XGJMini.mdb` | 10,129,408 | `072d71a948d0b6247cf03fc26ffd4ba8edb53fafdc1a7448365e03a19840597b` | 演示/轻量数据（用途未确认） |
| Sample | `DefaultData/Sample.mdb` | 10,129,408 | `22c848434fd5980e6725bc9d63671ee90d73fe77b8c43ec9ca77e685fbe91f8b` | 模板/示例 |
| Default XGJMini | `DefaultData/XGJMini.mdb` | 9,961,472 | `aa2daef6dee3091ee3914c6562345e5742984b0bf887fbbb06675c104aac80fc` | 模板/示例 |

- 另有 19 个 `BackUpData/*.mjp` 数据备份（23/25/XGJMini），以及 `ToLayout`、`ScriptFileName` 下的布局/脚本 `.mjp`；未把布局文件计入数据库备份。
- 分析副本：`legacy-re/database-analysis/clean-copies/25.mdb`、`23.mdb` 与原件哈希不同（副本经过 Access 读取/清理），**不能把副本哈希当成原件哈希**。

## 2. 元数据规模

| 来源 | 表 | 字段 | 索引 | 行数合计 |
|---|---:|---:|---:|---:|
| 25 | 94 | 1088 | 495 | 12,060 |
| 23 | 94 | 1088 | 495 | 11,924 |
| XGJMini | 96 | 1104 | 497 | 4,826 |
| AccSet | 2 | 14 | 3 | 3 |

25 账套主要表：

| 表 | 行数 | 业务含义 |
|---|---:|---|
| `p_purchase` | 541 | 采购单头 |
| `p_purchasepart` | 702 | 采购货品行 |
| `s_sale` | 708 | 销售单头 |
| `s_salepart` | 941 | 销售货品行 |
| `bill_money` | 573 | 资金流水 |
| `a_charge` | 469 | 收款/费用 |
| `bill_goods` | 1,642 | 库存/成本变动 |
| `B_Client` | 106 | 往来单位 |
| `B_goods` | 44 | 商品 |
| `B_FNAccounts` | 4 | 资金账户 |
| `B_WareHouse` | 1 | 仓库 |

## 3. 数据字典

完整字段级数据字典：

`P3C_ACCESS_DATA_DICTIONARY.csv`（3,294 行）

字段包含：`source_database, table_name, field_name, field_type, field_length, nullable, primary_key, foreign_key, index, row_count, sample_value, business_meaning, evidence_level, migration_relevance`。

说明：

- 表/字段/索引/行数来自实际元数据导出；
- 25 关键表有 `TOP 1` 真实样本；
- 未确认字段含义统一标 `UNKNOWN_NEEDS_VERIFICATION`；
- 关系表导出为空（0 条 relationships），逻辑外键标 `UNKNOWN`，不猜测。

## 4. 实际业务发现

1. 25 账套采购/销售均只有 `billkind=1`：
   - 采购 541 张全部 kind=1，无采购退货；
   - 销售 708 张全部 kind=1，无销售退货；
   - `bill_kind.csv` 中存在退货类型配置，但**配置不等于实际发生**。
2. 采购单头 `sumamount/payamount` 全部为 0.00；真实金额在 `p_purchasepart.sumamount`，不能使用单头字段。
3. 销售单头 `sumamount` 全部为 0.00；`reamount` 是逐单实收，不等于销售行金额。
4. `bill_goods` 的销售出库行 `amount` 合计 329,296.62，与 `s_salepart.sumamount` 498,177.50 不同；结合采购/库存恒等式，`bill_goods.amount` 更符合成本金额，不是销售收入。不得把它当销售额。
5. 44 个商品当前 `costtypeid=1`（移动加权平均）；`B_goods_cost` 的 FIFO 选项存在，但**25 账套实际商品全部为 MAVG**，没有证据证明历史 FIFO 使用。
6. 25 账套库存流水净额 118 数量 / 1,182.08 金额；但旧报表存在 28,369.44、8,930.00 等库存余额，说明期初/账套/报表口径未对齐，不能把 118 直接当“全部库存”。
7. 旧系统没有可验证的复式记账凭证；`sys_CodPrintTemp` 是旧报表项目/余额，不是凭证。

## 5. 17 类单据覆盖结论

| 分类 | 当前证据 | 状态 |
|---|---|---|
| 采购开单/采购收货 | 541 单、702 行、330,478.70 | VERIFIED |
| 销售开单 | 708 单、941 行、498,177.50（已审） | VERIFIED |
| 采购退货 | 无实际 kind=2 行 | NOT_APPLICABLE（25 账套） |
| 销售退货 | 无实际 kind=2 行 | NOT_APPLICABLE（25 账套） |
| 其他收货/发货、调拨、盘点、报损、领料、调价、费用、其他收入、借款、银行存取等 | 只有类型/布局/表结构证据，未从 25 账套提取实际发生数 | UNKNOWN/PARTIAL |
| 期初余额 | `bill_type` 有伪类型；无真实凭证 | PARTIAL |

`LEGACY_ASSET_REGISTER.csv` 的 473 条仍是功能目录，不等同于 25 账套实际发生业务。

## 6. 保护复核

- 原件 112/112 SHA 一致；
- 分析只在临时副本；原件未修复、未压缩、未写；
- 密码未落盘。

## 7. P1 阻断

- 23/XGJMini/AccSet 未做金额级对账；
- 25 账套 17 类单据只验证采购/销售；
- 退货实际发生数为 0（25），不能拿配置表推断“历史使用过”；
- 旧报表库存/资金期初与流水净额不一致，需要报表口径/期初来源；
- 未取得查询定义/关系（relationships 为空）。

## 附录：数据备份 .mjp（19 个）

| 路径 | 大小 | SHA-256 |
|---|---:|---|
| DATA\23\BackUpData\23(2025-06-09 21_54_45).mjp | 11821056 | `f6275d2d9f14bcf53d2a10493379da123b740efaf3f93c33ff91177a4982d613` |
| DATA\23\BackUpData\23(2025-06-11 21_14_46).mjp | 11812864 | `bbc95c085fec74cbe532114af2a4d0a5cbfb12ef9e400cbab5cdf89c9f09d62a` |
| DATA\23\BackUpData\23(2025-06-18 20_28_03).mjp | 11821056 | `437b8eaf9a9fe42aeaa7b4ebc91b19f8134ef8f048d313106acf177ef9d686ce` |
| DATA\23\BackUpData\23(2025-06-18 20_30_55).mjp | 11808768 | `7fe11732f8ffdc137bfe7709e4fb87147620632e267397ca9b7f54a6c4c52616` |
| DATA\23\BackUpData\23(2025-09-22 17_34_31).mjp | 11812864 | `f7c19f31fc52ecabe8894900633f23e759a6b0fb1a943bbf5a18fdc1e3ebb942` |
| DATA\23\BackUpData\23(2025-12-23 17_29_44).mjp | 11812864 | `6c708aa978f624ddba02f1744c509a95007b1a3d144b4ec25cccd83a943eb686` |
| DATA\23\BackUpData\23(2026-03-13 20_48_53).mjp | 11812864 | `e979f6ceca8d872714fe5b9fc3f03d4a757f3793ab341e2084252521be297282` |
| DATA\23\BackUpData\23(2026-05-19 21_45_29).mjp | 11812864 | `fe07db858775e1d4d96af1a689efdfc5b0d54f245a4be68186deb67f03e2f5ec` |
| DATA\25\BackUpData\25(2026-09-21 15_01_55).mjp | 11755520 | `9bb20dc82367384748ed4b5d78d7f0042ac14cb6b897ad10ebc1a6aa778e2bdf` |
| DATA\25\BackUpData\25(2026-09-21 15_22_12).mjp | 11755520 | `7fdf610a4bd683797dfe2530056d742bf68151143c4b1ca4344add73fad779c5` |
| DATA\25\BackUpData\25(2026-09-22 13_32_22).mjp | 11755520 | `b2722974d5582e61226856aa42c2980e8cf0b2500a57e444acdc5a2d174be882` |
| DATA\25\BackUpData\25(2026-09-23 23_14_44).mjp | 11755520 | `a9f67b393b21b33429a4544376109c79bf87cca1f323cae68ddf83525dd24c69` |
| DATA\25\BackUpData\25(2026-09-23 23_15_59).mjp | 11776000 | `35db14d3d13e22ebec16853c5f4bf3ce76ace8b5117aeca148045f1c93e59fa8` |
| DATA\25\BackUpData\25(2026-09-25 08_37_34).mjp | 11755520 | `068f7fcf6c3ff998658ee0a94591282c64b4ab21b78eda87a6b13e8dfd52ffee` |
| DATA\25\BackUpData\25(2026-09-28 22_02_04).mjp | 11763712 | `e811a91255bb7091f8f41da0a427fbcaaae5d2cac56f30ddd27c1b08b8b00efe` |
| DATA\25\BackUpData\25(2026-09-29 16_02_31).mjp | 11763712 | `55127a0cb3058e92bac2b85821c4c0cb429b45deafdf2729a25fe8464afc7f43` |
| DATA\25\BackUpData\25(2026-09-30 13_42_40).mjp | 11763712 | `6913308905dad9371923b814ba162050c7f5ca08651fa4ff54cf7c0d6c5e58a2` |
| DATA\25\BackUpData\25(2026-09-30 14_13_01).mjp | 11763712 | `ae2c030c383eee89623d9809e154492e8f9e6332401645cc64e7a57ce722c46c` |
| DATA\XGJMini\BackUpData\XGJMINI(2023-07-06 22_58_46).mjp | 10129408 | `69c95074ac1477945c00f1c7e80b4ed177aa2fe469d56ea8699a19dcfe6ca41f` |

说明：`ToLayout/`、`ScriptFileName/` 下的 `.mjp` 是布局/脚本文件，不是数据库备份。

其他旧资产计数：68 个 Excel、28 个 APT、20 个布局文件、94 个旧窗体、114 个报表。
