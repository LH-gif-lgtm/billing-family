# R5_REHEARSAL_ARCHITECTURE

## 1. 目标

在独立目录中模拟生产首次启动/迁移，而不是在 R4 staging 上重复跑一次。

## 2. 隔离根

```text
target/r5-rehearsal/
  app/         模拟应用目录
  data/        模拟数据目录
  logs/        模拟日志
  backup/      模拟备份
  export/      模拟导出
  tmp/         模拟临时
  staging/db/  迁移目标
```

- 未使用 `%LOCALAPPDATA%\Billing`
- 未使用根 `data/billing.db`
- 未使用 `dist`/`release-personal`
- 未登录/修改真实 Windows 用户
- 未复制真实 PIN/凭据

## 3. 迁移路径

```text
23/25 只读副本
 -> SourceReader
 -> 固定 SchemaMapper
 -> 账套前缀身份
 -> V12 staging
 -> sidecar 血缘
 -> 9 项核对
 -> 备份/恢复
```

## 4. 阶段

`R5_STAGE_EXECUTION_TRACE.csv` 10 阶段：

1. source freeze
2. source hash
3. backup
4. target check
5. master data
6. business import
7. archive
8. derived
9. reconcile
10. report

## 5. 限制

- 不是实际 Windows 安装程序；
- 未使用不同 Windows SID；
- 未跑 GUI 首次启动；
- ETL 仍是 Python 参考实现；
- 生产环境同构度：**PARTIAL**。

## 6. 结论

```text
staging 架构：PASS
生产同构：PARTIAL
生产授权：NO
```
