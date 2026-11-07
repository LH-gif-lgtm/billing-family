# P4_R1_SCHEMA_MIGRATION_REPORT

- 新迁移：`V13__p4_identity_approval.sql`
- SHA-256：`80f6b6d5d7abc454b1a8fbf076bba31d6823c7eab1ed5b8b39e43ffae89432e0`
- Schema：V12 → V13
- 表数：仍 82（仅新增索引/列）
- 内容：identity 唯一索引 + 订单提交/审核列
- `AppVersion.SCHEMA_VERSION=13`；`Migrator` 已登记
- 未改 V1–V12
- 新库/测试库迁移通过（日志 v0→v13）
- 历史库若已有重复 identity_id，迁移会因唯一索引失败并阻断；未自动删改

```text
V13 迁移：PASS（测试库）
生产迁移：未执行
```
