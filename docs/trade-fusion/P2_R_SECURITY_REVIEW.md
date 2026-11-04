# P2-R SECURITY REVIEW — 应付/付款/退款/事件契约

- 日期：2026-11-04
- 范围：V5 应付、付款、退款、反向库存/应收、事件契约字段
- 结论：本轮扫描 0 findings；P2-R 未整体完成，不能宣称全量安全验收

## 1. 扫描

| 项 | 值 |
| --- | --- |
| 工具 | Mimosa 深度安全扫描（depth=normal） |
| scanId | `scan-2026-11-04T12-50-02.088Z-f470379507b5` |
| seal | `sha256:6661fae86c3999e013a16cecc7f6fa226925bf7f34d5c4f9cca842b4b04cbc95` |
| findings | **0** |
| 依赖风险 | **0 个受影响包** |
| 局限 | 0 findings 仅代表本次扫描范围 |

## 2. SQL/输入

- 所有外部值参数绑定；
- SQL 只在 `trade/repository`、既有 `repository/db/backup`；
- 应付、付款、退款、事件契约 SQL 均在 repository；
- 无字符串拼接 SQL。

## 3. 权限/事务

- 采购/销售过账、应付付款、退款执行均走 Service 权限检查；
- 付款/退款/核销均使用 `IdempotencyService`/`TxManager`；
- 退款金额不超过可退余额；付款核销不超过未分配/应付余额；
- 已付款采购退货拒绝直接冲减；
- 采购撤销同步撤销未付款应付；
- 退款与退货分离，不重复冲减收入。

## 4. 数据边界

- V5 只引用 `biz_*` 表；无跨域外键；
- 家庭账本/身份表未改；
- 商贸收款、付款、退款资金流水与家庭资金不混用；
- 未实现跨域转账。

## 5. 受保护资产/日志

- `data/billing.db`：`c00d9065…a9d5ae`，未变；
- `dist/Billing/data/billing.db`：`dffde84c…4be3`，未变；
- `release-personal/Billing/app/billing.jar`：`124fb674…2cb8c`，未变；
- 旧系统原始资产 112/112 SHA-256 一致；
- 根 `logs/` 31 文件；P2-R 全量前后 `application.log`/`error.log` 哈希未变化；
- P1-V3 已记录的测试日志副作用保留，不恢复/覆盖。

## 6. 未覆盖/风险

| 风险 | 状态 |
| --- | --- |
| 订单/履约（R3）未实现 | OPEN |
| 调拨/盘点/报损/领料/调价（R4）未实现 | OPEN |
| 预收/预付自动分配未实现 | OPEN |
| 人工应收应付抵销未实现 | OPEN |
| 付款撤销/冲正、退款撤销未实现 | OPEN |
| 已付款采购退货退款未实现 | OPEN |
| 成本/FIFO/会计凭证/总账未实现 | OPEN（P3） |
| 事件契约仍是单事件/单据级，非按行多事件 | OPEN |
| 2 个符号链接测试跳过 | 未通过，需支持环境补测 |
