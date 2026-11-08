# P4-R5-CLOSURE-R1 — P0 现场基线

核验日期：2026-11-08。当前阶段：**P0 已完成现场核验；整体 BLOCKED，不是库存收口 PASS**。

## 1. 代码现场

- 分支：`feature/trade-fusion-p4-r1-closure`。
- 本次产品代码/起始 HEAD：`8578531b03df6a1961b88ec04cad612862a168b1`。
- 相对任务书 `26201f8`，仅增加 `docs/trade-fusion/PROJECT_HANDOFF_SUMMARY.md`，没有业务代码变化。
- 开始时无 tracked 修改；原有三个 untracked 目录为 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`。均未改动、未暂存。
- `billing-phase4-complete` 仍指向 `92f4f0de654216a1c243fbe4d3ca963086002985`；不移动标签。
- `AppVersion.SCHEMA_VERSION=15`；八个独立临时库实际均为 91 张非 SQLite 内部表。
- 本轮没有修改 `src/`、`pom.xml`、迁移、正式发行包和真实账本。

## 2. 本次基线运行（不冒充最终回归）

```text
命令：mvn -B verify
产品代码：8578531b03df6a1961b88ec04cad612862a168b1
结果：BUILD SUCCESS / exit 0
Tests run: 1182, Failures: 0, Errors: 0, Skipped: 10
结束：2026-11-08T18:17:48+08:00
耗时：04:46 min
```

160 份 Surefire XML 独立汇总与命令结果一致；见 `evidence/p0-after/existing-test-reports.csv`。
原始控制台日志留在本地 `evidence/p0-before/maven-verify.log`（忽略的运行日志，不纳入提交）。
本次没有执行 `clean`，避免清理既有构建现场；P9 的 `mvn -B clean verify` **仍待执行**。
没有将独立诊断加进 1182 的测试数，没有将跳过 GUI 视为本轮通过。

开始时现存 XML 汇总是 1179/0/0/2，而不是 1182/0/0/10，原因是先前 GUI 专项覆盖了同名 suite 报告（仅含部分方法）；这不是代码删除了 3 项测试。重新运行后恢复完整 1182。

### 十项跳过

- `BackupPathMigrationReconciliationTest` 的 `t12InternalSymbolicLinkWithMatchingShaIsRejected`、`t12ExternalSymbolicLinkWithMatchingShaIsRejected`：创建符号链接的环境条件未满足。不得据此宣称链接攻击防护实测通过。
- `TradeGuiE2ETest` 八个 opt-in 方法：采购、销售、付款、退货退款、合并退款/质量、退货退款分页、资金性能、调拨。环境变量 `BILLING_P4_R2_GUI_DIR` 未设置；本轮未执行前台操作。
- 方法名清单：`evidence/p0-after/existing-skipped-tests.csv`。

## 3. P0 补充诊断

`tools/trade/probes/InventoryClosureProbe.java` 是**审计复现器**，不是放宽预期后的回归测试。
每个场景自动新建临时 SQLite；不接受账本路径，不读取真实凭据，不启动 GUI。
八个场景均记录 expected/actual；发现差异主动以 exit 1 结束。

本次结果：**8 场景、8 DIFFERENCE、exit 1**。详细解释见 `P4_R5_CLOSURE_GAP_AUDIT.md`；抽取的原始输出见 `evidence/P0_PROBE_RESULTS.txt`。
这些结果证明现有边界有缺陷，不证明产品通过验收。

## 4. 保护与工具条件

- 正式/保留发行目录、根 data/backup/logs/config 共 657 个文件，前后哈希/长度/文件清单一致。
- 6 个关键资产与历史登记一致；根日志 31 个未变化；旧原件 112/112 哈希一致。
- `%LOCALAPPDATA%\Billing` 未打开数据库连接、未启动；不声称已对该目录额外做全文件哈希审计。
- 本轮没有读取三个用户 untracked 目录的内容。
- 当前会话未提供 Mimosa 接口，PATH 未发现 `mimosa`；未执行新深扫。旧扫描不能代替本次结果，Hook 仍 `NOT_VERIFIED`。
- 上下文检索 CLI `brv` 不可用；以当前 Git、源码、隔离数据库结果为准，未安装工具、未上传工程。

## 5. 继续开发前的明确事项

见 `P4_R5_MINIMAL_DESIGN_REVIEW.md`：商品分类与预留没有现成业务来源；仓库级权限缺少模型；会话校验位于 UI 辅助层而不是共享业务服务。
已向用户请求必要扩展的设计/实施确认；未收到回复前只完成 P0 证据，不先行修改共享权限/成本接口或 V16。
