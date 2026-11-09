# P4-R5 V17 迁移说明

## 1. 必要性

V17 只做两件事：

1. 追加两个只读视图，支撑统一库存台账/流水穿透，避免 Java 侧动态拼接复杂 SQL。
2. 为已有 `INVENTORY` 模块权限的操作员种子细粒度动作/仓权限，避免升级后库存入口全部锁死。

不修改 V15/V16；不重建采购/销售/退货/库存核心表；不修改历史迁移校验和。

## 2. 内容

```sql
CREATE VIEW v_inventory_overview AS ...
CREATE VIEW v_inventory_ledger AS ...
INSERT OR IGNORE INTO biz_operator_permission ...
INSERT OR IGNORE INTO biz_operator_warehouse_permission ...
```

权限种子只按旧 `INVENTORY/BROWSE|CREATE|EDIT|AUDIT|EXECUTE|VOID` 映射；不凭空扩大旧权限。新仓不自动授权；`SYS-TRANSIT` 不直接授权。

## 3. 版本

- `AppVersion.SCHEMA_VERSION = 17`
- 表数仍 93；视图 4（2 个既有 + 2 个新增）
- `Migrator` 增加 V17 脚本与 SHA-256：`fc7e9cd8f70255d136757b22b6c80f9ea08e21252c019fd0f778bad06be2e1e4`

## 4. 测试

- `InventoryClosureV16MigrationTest`：V15→V17 保留旧商品/备注/旧权限；无质量唯一索引残留；视图存在；FK 检查。
- 全量迁移测试：V2/V3/V4/V5/V7/V11/V13/V14 历史升级仍通过。
- `IntegrityCheckerTest`：全新库 93 表、4 视图、指纹匹配。

## 5. 限制

- V17 不执行生产迁移；正式库升级需另行走发行流程与备份。
- 权限种子只处理已有旧权限；未授权操作员仍默认拒绝，管理员需显式授予。
