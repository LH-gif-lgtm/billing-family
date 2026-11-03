# 单实例隔离报告（V1.0）

- 日期：2026-11-03
- 结论：锁随每用户数据根天然按 SID 分离；GUI 与 CLI 写命令共用同一把锁；无全局跨用户锁。

---

## 1. 机制

| 项 | 实现 |
| --- | --- |
| 锁文件 | `<dataDir>\.billing.lock`，`FileChannel.tryLock()`（进程崩溃由 OS 释放，无残留死锁） |
| 锁的身份 | 数据目录；数据目录已按 SID 隔离 ⇒ 不同 Windows 用户各自持锁，互不冲突 |
| GUI | `Launcher` 在打开数据库前取锁；失败提示"已在运行"并退出 |
| CLI | `initdb/backup/restore/seed-demo/import-repair apply/legacy-access-repair apply/migrate-legacy` 取同一把锁；`check/stats/backups/diagnose/dry-run` 只读不取锁 |
| 全局锁 | 无 `Global\` 命名 mutex；不存在跨用户锁 |
| 锁内容 | pid + 时间戳（诊断用）；持锁期间 Windows 独占，其他进程读不到（既有平台约束） |

## 2. CLI/GUI 一致性验证（`BillingCliIsolationTest`）

测试进程持锁 → 子进程 `BillingCli backup`：

- 退出码 **3**（EXIT_ALREADY_RUNNING），输出含 `.billing.lock`；
- 同锁下子进程 `BillingCli check` 退出码 **0**（只读不被阻塞）。

结果：**PASS**。

## 3. 隔离语义

| 场景 | 结果 |
| --- | --- |
| 同一 SID、同一数据根，第二个 GUI | 被锁拒绝 |
| 同一 SID、不同数据根（多份程序副本） | 各自独立锁，可并行——每个目录仍是独立账本；产品不再默认产生这种布局 |
| 不同 SID、各自 `%LOCALAPPDATA%\Billing` | 可同时运行；无锁冲突、无共享连接 |
| 不同 SID、指向同一共享目录 | 生产路径解析已不可能落到共享目录；旧共享目录由守卫拒绝 |
| GUI 运行时 CLI 写命令 | 被同一把锁拒绝（此前缺陷已闭合） |

## 4. 边界

- CLI 只读命令与 GUI 并行是有意支持（诊断不干扰使用）。
- 锁文件内容可被同用户查看/修改；跨用户不可写（DACL 边界）。
- `SingleInstanceLock` 未写入 SID（诊断信息用 pid 已足够；SID 由所有权标记与守卫承担）。
