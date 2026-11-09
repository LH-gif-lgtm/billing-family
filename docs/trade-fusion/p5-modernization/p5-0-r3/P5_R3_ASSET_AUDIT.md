# P5-0-R3 受保护资产复核

2026-11-09 只读哈希复核：

- `docs/trade-fusion/p4-r5-closure-r1/evidence/r3-final-after/protected-assets.csv` 所列六个正式资产，按当前文件 SHA-256 逐项比较：**6/6 一致，0 缺失**。包括 `data/billing.db`、`dist/Billing/data/billing.db`、两套发行目录中的 EXE/JAR；未通过数据库连接打开。
- 同一证据目录 `legacy-hash-check.csv` 的 112 条原始文件路径，相对 `C:\Users\L.L\Desktop\小管家商贸通` 重新计算 SHA-256：**112/112 一致，0 差异，0 缺失**。最初若以 billing 工作区作相对基准会全部找不到；已按 `PROTECTED_ASSETS.md` 指定的原始根目录纠正，不把路径错误误报成哈希损坏。
- 根 `logs/` 仍为 31 个文件；现有 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/` 未清理或覆盖。构建与测试仅使用 `target/` 和系统临时库。
- 没有连接 `%LOCALAPPDATA%\Billing`，没有修改 `dist/Billing/`、`release-personal/Billing/`、历史迁移、旧商贸通原件。不推送远程。

本文件记录的是六个关键哈希与旧原件清单核验，不冒充对整个发行目录每个文件的逐一复核。提交前后还应再次执行 `git status` 和敏感文件审计。
