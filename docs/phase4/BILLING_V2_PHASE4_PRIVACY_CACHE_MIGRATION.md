# Billing V2.0 权限隔离、缓存与数据库迁移方案

## 1. 权限不变量

1. 智能结果不能扩大原始数据的可见范围。
2. 管理员不默认获得成员私人数据。
3. 聚合结果也属于敏感数据；不能通过数量、金额、分组或“是否存在”泄露。
4. 缓存不是授权凭据；每次读取缓存仍需验证会话、范围版本和资源下钻权限。
5. 任何写入必须走现有业务 Service、事务和审计。

## 2. 模块权限矩阵

| 数据范围 | 本人 | 普通成员 | 访客 | 管理员 |
| --- | --- | --- | --- | --- |
| 自己拥有 | 可分析 | 可分析 | 只读分析 | 可分析 |
| FAMILY | 可分析 | 可分析 | 可分析 | 可分析 |
| PERSONAL_SHARED | 可分析 | 非访客可分析 | 默认不可 | 非访客可分析 |
| 他人 PRIVATE | 仅明确授权 | 仅明确授权 | 仅明确授权 | **仍需明确授权** |

分类推荐比普通查看更严格：其他成员 PRIVATE 即使临时授权查看，也默认不进入个人推荐语料，除非所有者另行明确选择。

## 3. 缓存键

建议键：

```text
identityId + memberId + householdId + role
+ SecuritySession.generation
+ authorizationRevision
+ dataRevision
+ analysisType + dateRange + parameters
+ algorithmVersion
```

缓存只放内存，不跨应用重启。缓存值不包含密码、PIN、sessionId 或完整备注。

## 4. 失效规则

以下事件立即取消运行中任务并清空相应缓存：

- 成员切换、退出、会话过期、成员停用、角色变化。
- 隐私授权新增/撤销、资源可见性变化。
- 账户、交易、预算、固定账单、储蓄目标新增/修改/作废。
- 数据导入、恢复数据库、迁移完成。
- 算法版本或设置变化。

当前 `SecuritySession.generation` 可覆盖切换与退出，但 V2 没有持久化授权版本。B 阶段优先采用保守方案：授权/财务写操作通过应用内事件总线递增内存 revision；每次缓存命中仍校验活跃会话。数据库恢复后重建服务并清空所有缓存。未来局域网多进程场景不能依赖内存 revision，需要数据库级版本字段，留到阶段五架构处理。

## 5. 是否需要 Schema V3

纯分析和预测可在 V2 上完成，不需要保存结果。以下需求需要持久化：

- “不是重复交易”反馈。
- 忽略某条异常且重启后仍有效。
- 每成员/分类的分析阈值和忽略规则。

因此建议 V3 只保存**反馈与规则**，不保存可重新计算且可能泄露隐私的完整分析结果。阶段 A 不创建迁移文件。

## 6. V3 候选表（待批准）

### `intelligence_feedback`

| 字段 | 约束/用途 |
| --- | --- |
| id | INTEGER PRIMARY KEY |
| household_id | FK `household(id)` |
| identity_id | FK `user_identity(id)`，反馈者 |
| analysis_type | `ANOMALY / DUPLICATE / RECURRING` |
| finding_key | 算法版本 + 资源 ID 的稳定 SHA-256，不含金额和备注 |
| decision | `IGNORED / NOT_DUPLICATE / CONFIRMED / RESTORED` |
| subject_txn_id | 可空 FK `txn(id)`，禁止级联删除 |
| related_txn_id | 可空 FK `txn(id)`，重复候选第二笔 |
| algorithm_version | 非空 |
| created_at / updated_at | 非空本地时间 |

唯一索引：`(identity_id, analysis_type, finding_key)`。查询索引：`(identity_id, analysis_type, decision)`。

### `intelligence_rule_setting`

| 字段 | 约束/用途 |
| --- | --- |
| id | INTEGER PRIMARY KEY |
| identity_id | FK `user_identity(id)` |
| analysis_type | 模块类型 |
| scope_type | `GLOBAL / CATEGORY / ACCOUNT` |
| scope_id | GLOBAL 时为空，否则资源 ID |
| setting_key | 白名单键，如 `amount.multiple` |
| value_text | 由 Service 严格解析和限值 |
| updated_at | 非空 |

唯一索引：`(identity_id, analysis_type, scope_type, IFNULL(scope_id,-1), setting_key)`。不得在该表存成员凭据或交易内容。

## 7. 迁移流程

若用户批准 V3：

1. 新增 `V3__intelligence_feedback.sql`，绝不修改 V1/V2。
2. 更新 Migrator 的脚本清单与固定 SHA-256。
3. 迁移前由现有机制创建 `PRE_MIGRATION` 备份。
4. 单版本单事务创建表和索引，失败整体回滚。
5. 迁移后执行 `foreign_key_check`、`integrity_check`、Schema 指纹和行数核对。
6. 用 V2 临时账本演练成功、重复启动、故障中断、高版本拒绝和恢复。

V3 不改动 `txn/account/budget/recurring_rule/resource_access`，历史财务数据零复制、零重写。

## 8. 回滚策略

- 发布前保留 V2 可执行包和迁移前备份。
- 代码回滚不能用旧程序直接打开 V3 数据库；必须恢复迁移前 V2 备份。
- 用户反馈表不影响财务余额；若 V3 迁移失败，恢复后最多丢失尚未正式启用的智能反馈，不丢账单。
- 禁止使用 `DROP TABLE` 作为自动降级策略。

## 9. 安全测试

- 管理员无法分析未授权 PRIVATE。
- 两笔重复候选中任一笔不可见时不输出配对或数量。
- 授权撤销后缓存立刻失效。
- 成员停用后会话和后台任务失效。
- 切换成员后旧结果、筛选和详情全部清空。
- 日志扫描确认无密码、PIN、sessionId、完整备注和明细金额。
