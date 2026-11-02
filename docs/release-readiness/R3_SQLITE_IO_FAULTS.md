# R3 — SQLite 底层 I/O 故障

日期：2026-11-03
结论：**可安全注入的故障 PASS；busy/超时/权限拒绝/恢复竞态仍 NOT TESTED。**

## 1. 已执行

| 故障 | 方式 | 结果 |
| --- | --- | --- |
| 查询对象缺失 | 删除 `v_txn_detail`，GUI 刷新 30 次 | 30/30 ERROR、30/30 恢复；旧金额隐藏 |
| 数据库连接关闭 | `QueryConnectionFailureTest` | ERROR + 行清空 + totalCount=0 |
| 数据库文件损坏 | 破坏 SQLite 头部，启动候选 | 阻断启动，窗口“账本文件可能存在异常”，给出数据目录/备份建议；截图 `corrupt-db-startup.png` |
| 只读数据库（读） | `chmod 444` 后 CLI `check --full` | 读取与体检 PASS |
| 只读数据库（写） | 只读库执行 CLI `backup` | 明确 `SQLITE_READONLY`，数据未修改，退出码 2 |
| 无效备份恢复 | 放入 `backup_bad.db` 并执行 restore | 拒绝（找不到可用备份记录），原库 `check --full` 仍通过 |
| 连接关闭 | 单元测试 | PASS |

证据：

- `evidence/r3/corrupt-check.txt`
- `evidence/r3/corrupt-db-startup.png`
- `evidence/r3/readonly-check.txt`
- `evidence/r3/readonly-backup.txt`
- `evidence/r3/corrupt-backup-restore.txt`

## 2. 未测试

| 故障 | 原因 |
| --- | --- |
| SQLite busy | WAL 读不被外部写锁阻塞；未构造有效注入 |
| 数据库只读下的 GUI 查询失败 | 只读库仍可读；登录窗口正常，未完成“读成功/写失败”的 GUI 写入链 |
| 查询超时 | 无查询超时注入 |
| 文件被占用/权限拒绝 | 现有句柄绕开 ACL；未构造 |
| 恢复期间查询 / 查询期间恢复 | 未构造并发恢复 |
| 磁盘空间不足 | 未安全模拟 |
| 导出目录不可写 | 未本轮 GUI 重跑（V3 有证据） |
| 备份文件损坏但已登记 | 未制造成已登记损坏记录 |

## 3. 错误文案

- 损坏库启动： “为保护数据，Billing 没有继续启动”，给出数据目录、日志目录、备份替换建议。
- 只读写失败： 明确 “Attempt to write a readonly database”，不出现假成功。
- 查询失败： “暂时无法读取家庭财务数据 / 账单”，页面 ERROR、旧数据清空。

## 4. 判定

**PASS（可注入故障）/ PARTIAL（busy/超时/权限/恢复竞态）**。未执行项目保持 NOT TESTED，不以推测代替。
