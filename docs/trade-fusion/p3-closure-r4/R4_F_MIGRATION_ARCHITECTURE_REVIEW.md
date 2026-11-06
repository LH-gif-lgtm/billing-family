# R4_F_MIGRATION_ARCHITECTURE_REVIEW

## 1. 现有 ETL 架构

```text
SourceReader（只读副本/ADO Mode=Read）
 -> SnapshotValidator（原件/副本 SHA）
 -> SchemaMapper（固定 INSERT 白名单）
 -> Transformer（Decimal/quantity/price/date）
 -> IdentityResolver（账套前缀，不跨库合并）
 -> DuplicateDetector（source hash + unique key）
 -> MigrationPlanner（主数据→单据→行→库存→收付款）
 -> StagingWriter（单事务）
 -> Reconciliation（行/金额/数量）
 -> RollbackManager（异常回滚）
 -> AuditReporter（sidecar）
```

## 2. 优点

- 不接生产库；路径必须含 `staging`。
- 不按编码跨库合并 23/25。
- 金额用整数 minor，数量 4 位，单价 6 位；无 float。
- 固定 SQL 白名单；无动态标识符。
- 单事务；失败回滚；幂等唯一键。
- 每个来源行都有 source_record；排除有原因。
- 附件只复制/SHA，不自动挂单据。

## 3. 缺口

| 缺口 | 影响 | 状态 |
|---|---|---|
| Python 参考实现，非产品 Java 模块 | 未接入 AppServices/权限/UI | OPEN |
| 没有 V12 内迁移台账表 | 依赖 sidecar | DESIGN_REQUIRED |
| 没有生产级备份编排 | 仅 staging 文件复制 | NOT_VERIFIED |
| 没有真实进程强杀/磁盘满测试 | 恢复边界未全验证 | NOT_VERIFIED |
| 附件只覆盖模板/版式 | 无业务凭证附件 | BLOCKED |
| 发票级核销为 FIFO 重建 | 不是原始核销 | PARTIAL |
| 23/25 身份未确认 | 不能合并 | BLOCKED |

## 4. 结论

```text
staging 架构：PASS
生产级迁移架构：PARTIAL
生产迁移授权：NO
```

生产化前需：Java ETL 模块、迁移台账、生产备份/恢复编排、真实故障演练、用户授权。
