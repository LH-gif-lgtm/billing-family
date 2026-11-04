# P2 SECURITY REVIEW — V4/V5/V6 核心切片

- 日期：2026-11-04
- 范围：V4 单据/库存/应收/收款/核销、操作员权限、V4 迁移、事务/幂等
- 结论：本轮扫描范围内未发现新增可利用问题；P2 仍不是完整 ERP，不能宣称全量安全验收

## 1. 扫描

| 项 | 值 |
| --- | --- |
| 工具 | Mimosa 深度安全扫描（depth=normal） |
| scanId | `scan-2026-11-04T12-26-54.722Z-3defcbe2243d` |
| seal | `sha256:827c933f259186a8f825314f1c6a9b3b322e6c5993470351b4881accb85c89a9` |
| findings | **0** |
| 依赖风险 | **0 个受影响包** |
| 局限 | 0 findings 只代表本次扫描范围，不代表绝对安全 |

## 2. SQL/输入

- 所有外部值通过 `PreparedStatement` 参数绑定；
- SQL 只出现在 `trade/repository` 与既有 `repository/db/backup`；
- 编号序列 SQL 初始放在 service，被 `ArchitectureTest` 拦截后迁移到
  `TradeDocumentSequenceRepository`；
- 无字符串拼接/format/f-string 组装 SQL；
- 测试夹具也只使用固定 SQL + 参数。

## 3. 权限

- `TradeAuthorizationService.require` 在 Service 层强制：
  - 创建：模块 CREATE；
  - 提交：EDIT；
  - 审核：AUDIT；
  - 过账：EXECUTE；
  - 撤销：VOID；
  - 浏览：BROWSE；
  - 收款/核销：RECEIVABLE_PAYABLE CREATE/EXECUTE。
- 过账/撤销在幂等执行前先校验权限，避免“已完成请求重放绕过当前权限”；
- 测试包含无权限创建、只读操作员、授权后创建、提交拒绝等正反例；
- 没有用永久管理员绕过服务层授权。

## 4. 数据边界

- V4 表只引用 `biz_*` 表；没有跨域外键；
- 家庭账本/身份表未改；
- 家庭资金余额与商贸资金流水不混用；
- 跨域转账未实现，仅保留边界；
- 销售应收/收款/核销只改商贸表。

## 5. 事务/幂等

- 创建/提交/审核/过账/撤销/收款/核销均通过 `IdempotencyService` 或 `TxManager`；
- 重复过账不重复写库存/应收；
- 动作失败整体回滚；
- 核销不超收款未分配额/应收余额；
- 重复核销由唯一约束 + Service 检查双重拦截；
- 负库存由 Service 预检 + 数据库约束拦截；
- 已收款销售撤销被拒绝。

## 6. 受保护资产/日志

- `data/billing.db`：`c00d9065…a9d5ae`，未变；
- `dist/Billing/data/billing.db`：`dffde84c…4be3`，未变；
- `release-personal/Billing/app/billing.jar`：`124fb674…2cb8c`，未变；
- 旧系统原始资产 112/112 SHA-256 一致；
- 根 `logs/` 31 文件，P2 全量前后 `application.log`/`error.log` 哈希未再变化
  （P1-V3 已记录的测试日志副作用保留，不恢复/覆盖）；
- 测试日志写 `target/test-logs`，崩溃子进程写临时数据目录。

## 7. 未覆盖/风险

| 风险 | 状态 |
| --- | --- |
| 采购/销售订单未与入库/出库拆分 | OPEN |
| 仅采购/销售及退货子类型可过账 | OPEN |
| 应付/付款/采购核销未实现 | OPEN |
| 已收款销售退货退款、收款撤销未实现 | OPEN |
| 成本/FIFO/移动加权/毛利未实现 | OPEN，待 P3 |
| 正式会计凭证/总账未实现 | OPEN，待 P3 |
| 库存可用量/预留/冻结未实现 | OPEN |
| 2 个符号链接测试跳过 | 未通过，需支持环境补测 |
| 无商贸 UI | OPEN |
| 审计无哈希链/签名 | OPEN |
