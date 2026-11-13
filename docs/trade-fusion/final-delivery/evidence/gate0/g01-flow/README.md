# G0-1 分析链路证据（2026-11-13）

本目录保存 G0-1 丢失点定位的原始输出。分析结论见
`../../G0-1_PIPELINE_LOSS_ANALYSIS.md`。

## 文件

| 文件 | 内容 |
|---|---|
| `scan-deep.json` | 8 文件 Java 样例（无 sink）的普通 deep scan；21 symbols / 20 edges |
| `scan-deep-with-semgrep-core.json` | 显式设置 `MIMOSA_SEMGREP_CORE_PATH` 后复跑；与上一文件 SHA-256 相同 |
| `sealed-coverage.json` | 同一 8 文件目录的封印扫描 coverage；`pathAnalysis` 为 0 |
| `sealed-findings.json` | 封印扫描 findings；0 条 |
| `sealed-manifest.json` | 封印扫描 manifest |
| `sealed-report.md` | 封印扫描 report 投影 |
| `repro-with-sink-scan-deep.json` | 9 文件复现（含危险 sink）的普通 deep scan；21 symbols / 23 edges |
| `repro-with-sink-sealed-coverage.json` | 9 文件复现的封印 coverage；`pathAnalysis` 仍为 0 |
| `repro-with-sink-sealed-findings.json` | 9 文件复现的封印 findings；0 条 |
| `repro-with-sink-sealed-manifest.json` | 9 文件复现的 manifest |
| `repro-with-sink-sealed-report.md` | 9 文件复现的 report |
| `enforce-sink.json` | IR enforce 对危险 sink：2 条 high（安全风险、SQL 注入） |
| `enforce-safe.json` | IR enforce 对 `PreparedStatement ?`：0 条 |
| `enforce-whitelist.json` | IR enforce 对白名单：0 条 |
| `enforce-constant-sql.json` | IR enforce 对常量 SQL：0 条 |
| `enforce-builder-only.json` | IR enforce 对仅拼接、无 sink：0 条 |
| `enforce-entry-only.json` | IR enforce 对仅入口：0 条 |
| `ir-enforce-summary.json` | 上述 enforce 结果的机器可读汇总 |
| `summary.json` | 全部关键指标汇总 |
| `repro-output.txt` | `Repro-G01-JavaFlow.ps1` 的成功输出 |
| `hook-block.txt` | 写入门禁阻断 SQL 注入 sink 的原始观察 |
| `semgrep-entry.txt` | Semgrep 托管入口、core、Python 模块入口的对照 |
| `git-gate-enobufs.txt` / `.json` | Git 门禁 `scanner_enobufs` 实测：全仓输出 346 MiB、100k 边；10k 边补偿 33.9 MiB 但仍 partial |
| `fixture/*.java.txt` | 合成样例；不进入产品构建、不执行、不连接数据库 |

## 样例数据流

```text
FlowEntry.main(args[0])
  -> FlowService.run(user)
    -> FlowRepository.find(user)          // 拼接 SQL
      -> SqlRunner.select(sql)            // 危险 sink，仅 .txt 证据
SafeService -> SafeRepository             // PreparedStatement ? 安全对照
WhitelistService -> ReportRepository      // 白名单 + 常量 SQL 对照
```

`SqlRunner.java` 未落盘：仓库写入门禁已按 SQL 注入阻断，记录见
`hook-block.txt`。`Repro-G01-JavaFlow.ps1` 只在 `%TEMP%` 隔离目录中把
`.java.txt` 复制为 `.java`，不写入仓库、不提交、不执行。

## 关键结果

普通 deep scan（8 文件，无 sink）：

```text
callGraph.available=true
callGraph.completion=completed
factsV1.coverage.status=partial
factsV1.coverage.reasons=ambiguous-call-target, ir-module-partial, unresolved-call-target
factsV1.coverage.discoveredSymbols=21
factsV1.coverage.emittedEdges=20
project_model=not_applicable / typescript_javascript_not_present
business_logic_evidence=not_applicable / typescript_javascript_not_present
```

封印 security-scan（8 文件）：

```text
completeness=partial
runStatus=inconclusive
pathAnalysis.status=not_applicable
pathAnalysis.observed.functions=0
pathAnalysis.observed.callEdges=0
pathAnalysis.observed.traces=0
findingCount=0
gaps=[调用图部分不完整...]
```

9 文件复现（含 sink）：

```text
normal: symbols=21 edges=23
sealed: pathAnalysis=not_applicable functions=0 callEdges=0 findings=0
```

IR enforce（写入门禁同款命令）：

```text
sink (SqlRunner.java)      -> 2 high, exit 2
safe (PreparedStatement)   -> 0, exit 0
whitelist (allowlist)      -> 0, exit 0
constant SQL               -> 0, exit 0
tainted builder only       -> 0, exit 0
entry only                 -> 0, exit 0
```

Git 门禁 `scanner_enobufs`：

```text
hook maxBuffer=64 MiB
full deep scan output=362,973,435 bytes (346 MiB)
callGraph facts=228,924,639 bytes, 100,000 edges, truncated=true
MIMOSA_CALLGRAPH_MAXEDGES=10000 -> 35,583,650 bytes (33.9 MiB)
but still partial/truncated (edge-limit-exceeded) -> compensation only
```

## 复现

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\trade\Repro-G01-JavaFlow.ps1
```

脚本把 `fixture/*.java.txt` 复制到 `%TEMP%` 下的隔离目录，运行 deep scan、
sealed scan 和 IR enforce 对照，断言：

- 普通扫描 `emittedEdges > 0`；
- 封印扫描 `pathAnalysis.functions==0`、`callEdges==0`、findings 为 0；
- IR enforce 对 sink 至少 1 条 high；
- IR enforce 对安全/白名单对照 0 条。

成功输出 `G01_PIPELINE_REPRODUCED`，失败退出 2。

## 边界

- 未读取真实账本、`%LOCALAPPDATA%\Billing`、`data/billing.db` 或真实小管家 MDB。
- 未修改厂商 Mimosa 发布包、密封规则或原始证据。
- `scan-deep-with-semgrep-core.json` 与默认输出相同，说明 Semgrep core 入口不是
  `pathAnalysis=0` 的直接原因。
- G0-1 仍 BLOCKED；本证据不能用于自行标记 PASS。
