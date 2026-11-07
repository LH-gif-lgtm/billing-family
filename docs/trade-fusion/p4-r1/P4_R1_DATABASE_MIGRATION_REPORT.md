# P4_R1_DATABASE_MIGRATION_REPORT

- 本轮 Schema：**未修改**
- 版本：V12 / 82 表
- 新增迁移：**无**
- 修改 V1–V12：无
- 真实账本：未改

## 为什么未加 V13

身份绑定使用现有 `biz_operator.identity_id`（V4 已存在）。  
理论唯一性需要 `UNIQUE(identity_id) WHERE identity_id IS NOT NULL`，但该变更会影响既有测试/数据，未在本轮直接实施；当前用事务内先查后插降低重复绑定风险。

```text
新库迁移：既有 V1–V12 未变
V12→新版本：无
历史数据兼容：未变更
迁移失败回滚：未涉及
```

## 未完成

- identity_id 数据库唯一约束（建议 V13，需单独设计/兼容性测试）。
- 订单 `approved_by` 字段（职责分离需要）。
- 迁移/操作员角色表（当前用权限行组合）。

## 结论

```text
本轮无 Schema 变更：PASS
生产 Schema 升级：NOT_AUTHORIZED
```
