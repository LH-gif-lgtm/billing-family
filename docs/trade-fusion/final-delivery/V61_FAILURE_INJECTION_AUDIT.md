# V6.1 失败注入与异常退出审计

- 日期：2026-11-17
- 原则：只对隔离临时数据库注入；验证失败不覆盖有效数据、不显示虚假成功、保留可恢复证据。
- 执行/证据：`StorageFaultInjectionTest` 3/0、`CrashTest` 3/0、`BackupRestoreTest` 19/0、
  `FaultInjectionRecoveryTest` 5/0、`TradeBusyLockTest`、便携验收（损坏库/坏配置）。

## 1. 注入矩阵

| # | 故障 | 注入方式 | 预期 | 实际 | 状态 |
|---|---|---|---|---|---|
| F1 | 备份目录写入拒绝 | ACL 拒绝（D1-A） | 备份失败、无半成品、恢复后可重试 | PASS | VERIFIED |
| F2 | 数据库写入拒绝 | ACL 拒绝（D1-B） | 用户提示、账本一致、恢复可写 | PASS | VERIFIED |
| F3 | 导出目标拒绝 | ACL 拒绝（D1-C） | 面向用户提示、无半成品、恢复后可导出 | PASS | VERIFIED |
| F4 | 事务中途强杀 | `CrashHarness` 子进程 | 账单/余额均无痕迹 | PASS | VERIFIED |
| F5 | 提交后强杀 | 子进程强杀 | 账单/余额完整 | PASS | VERIFIED |
| F6 | 正常关闭基线 | 正常退出 | 数据完整 | PASS | VERIFIED |
| F7 | 损坏数据库文件 | 写入垃圾字节 | 拒绝打开、不覆盖原文件 | PASS | VERIFIED |
| F8 | 无效数据根 | 文件占位路径 | 失败关闭、无半成品库 | PASS | VERIFIED |
| F9 | SQLite busy/locked | 另一连接持写锁 | 明确失败、0 半条、释放后恢复 | PASS | VERIFIED |
| F10 | 损坏备份 | 篡改备份字节 | 恢复前拒绝、原库不变 | PASS | VERIFIED |
| F11 | 错误确认词 | 错误输入 | 拒绝、原库不变 | PASS | VERIFIED |
| F12 | 恢复中断（改名后） | 状态/文件矩阵 | 不建空账本、旧库可恢复 | PASS | VERIFIED（模拟） |
| F13 | 损坏配置 data.dir | 指向用户根外 | exit 5、失败关闭 | PASS | VERIFIED（便携） |
| F14 | 损坏实时库 | 便携候选 | exit 2、文件大小不变 | PASS | VERIFIED（便携） |
| F15 | 磁盘满 | 受控小磁盘 | 不覆盖/可恢复 | 未执行 | NOT_VERIFIED |
| F16 | WAL/SHM 异常 | 垃圾 WAL/SHM | 打开失败或恢复 | 未单独执行 | NOT_VERIFIED |
| F17 | 导出中进程退出 | 强杀 | 无半成品/可重试 | 未单独执行 | NOT_VERIFIED |
| F18 | 备份中进程退出 | 强杀 | 无半成品/原库不变 | 未单独执行 | PARTIAL（恢复中断已测） |
| F19 | 关闭时后台任务 | 关闭竞态 | 无 FX 线程异常 | PASS（D49-02 修复） | VERIFIED |
| F20 | 文件被其他进程占用 | 恢复/写入 | 失败关闭、可重试 | PARTIAL（busy/lock） | PARTIAL |

## 2. 本轮发现/修复

- D49-02（V4.9）：退出竞态已修；本轮未复发。
- F-V51-01（恢复中断空账本）：V6.0 启动守卫修复；V6.1 12 项状态矩阵复核。
- F-V61-01（撤权后旧成本残留）：V6.1 修复并测试。

## 3. 未验证与理由

- 磁盘满需要受控小容量卷/配额；当前环境无安全注入手段，未伪造 PASS；
- WAL/SHM 损坏、导出/备份中强杀需要子进程级注入，未在 1h 稳定性窗口内并行执行；
- 系统重启未执行真实主机重启，以关闭/重开 + 崩溃子进程近似。

## 4. 结论

当前可安全执行的失败注入均满足“失败关闭、无半成品、原数据保留、错误可识别”；
未验证项保留 NOT_VERIFIED/PARTIAL，不以短测冒充。
