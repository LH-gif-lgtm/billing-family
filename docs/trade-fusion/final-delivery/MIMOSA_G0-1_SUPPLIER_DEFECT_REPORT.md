# Mimosa 1.0.3 技术缺陷报告：Java `security-scan` 路径分析不消费 callGraph facts，Git 门禁大输出 ENOBUFS

状态：**待提交**。当前没有已配置且获授权的供应商渠道，本文件不代表已向维护方提交。  
报告日期：2026-11-13  
报告方：Billing × 小管家商贸通项目（隔离开发环境）  
组件：Mimosa 1.0.3（ZCode 插件托管 CLI）  
平台：Windows 11 x64；Node.js（宿主）；Java 21；Semgrep 1.136.0（托管运行时）

## 1. 摘要

在最小合成 Java 项目上可稳定复现两个独立问题：

1. **封印扫描路径覆盖缺失**：`scan --deep` 能生成真实 Java 跨文件调用图
   （21 symbols / 23 edges），但同一目录的 `security-scan run --deep`
   的 `pathAnalysis` 恒为 `not_applicable`（functions=0、callEdges=0、
   traces=0），findings=0。封印投影只从 `project_model` /
   `business_logic_evidence` 取威胁模型与路径分析，而这两个引擎只支持
   TypeScript/JavaScript/Python；Java 的 `callGraph.factsV1` 未被消费。
2. **Git 门禁 ENOBUFS**：门禁执行
   `scan <repo> --deep --no-deps --json --fail-on none`，`spawnSync`
   maxBuffer 为 64 MiB；本仓库默认输出 362,973,435 bytes（346 MiB），
   其中 `callGraph.factsV1` 为 228,924,639 bytes（100,000 条边），
   门禁必然报 `scanner_enobufs`。

两者相互独立：扩大缓冲区或降低边数上限只影响问题 2，不会修复问题 1；
增加独立测试也不能替代封印分析覆盖。

## 2. 环境

| 项 | 值 |
|---|---|
| Mimosa CLI | 1.0.3（`dist/cli.js` 引导的受保护载荷） |
| 宿主 | ZCode（Windows 11 10.0.26100 x64） |
| Node | 宿主自带 node（`process.execPath`） |
| Java | 21 |
| Semgrep | 1.136.0（托管运行时，`semgrep-core.exe` 可执行） |
| 样本 | 9 个合成 Java 文件，无真实业务数据、无网络、无数据库连接 |

样本只使用 `java.sql` 接口形状和合成连接占位；`Db.open()` 直接抛异常，
任何代码都不会真正连接数据库。危险 sink 文件仅作为 `.java.txt` 证据保存，
在隔离临时目录中才复制为 `.java`；仓库写入门禁已正确阻断该文件。

## 3. 最小复现样例

数据流：

```text
FlowEntry.main(String[] args)          // 外部输入 args[0]
  -> FlowService.run(user)
    -> FlowRepository.find(user)       // 字符串拼接 SQL
      -> SqlRunner.select(sql)
        -> Statement.executeQuery(sql) // 危险汇点

SafeService.run(user)
  -> SafeRepository.find(user)         // PreparedStatement + ? 参数绑定（安全对照）

WhitelistService.run(period)
  -> WhitelistService 白名单校验
  -> ReportRepository.load(period)     // 仅常量 SQL（安全对照）
```

关键文件（完整文件见附件 `fixture/*.java.txt`）：

```java
// FlowEntry.java
public static void main(String[] args) throws Exception {
    String user = args[0];
    FlowService.run(user);
    SafeService.run(user);
    WhitelistService.run(user);
}
```

```java
// FlowRepository.java
String query = "SELECT * FROM users WHERE name='" + user + "'";
return SqlRunner.select(query);
```

```java
// SqlRunner.java（危险 sink）
public static ResultSet select(String sql) throws Exception {
    Connection connection = Db.open();
    Statement statement = connection.createStatement();
    return statement.executeQuery(sql);
}
```

```java
// SafeRepository.java（安全对照）
PreparedStatement statement =
    connection.prepareStatement("SELECT * FROM users WHERE name = ?");
statement.setString(1, user);
return statement.executeQuery();
```

## 4. 复现步骤与结果

### 4.1 Java deep scan 有真实跨文件边

```powershell
mimosa scan <sample-dir> --deep --json
```

观测：

```text
runStatus=inconclusive
callGraph.available=true
callGraph.completion=completed
factsV1.coverage.status=partial
factsV1.coverage.reasons=[ambiguous-call-target, ir-module-partial,
                          unresolved-call-target]
factsV1.coverage.scannedFiles=9
factsV1.coverage.discoveredSymbols=21
factsV1.coverage.emittedEdges=23
factsV1.coverage.truncated=false
```

代表性边：

```text
FlowRepository.java#find -> external:SqlRunner.select
WhitelistService.java#run -> ReportRepository.java#load
ReportRepository.java#load -> Db.java#open
```

注意：`SqlRunner.select` 被标为 external，是因为 sink 文件在仓库中未落盘；
在隔离临时目录的 9 文件复现中，调用边和污点检测均成立（见 4.2）。

### 4.2 Java IR enforce 正负例

写入门禁使用的命令（候选内容经 stdin 输入，项目上下文为 9 文件样本）：

```powershell
mimosa scan --stdin java --json --ir-mode enforce --fail-on high `
  --no-ignore-comments --chains <sample-dir> < SqlRunner.java.txt
```

结果：

```text
exit=2
count=2
blocking=true
[high] 安全风险    line 17
[high] SQL 注入    line 17
```

同一命令的对照：

| 输入 | findings | 预期 | 结果 |
|---|---|---|---|
| `SqlRunner.java`（危险 sink） | 2 high | 命中 | PASS |
| `SafeRepository.java`（`?` 参数绑定） | 0 | 不命中 | PASS |
| `WhitelistService.java`（白名单） | 0 | 不命中 | PASS |
| `ReportRepository.java`（常量 SQL） | 0 | 不命中 | PASS |
| `FlowRepository.java`（仅拼接、无 sink） | 0 | 不命中 | PASS |
| `FlowEntry.java`（仅入口） | 0 | 不命中 | PASS |

这说明 Java 跨文件污点、JDBC sink 规则和安全对照均工作正常。

### 4.3 封印扫描不消费 Java 路径

```powershell
mimosa security-scan run <sample-dir> --deep --json --output-dir <repo外目录>
```

观测：

```text
completeness=partial
runStatus=inconclusive
source={selectedFiles:9, parsedFiles:9, readFailures:0, parseFailures:0}
threatModel={status:not_applicable, entryPoints:0, principals:0,
             authorizationSurfaces:0}
findingDiscovery={status:not_applicable, findings:0}
pathAnalysis={status:not_applicable, functions:0, callEdges:0, traces:0}
findingCount=0
gaps=["调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整"]
```

封印 coverage 中没有任何字段反映 21 个 symbol / 23 条边，也没有反映
IR enforce 已能检测到的 2 条 high。

## 5. 预期行为与实际行为

### 5.1 问题一：封印路径覆盖缺失

**预期（任选其一，需明确文档化）：**

- `security-scan` 的 `pathAnalysis` / `callGraph` 阶段消费
  `callGraph.factsV1`：至少报告 `functions=discoveredSymbols`、
  `callEdges=emittedEdges`、`status=factsV1.coverage.status`；
- 或运行写入门禁同款 IR enforce，并把 traces/findings 纳入封印产物；
- 若 Java 路径分析不在支持范围，明确报告
  `unsupported:java` / `language_not_supported:java`，而不是
  `not_applicable` + 0 观测值，并在 `gaps` 中说明。

**实际：**

- `pathAnalysis=not_applicable`、0/0/0，findings=0；
- `gaps` 只描述 callgraph partial，没有“Java 路径分析不可用”的说明；
- `completeness=partial` 只由 `callgraph_fact_partial` 触发，
  `not_applicable` 不计入 `coreEnginesIncomplete`。

### 5.2 问题二：Git 门禁 ENOBUFS

**预期：**

- Git 门禁在大仓库上能完成，或至少在不丢失 findings 的前提下使用
  精简/流式/落盘输出；
- 若无法完成，应明确报告覆盖缺口与后续动作，而不是仅报
  `scanner_enobufs`。

**实际：**

```text
hook spawnSync maxBuffer = 64 MiB
full output = 362,973,435 bytes
callGraph field = 228,924,639 bytes
scannedFiles=737, discoveredSymbols=18,890
emittedEdges=100,000（默认上限）, truncated=true
reasons 包含 edge-limit-exceeded
```

门禁在 64 MiB 处失败，按兼容策略放行 commit，并提示“不要宣称项目安全”。

## 6. 根因分析（基于只读行为观察）

### 6.1 两条命令共用审计核心，但封印投影选错数据源

- `scan --deep` 与 `security-scan run` 都调用同一 `auditProject`；
- 审计返回值含 `callGraph`、`projectModel`、`businessLogic`、
  `businessLogicEvidence`；
- `buildCoverage` 的 `threatModel` 取自 `projectModel`，
  `pathAnalysis` 取自 `businessLogicEvidence.graph`；
- `projectModel` 只筛选 `.ts/.tsx/.js/.jsx` 和 `.py`，Java 不在其中；
- `callGraph` 虽在审计返回值中，但 `buildCoverage` 和
  `collectFindings` 都没有读取 `callGraph.factsV1`。

### 6.2 Java IR 的 partial 是适配器固定值

- Java Security IR 由 `buildSemgrepGenericSecurityIr` 构建；
- Semgrep generic AST 路径成功时，coverage 仍固定为
  `partial`，reason 含 `semgrep_generic_ast_structured_partial:java`、
  `generic_ast_no_cfg_or_full_binding:java`；
- Semgrep core 不可用时退回结构化 token 前端，coverage 同样固定为
  `partial`，reason 含 `structured_token_frontend:java`、
  `structured_subset_no_full_binding:java`；
- 因此 `buildIrCallGraphFacts` 必加 `ir-module-partial`，
  Java 调用图在当前适配器下按设计永远是 partial。

### 6.3 Git 门禁输出体积结构性问题

- 门禁 JSON 含完整 `factsV1.edges`（10 万条、每条约 1.6–3.0 KiB），
  不是只含 findings/coverage；
- 64 MiB maxBuffer 在本仓库必然被突破；
- 10,000 条边上限可把输出降到 35,583,650 bytes（33.9 MiB），但仍
  `truncated=true`、`partial`，属于补偿而非修复。

## 7. 最小修复边界（建议）

1. **封印投影消费 callGraph facts**：在 `buildCoverage` 增加
   `callGraph` 阶段，或扩展 `pathAnalysis`：
   `functions=discoveredSymbols`、`callEdges=emittedEdges`、
   `status=factsV1.coverage.status`，并保留 `reasons`。
2. **封印扫描运行 IR enforce**，或消费其 dataflow facts，并把命中映射为
   `pathAnalysis.traces` / findings。
3. **区分 `not_applicable` 与 `unsupported`**：语言存在但阶段不可用时，
   报告 `unsupported` / `partial`，reason 为 `language_not_supported:java`，
   并写入 `gaps`。
4. **Git 门禁 summary/流式输出**：提供省略 `factsV1.edges` 的 gate JSON
   模式，或流式解析子进程输出；门禁只需要 findings/coverage/issue codes。
5. **Windows 托管运行时 core 发现**：`locateSemgrepCore` 当前扫描
   `lib/pythonX.Y/site-packages`；托管运行时实际为 `Lib/site-packages`。
   建议支持 Windows 布局或在托管运行时设置 `MIMOSA_SEMGREP_CORE_PATH`。
6. **Semgrep console entry**：`pysemgrep.exe`/`semgrep.exe` 在本机 exit 1
   且无 stderr；`python -m semgrep` 可用（已弃用）。请给出 Windows 受支持
   入口与 Mimosa 的回退策略。

## 8. 需要供应商回答的准确问题

已自行调查：`scan` 帮助只提供 `--json` / `--sarif`，未发现 `--output`、
`--summary`、流式或 gate 专用精简模式；README/manifest 只说明 git gate 在
commit/push 前运行 L3 深度审计，未给出输出落盘/流式配置。`security-scan`
有 `--output-dir`，但 git gate 不使用该命令。因此以下问题请给出官方结论。

1. `security-scan` 是否设计为支持 Java 路径分析？若是，为什么
   `buildCoverage` 不消费 `callGraph.factsV1`、也不运行 IR enforce？
   若不是，为什么 IR enforce 能检测同一 Java 跨文件 sink？
2. 封印扫描中让 Java 路径分析生效的**受支持命令/配置**是什么？
3. `ir-module-partial` 对 Java 是否为固定设计值？如果是，官方可声明的
   覆盖边界是什么？是否有计划升级 Java 前端？
4. `pathAnalysis.not_applicable` 对“语言存在但阶段不支持”的项目是否为
   预期语义？是否会改为 `unsupported` 并在 `gaps` 中说明？
5. Git 门禁是否有官方支持的**精简输出/结果写文件/流式扫描/配置**方式？
   是否可以在不丢 findings 的前提下省略 `factsV1.edges`？
6. `MIMOSA_CALLGRAPH_MAXEDGES` 是否可作为受支持的补偿控制？其覆盖边界
   和风险声明应如何写？
7. `MIMOSA_SEMGREP_CORE_PATH` 是否为受支持的配置？为什么 Windows 托管
   运行时的 `Lib/site-packages` 不被自动发现？
8. `pysemgrep.exe` / `semgrep.exe` 在 Windows 上 exit 1 且无 stderr 的
   根因与修复版本？`python -m semgrep` 是否可作为受支持回退？
9. 能否用本报告附件的最小样例复现，并给出修复版本/时间表？

## 9. 附件与证据

本报告只引用合成证据，不含用户私人数据、真实账本、密钥或完整仓库内容。

| 证据 | 路径 |
|---|---|
| 8 文件 deep scan | `evidence/gate0/g01-flow/scan-deep.json` |
| 9 文件 deep scan（含 sink） | `evidence/gate0/g01-flow/repro-with-sink-scan-deep.json` |
| 封印 coverage/findings | `evidence/gate0/g01-flow/sealed-*.json`、`repro-with-sink-sealed-*` |
| IR enforce 正负例 | `evidence/gate0/g01-flow/enforce-*.json`、`ir-enforce-summary.json` |
| 写入门禁阻断记录 | `evidence/gate0/g01-flow/hook-block.txt` |
| Git 门禁 ENOBUFS | `evidence/gate0/g01-flow/git-gate-enobufs.txt` / `.json` |
| 最小复现脚本 | `tools/trade/Repro-G01-JavaFlow.ps1` |
| 分析全文 | `G0-1_PIPELINE_LOSS_ANALYSIS.md` |

复现脚本只把 `.java.txt` 复制到 `%TEMP%` 隔离目录，不写入仓库、不执行、
不连接数据库；运行结束默认删除临时目录。

## 10. 数据与安全声明

- 未读取真实账本、`%LOCALAPPDATA%\Billing`、`data/billing.db` 或真实小管家
  MDB；未使用任何真实客户数据。
- 未修改 Mimosa 发布包、密封规则或原始证据；未重新引入命令字符串包装器。
- 危险 sink 文件被仓库写入门禁正确阻断，仅以 `.java.txt` 证据形式保存。
- 本报告不代表 G0-1 已通过、项目已安全或可以发行；G0-1 仍为 BLOCKED。
