# P5-0-R3 接管基线

- 日期：2026-11-09；分支 `feature/trade-fusion-p4-r1-closure`；初始 HEAD `3a39ebeb1f1ed09e9d4fe280e267466b517dbd32`。
- 开工时已跟踪/暂存修改均为 0；未跟踪目录为 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`、`docs/trade-fusion/p5-modernization/`。P5 文档为先前工作成果，不当作垃圾清理。
- `Migrator` 当前注册 V1–V17；V9 为成本引擎，V17 为库存读模型和权限种子。正式 Schema 不变。本轮只用 `TempDb` 创建隔离 SQLite。
- 财务旧服务五公开读入口此前只检查调用方传入的操作员权限；估值调用 `allPools()`，无 COST/仓过滤。R2 在隔离库实证无会话读数；未发现商贸 GUI 调用。
- 当前成本引擎仅有 `MOVING_AVERAGE` 和 `FIFO`；`weighted_fifo` 未找到原始数学定义。
- 历史 R2 完整回归为 1261/0/0/17；它不是本轮执行结果。本轮结果见 `P5_R3_REGRESSION_REPORT.md`。
- 保护边界：`data/`、`dist/Billing/`、`release-personal/Billing/`、旧商贸通 112 原件、根 `logs/` 均只读；不 push、不重置/清理用户目录。

参见 R2 的 `P5_R2_BASELINE_RECHECK.md`、`P5_R2_FINANCIAL_REPORT_AUTH_AUDIT.md` 和 `P5_R2_COST_ALGORITHM_AUDIT.md`，保留其历史结论。
