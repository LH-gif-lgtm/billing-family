# P1-V3 DESIGN — 商贸持久化基础设施设计审查

- 日期：2026-11-04
- 分支：`feature/trade-fusion`
- 起点：`9dbd394`（P0 完成）
- 目标：在不破坏 Billing V2 家庭账本的前提下，建立可迁移、可测试、可恢复的商贸持久化基础。

## 1. 现状审查

| 项 | 实际实现 |
| --- | --- |
| Schema | V2：20 表 / 34 索引 / 8 触发器 / 2 视图；`schema_version` 记录版本、脚本名、结构指纹、执行时间 |
| 迁移 | `Migrator` 内置脚本清单，逐版本 SHA-256 钉住；每版本单事务；非空库迁移前自动备份；版本高于程序拒绝启动 |
| 连接 | 唯一写连接 + 短读连接；WAL、`foreign_keys=ON`、`busy_timeout=5000`、`synchronous=FULL` |
| 事务 | `TxManager` 公平锁串行化写事务；嵌套复用；异常整体回滚；DAO 不自行 commit |
| 备份 | `DbSnapshot.VACUUM INTO` 独立短连接；`BackupService` 登记、校验、保留策略；恢复受 owner/账本标记校验 |
| 身份/权限 | 家庭身份、PIN、会话、隐私授权已存在；商贸操作员/权限尚未建立 |
| 金额基础 | `TradeAmount` 2 位/`Quantity` 4 位/`UnitPrice` 6 位，scaled long；家庭 `Money` 不放宽 |
| 事件/幂等 | 已有 `BusinessEventId`、`IdempotencyKey`/`IdempotencyRecord`/`IdempotencyStore` 接口；无 SQLite 实现 |
| 旧资产 | 473 条登记；全部 `NOT_STARTED`；原件 112/112 只读校验 |

## 2. 本轮实现范围（只做这些）

1. **V3 迁移**：14 张商贸/平台表；从 V2 升级；重复执行幂等；不兼容版本拒绝。
2. **基础主数据**：单一经营主体、仓库、计量单位/固定换算、商品/SKU/条码、往来单位及角色、商贸资金账户。
3. **幂等持久化**：`platform_idempotency` + SQLite store + 事务化 `IdempotencyService`。
4. **商贸审计基础**：`biz_business_event` + `biz_audit_event` + repository/service；敏感键拒绝。
5. **测试**：迁移、约束、精度往返、幂等正反例/重启/并发、备份并发、隔离边界。
6. **文档**：本设计、测试报告、安全审查、状态/决策/开放问题、P2 计划。

明确**不做**：

- 不开采购/销售单据，不做库存流水、成本、应收应付核销、复式记账；
- 不做 Access ETL、114 报表、34 模板、20 布局；
- 不做商贸 UI；
- 不实现跨域双侧资金写入；
- 不把旧资产标成 `IMPLEMENTED`。

## 3. 数据库边界

- 同一 SQLite 文件、同一备份单元；商贸表统一 `biz_` 前缀，平台表 `platform_` 前缀。
- 家庭表与商贸表**不建跨域外键**；跨域往来只做接口边界评审，P1-V3 不写生产资金。
- 商贸表只引用商贸表；`biz_audit_event.business_event_id` 引用 `biz_business_event`。
- 单一经营主体：`biz_entity.id = 1`，不允许第二行。
- 不修改 V1/V2 已发布脚本；只追加 `V3__trade_foundation.sql`。

### 3.1 表清单（14）

| 表 | 用途 |
| --- | --- |
| `biz_entity` | 单一商贸经营主体/本位币/会计制度/启用月份 |
| `biz_warehouse` | 仓库；最多一个启用默认仓 |
| `biz_unit` | 计量单位及小数位 |
| `biz_unit_conversion` | 单位间固定有理数换算（分子/分母，不用浮点） |
| `biz_goods` | 商品/服务主数据，含编码、类型、基础单位、税率基点 |
| `biz_sku` | 规格/SKU；为多规格预留，不把商品编码当唯一业务键 |
| `biz_sku_unit` | SKU 可用单位及到基础单位的固定换算 |
| `biz_sku_barcode` | 一条码一行；允许未来多条码 |
| `biz_party` | 客户/供应商统一交易主体 |
| `biz_party_role` | 主体角色（CUSTOMER/SUPPLIER），多角色 |
| `biz_fund_account` | 商贸资金账户基础结构（不含余额账务） |
| `platform_idempotency` | 幂等键/作用域/请求指纹/状态/结果引用 |
| `biz_business_event` | 业务事件 ID、聚合、操作员、请求/追踪 ID、状态 |
| `biz_audit_event` | 追加式商贸审计：动作、对象、结果、原因、变更摘要 |

### 3.2 关键约束

- 所有编码/幂等键/事件 ID 唯一；SKU 编码全局唯一；条码全局唯一。
- `platform_idempotency(scope, idempotency_key)` 唯一；请求指纹必须 64 位小写 SHA-256。
- 幂等状态只允许 `PENDING/COMPLETED/FAILED`。
- 审计结果只允许 `SUCCESS/FAILURE/DENIED`；不存 PIN/密码/密钥。
- 时间统一 `yyyy-MM-dd HH:mm:ss`；金额/数量/单价仍用 scaled INTEGER。
- 外键 `ON DELETE RESTRICT`（默认），避免误删主数据。

## 4. 精度与数值

| 类型 | 小数位 | 存储 | 说明 |
| --- | ---: | --- | --- |
| `TradeAmount` | 2 | INTEGER 分 | 允许负数；溢出即拒绝 |
| `Quantity` | 4 | INTEGER ×10^4 | 允许负数表达退货 |
| `UnitPrice` | 6 | INTEGER ×10^6 | 非负；乘法显式舍入 |

本轮验证：DB 往返、最大值/溢出、正负边界、乘法舍入、单位换算（有理数）、多行汇总。
税额/折扣余差策略只登记接口与缺口，不在本轮定死会计政策。

## 5. 事务与恢复

- **写事务只由 Service 创建**：`IdempotencyService`、后续 P2 业务服务；Repository 只使用当前连接。
- 幂等流程在**一个事务**内：查重 → 插入 PENDING → 执行动作 → 标记 COMPLETED → 提交。
  动作失败则整体回滚，PENDING 不残留；客户端可用同一个键重试。
- 同一键不同操作/指纹：明确拒绝，不覆盖。
- 同一键 PENDING：拒绝为“处理中”，不重复执行。
- 同一键 COMPLETED：返回保存的结果引用，标记 replay。
- 备份使用独立短连接 `VACUUM INTO`，只含已提交状态；恢复只在隔离测试目录。
- 迁移失败：Migrator 单版本事务回滚；非空库先备份；失败可通过迁移前备份恢复。
- 进程异常终止：SQLite 事务/WAL 保证已提交/未提交边界；启动体检 `quick_check` + 结构指纹。

## 6. 幂等/审计接口

```text
IdempotencyKey(scope, value)
IdempotencyRequest(key, operation, requestFingerprint)
IdempotencyRecord(key, operation, fingerprint, status, resultReference, createdAt, updatedAt)
IdempotencyStore.find/insertPending/markCompleted/markFailed
IdempotencyService.execute(request, Supplier<String> action) -> (resultReference, replayed)
```

审计：

```text
BusinessEvent(eventId, eventType, aggregateType, aggregateId, actor, requestId, traceId, occurredAt, status, summary)
TradeAuditEvent(actor, action, domain, objectType, objectId, eventId, result, reason, requestId, traceId, changeSummary, createdAt)
```

敏感键（pin/password/secret/credential/token/private_key 等）在写审计前拒绝；只记录业务变更摘要。

## 7. 失败与错误分类

复用 `ErrorCategory`/`ErrorClassifier`；幂等冲突、状态不允许、敏感审计字段均抛 `BusinessException`，
数据库唯一/外键约束失败转 `DbException`，调用方不得吞掉。所有用户文案中文、可行动。

## 8. 验收标准

| 门禁 | 标准 |
| --- | --- |
| G1 Git | 分支/提交可追踪；无远程操作；受保护资产哈希不变 |
| G2 DB | 全新 V3、V2→V3、重复迁移、未来版本拒绝；表/索引/FK/唯一约束测试 |
| G3 服务 | 幂等首次/重复/冲突/重启/失败/并发；审计写入与敏感字段拒绝；金额往返/溢出/汇总 |
| G4 备份隔离 | 活跃事务中备份成功；恢复隔离目录；默认测试不访问真实用户根 |
| G5 回归 | `mvn -B clean verify` 全量通过，记录真实数字 |
| G6 安全 | Mimosa 扫描结果与局限记录 |
| G7 数据保护 | 家庭账本/发行/旧原件哈希复核；不确定处明确写出 |

## 9. P2 依赖

P2 纵向切片需要 V3 的主数据、事件、审计、幂等；还需要 V4 单据/库存/往来/资金表与业务状态机。
本轮不提前实现 P2 业务，避免用“演示闭环”绕过状态机和成本/制证接口。
