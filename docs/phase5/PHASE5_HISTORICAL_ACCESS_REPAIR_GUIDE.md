# 历史 / 旧版资源授权修复操作指南（维护人员）

本指南只面向本地离线维护，不是普通用户界面流程。所有命令都在程序目录执行，且必须先备份、先诊断。

## 1. 先判断缺口类型

### 1.1 历史导入孤儿

特征：账单 `import_batch_id` 非空，但没有 `resource_access(TXN, id)`。

使用既有工具：

```
java -cp "app/*" com.billing.cli.BillingCli import-repair diagnose
java -cp "app/*" com.billing.cli.BillingCli import-repair dry-run
java -cp "app/*" com.billing.cli.BillingCli import-repair apply REPAIR_IMPORT_ACCESS
```

该工具只在批次成功、导入审计唯一、操作者身份存在、账户授权可解释时修复；否则保持“需人工”。

### 1.2 旧版资源缺口

特征：Phase 4 账本升级后，账户/账单/预算/固定账单在 `resource_access` 中没有对应行。

```
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair diagnose
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair dry-run
```

输出分类：

- `DETERMINISTIC`：行内带 `member_id`（账单/固定账单），归属可确定；
- `NEEDS_CONFIRMATION`：单成员家庭的建议值，仍需人工确认；
- `UNKNOWN_OWNER`：多成员且没有 owner 证据，**禁止自动修复**；
- `HISTORICAL_IMPORT_ORPHAN`：交给 `import-repair`。

## 2. 修复前必须做的事

1. 关闭 Billing 主程序；
2. 复制整个 `data/` 目录到独立位置（不要只复制 `billing.db`，WAL 可能还有未落盘内容）；
3. 运行 `diagnose`，保存终端输出；
4. 确认 owner 成员 ID 与可见性：
   - 只有数据本人明确同意，才可把 PRIVATE 资源归到该成员；
   - FAMILY 会让家庭内所有成员可见，不能用来“先修好再说”；
5. 确认 `UNKNOWN_OWNER` 行的处理决定。没有用户确认就保持不动。

## 3. 执行修复

```
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair apply <成员ID> <FAMILY|PRIVATE> REPAIR_LEGACY_ACCESS
```

- 成员 ID 必须是现有成员；
- 可见性只能是 `FAMILY` 或 `PRIVATE`；
- 确认词必须完全一致；
- 工具会先生成 `PRE_LEGACY_ACCESS_REPAIR` 快照，再在单事务内写入；
- 已有 access 不会被覆盖；
- 账单/固定账单自带 owner 且与指定 owner 冲突时，跳过并报告，不强行改归属。

## 4. 修复后验证

1. 再次运行 `legacy-access-repair diagnose`，确认 `totalMissing()==0`（历史导入行除外）；
2. 运行 `check --full`，确认结构指纹、外键、余额一致性通过；
3. 打开 2.1.0，核对：
   - 账户数量与余额；
   - 账单列表总数与分页；
   - 报表/导出是否出现预期数据；
4. 用被授权成员与其他成员分别登录，确认 PRIVATE/FAMILY 边界符合预期；
5. 保留快照与终端输出作为证据。

## 5. 回滚

修复前的快照位于 `backup/backup_*_PRE_LEGACY_ACCESS_REPAIR.db`。如需回滚：

1. 关闭程序；
2. 用「数据安全 → 恢复」选择该快照，或按 `BillingCli restore <文件名>` 流程恢复；
3. 恢复后重新运行 `check --full`；
4. 不要手工删除 `resource_access` 行来“回滚”，那会留下半修复状态。

## 6. 禁止事项

- 不要在启动时自动运行修复；
- 不要把 `UNKNOWN_OWNER` 默认归给管理员；
- 不要用 `FAMILY` 绕过“需要成员本人确认”的要求；
- 不要直接编辑真实账本；所有实验使用独立副本；
- 不要把本工具的 `diagnose` 输出当成“已修复”。
