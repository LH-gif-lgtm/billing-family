# P0 保护资产复核

日期：2026-11-08。产品代码 8578531。

| 范围 | 本次检查 | 结果 |
|---|---|---|
| dist（含保留版）、release-personal、根 data/backup/logs/config | 657 文件，前后 path/length/SHA-256 比较 | 0 差异 |
| 6 个历史关键资产 | 与 PROTECTED_ASSETS.md 的完整 SHA-256 比较 | 6/6 一致 |
| 根日志 | 前后 31 文件 | 哈希一致，未新增 |
| 旧系统原件 | 只读按原登记清单逐文件哈希 | 112/112；0 missing/changed |
| %LOCALAPPDATA%/Billing | 未打开连接、未启动应用 | 本轮未操作；未宣称做过额外全目录哈希 |
| 用户三个 untracked 目录 | 不读取内容、不暂存、不清理 | 保留 |
| src/pom/迁移/旧截图 | Git diff 检查 | 无修改 |
| 封存标签 | 读取目标 | 仍为 92f4f0d，无删除/移动 |

原始文件哈希清单：`evidence/p0-before/protected-files.csv`、`evidence/p0-after/protected-files.csv`。
旧资产核验：同目录 `legacy-hash-check.csv`。CSV 仅含相对文件名、长度与摘要，不包含财务记录、配置内容或凭据。

临时业务数据由 `TempDb.freshDatabase` 创建在独立系统临时目录；诊断不接受用户指定数据库路径。未将任何 SQLite/WAL/SHM/备份或运行日志纳入 Git。

历史根日志曾于 P1-V3 测试中变化，本报告只说明本轮前后未变，不抹去旧事件。
