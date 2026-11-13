# G0-1 两个独立扫描问题的分离记录

日期：2026-11-13  
目的：防止把“输出体积/ENOBUFS”与“封印路径覆盖缺失”混为一个问题，也防止用
缓冲区、边数上限或独立测试冒充封印分析修复。

## 问题 A：Git 门禁输出体积与 `scanner_enobufs`

| 项 | 内容 |
|---|---|
| 编号 | `G0-1-A-GATE-ENOBUFS` |
| 状态 | **OPEN（未修复）** |
| 现象 | `git commit` 前门禁报 `scanner_enobufs`；兼容模式放行并警告 |
| 根因 | 门禁 `spawnSync` maxBuffer 64 MiB；全仓 `scan --deep --json` 输出 362,973,435 bytes，其中 `callGraph.factsV1` 228,924,639 bytes / 100,000 条边 |
| 证据 | `evidence/gate0/g01-flow/git-gate-enobufs.txt` / `.json` |
| 候选补偿 | `MIMOSA_CALLGRAPH_MAXEDGES=10000` → 35,583,650 bytes，但仍 `truncated=true`、`partial` |
| 候选补偿状态 | **未批准、未使用**；需要 G0-1 正式批准与覆盖边界说明 |
| 可接受修复 | 厂商提供省略 `factsV1.edges` 的 gate/summary JSON、结果写文件、流式解析或受支持的配置方式，且不丢失 findings/coverage |
| 验收条件 | 大型仓库上门禁完整完成，输出不截断、findings 与 coverage 完整；或批准的补偿控制有明确覆盖边界与风险声明 |
| 非验收 | 单纯扩大缓冲区不算修复（仍可能 OOM/超时）；静默截断风险证据不算修复；10k 边上限未批准不算通过 |

补充调查（2026-11-13）：CLI `scan` 帮助只提供 `--json` / `--sarif`，未发现
`--output`、`--summary`、流式或 gate 专用精简模式；README/manifest 只说明
git gate 在 commit/push 前运行 L3 深度审计，未给出输出落盘/流式配置。
`security-scan` 有 `--output-dir`，但 git gate 不使用该命令。因此问题 A
目前没有已文档化的官方规避方式，需要供应商提供或正式批准补偿。

## 问题 B：封印扫描不消费 Java 路径分析

| 项 | 内容 |
|---|---|
| 编号 | `G0-1-B-SEALED-PATH-COVERAGE` |
| 状态 | **BLOCKED（未修复）** |
| 现象 | `scan --deep` 有 21 symbols / 23 edges；`security-scan run --deep` 的 `pathAnalysis=not_applicable`、0/0/0、0 findings |
| 根因 | 封印投影 `buildCoverage` 的 `threatModel`/`pathAnalysis` 只取 `project_model`/`business_logic_evidence`（TS/JS/Python）；未消费 `callGraph.factsV1`，也未运行 IR enforce |
| 证据 | `G0-1_PIPELINE_LOSS_ANALYSIS.md`、`evidence/gate0/g01-flow/sealed-*.json`、`repro-with-sink-sealed-*` |
| 正向对照 | `scan --stdin java --ir-mode enforce --chains` 对 sink 2 high；安全/白名单 0 |
| 可接受修复 | 封印扫描消费 `callGraph.factsV1` 并报告 functions/edges/status，或运行 IR enforce 并映射 traces/findings；或明确 `unsupported:java` 并写入 gaps |
| 验收条件 | 封印 coverage 能反映 Java 调用图事实或明确声明不支持；`completeness`/`gaps` 不再把 0 路径分析隐藏为 `not_applicable` |
| 非验收 | 扩大缓冲区、调整边数上限、增加独立测试、通过 IR enforce 单测，都不算修复封印分析缺口；不得据此标记 G0-1 PASS |

## 独立性矩阵

| 动作 | 问题 A | 问题 B |
|---|---|---|
| 增大 maxBuffer | 可能暂时缓解 A | 无影响 |
| `MIMOSA_CALLGRAPH_MAXEDGES` 上限 | 缓解输出体积，但引入截断 | 无影响 |
| 运行 IR enforce 单测 | 无影响 | 只证明引擎能力，不证明封印投影 |
| 修改 `buildCoverage` 消费 facts | 可能增加输出，需配合 A | 直接修复 B 的投影 |
| 封印扫描运行 IR enforce | 增加输出，需配合 A | 修复 B 的路径来源 |
| 明确 `unsupported:java` | 无影响 | 可接受的最小诚实修复 |

## 当前判定

- A：**OPEN**，等待厂商正式支持或 G0-1 补偿批准。
- B：**BLOCKED**，等待厂商修复或正式批准补偿控制。
- 两者都不能用“隔离工程控制通过”替代；`ISOLATED_ENGINEERING_CONTROLS_VERIFIED`
  不是 `G0_PASS`，也不是 `RELEASE_APPROVED`。
- 供应商材料见 `MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md`；隔离控制见
  `ISOLATED_ENGINEERING_CONTROLS_REPORT.md`。

## 2026-11-13 新安全方案提案

`GATE0_SECURITY_ACCEPTANCE_REFACTOR_PROPOSAL.md` 已提交独立于 Mimosa 的
安全验收方案与证据；`SECURITY_ACCEPTANCE_VERIFIED` 只表示新方案在所列控制上
通过，A/B 状态不变：**A OPEN、B BLOCKED、G0-1 BLOCKED**。真实 Git Hook 未替换。
