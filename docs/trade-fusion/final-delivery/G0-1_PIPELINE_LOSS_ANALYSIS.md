# G0-1 分析链路丢失点定位报告

日期：2026-11-13  
范围：Mimosa 1.0.3（插件托管 CLI）在 Java 跨文件样例上的
`scan --deep` 与 `security-scan run --deep` 对照。  
约束：未修改厂商发布包、密封规则或原始证据；仅内存内只读解密检查 CLI
实现，并用隔离合成样例复跑。

## 1. 结论先行

**普通 deep scan 的 Java 跨文件调用图事实已经生成，但封印扫描的
`pathAnalysis` 投影完全不读取这份事实。**

- `scan --deep` 在 8 个 Java 文件上产出
  `discoveredSymbols=21`、`emittedEdges=20`，其中包含真实的项目内跨文件边
  （如 `WhitelistService.run → ReportRepository.load`）。
- 同一目录的 `security-scan run --deep` 仍输出
  `pathAnalysis.status=not_applicable`、
  `functions=0`、`callEdges=0`、`traces=0`，
  `findingCount=0`，`completeness=partial`、`runStatus=inconclusive`。
- 把危险 sink 也放入 9 文件复现后，普通 deep scan 有
  `discoveredSymbols=21`、`emittedEdges=23`，但 sealed scan 仍是
  `functions=0`、`callEdges=0`、`findingCount=0`。
- 同一原生引擎在 **IR enforce 模式**（`--ir-mode enforce` + `--chains <project>`）
  下能对这个 sink 产出 2 条 high finding（`安全风险`、`SQL 注入`），
  而参数绑定安全对照与白名单对照均为 0 finding。写入门禁使用的正是这条
  enforce 路径；`security-scan` **没有运行它**。
- 两个命令共用同一个审计核心 `auditProject`（内部名 `eCe`）；
  差异发生在最后的封印投影 `buildSecurityScanBundle` →
  `buildCoverage`（内部名 `PYe` → `YWt`）。
- `buildCoverage` 只从 `project_model` 取 `threatModel`、从
  `business_logic_evidence` 取 `pathAnalysis`；这两个引擎只识别
  TypeScript/JavaScript 与 Python。Java 的调用图在
  `audit.callGraph.factsV1` 里，投影层从未读取它。
- 因此这不是“Java 跨文件分析整体不可用”，也不是源/汇规则缺失。
  写入门禁（同一原生引擎、带项目上下文）已经成功追踪
  `args[0] → FlowService → FlowRepository → SqlRunner.select → executeQuery`
  并阻断 SQL 注入，证明 Java 跨文件污点与 JDBC sink 规则存在。

**G0-1 仍为 BLOCKED。** 本报告只确定了丢失点，并给出供应商可验证的修复点；
不得据此自行标记 PASS。

## 2. 输入与命令

合成样例（`evidence/gate0/g01-flow/fixture/`，全部为 `.java.txt`，不进入
产品构建、不执行、不连接真实数据库）：

| 文件 | 作用 |
|---|---|
| `FlowEntry.java` | 外部输入源：`main(String[] args)` → `args[0]` |
| `FlowService.java` | 跨文件传递 1 |
| `FlowRepository.java` | 跨文件传递 2；拼接 SQL 后交给 sink 方法 |
| `SqlRunner.java` | 危险汇点：`Statement.executeQuery(sql)`（仅证据文本） |
| `SafeService.java` / `SafeRepository.java` | 参数绑定安全对照（`PreparedStatement` + `?`） |
| `WhitelistService.java` / `ReportRepository.java` | 白名单 + 常量 SQL 对照 |
| `Db.java` | 合成连接占位，不执行 |

实际扫描的 8 个文件中不含 `SqlRunner.java`：仓库写入门禁正确拒绝了该文件，
详见第 6 节。`FlowRepository` 仍保留“外部输入拼接后交给 sink 方法”的
跨文件数据形状，足以验证调用图与投影差异。

命令（PowerShell/Bash 等价）：

```powershell
node <mimosa-cli> scan build/g01-flow --deep --json
node <mimosa-cli> security-scan run build/g01-flow --deep --json --output-dir <repo外目录>
node <mimosa-cli> scan build/g01-flow --deep --json   # 额外设置 MIMOSA_SEMGREP_CORE_PATH 后复跑
```

原始输出：

- `evidence/gate0/g01-flow/scan-deep.json`
- `evidence/gate0/g01-flow/sealed-coverage.json`
- `evidence/gate0/g01-flow/sealed-findings.json`
- `evidence/gate0/g01-flow/sealed-manifest.json`
- `evidence/gate0/g01-flow/scan-deep-with-semgrep-core.json`（与 `scan-deep.json` 逐字节相同）

## 3. 观测对照

### 3.1 普通 deep scan

```text
runStatus=inconclusive
fileCount=8
callGraph.available=true
callGraph.completion=completed
factsV1.coverage.status=partial
factsV1.coverage.reasons=[ambiguous-call-target, ir-module-partial, unresolved-call-target]
factsV1.coverage.scannedFiles=8
factsV1.coverage.discoveredSymbols=21
factsV1.coverage.emittedEdges=20
factsV1.coverage.truncated=false
engines.callgraph={status:partial, reasonCode:callgraph_fact_partial}
engines.project_model={status:not_applicable, reasonCode:typescript_javascript_not_present}
engines.business_logic_evidence={status:not_applicable, reasonCode:typescript_javascript_not_present}
```

代表性跨文件边：

```text
WhitelistService.java#run -> ReportRepository.java#load
ReportRepository.java#load -> Db.java#open
SafeRepository.java#find -> Db.java#open
FlowRepository.java#find -> external:SqlRunner.select   (sink 文件未落盘)
```

### 3.2 封印 security-scan

```text
completeness=partial
runStatus=inconclusive
source={selectedFiles:8, parsedFiles:8, readFailures:0, parseFailures:0}
threatModel={status:not_applicable, entryPoints:0, principals:0, authorizationSurfaces:0}
findingDiscovery={status:not_applicable, findings:0, businessLogicCandidates:0}
pathAnalysis={status:not_applicable, functions:0, callEdges:0, traces:0}
gaps=["调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整"]
findingCount=0
```

注意两处差异：

1. `pathAnalysis` 的 0 不是“扫描了 8 个文件但没有路径”，而是投影层没有
   从 `callGraph.factsV1` 取任何数据；同一审计的调用图有 21 个 symbol、20 条边。
2. `gaps` 只描述 `callgraph_fact_partial`，没有说明“Java 路径分析不可用”。
   `not_applicable` 没有被计入 `coreEnginesIncomplete`，所以路径分析缺失本身
   不会产生覆盖缺口文案。

### 3.3 9 文件复现（危险 sink 存在）

`Repro-G01-JavaFlow.ps1 -KeepTemp` 把 `fixture/*.java.txt` 全部复制到
`%TEMP%` 隔离目录（含 `SqlRunner.java`），运行同一对命令：

```text
normal: symbols=21 edges=23 coverage=partial
        reasons=ambiguous-call-target, ir-module-partial, unresolved-call-target
        project_model=not_applicable
        business_logic_evidence=not_applicable
sealed: completeness=partial runStatus=inconclusive
        pathAnalysis=not_applicable functions=0 callEdges=0 traces=0
        findings=0
```

即危险 sink 已经在被扫描目录中，封印扫描仍没有路径分析证据，也没有 finding。
原始输出：`repro-with-sink-scan-deep.json`、`repro-with-sink-sealed-*.json`。

### 3.4 IR enforce 对照（同一引擎的实际检测能力）

用写入门禁同款命令，把 sink 内容经 stdin 传入，并给出 8 文件项目上下文：

```powershell
node <mimosa-cli> scan --stdin java --json --ir-mode enforce `
  --fail-on high --no-ignore-comments --chains build/g01-flow `
  < evidence/gate0/g01-flow/fixture/SqlRunner.java.txt
```

结果：

```text
exit=2
count=2
blocking=true
[high] 安全风险    line 17
[high] SQL 注入    line 17
```

同一命令下的对照：

| 输入 | findings | 说明 |
|---|---|---|
| `SqlRunner.java`（危险 sink） | 2 high | 跨文件污点命中 |
| `SafeRepository.java`（`PreparedStatement ?`） | 0 | 参数绑定安全 |
| `WhitelistService.java`（白名单） | 0 | 白名单安全 |
| `ReportRepository.java`（常量 SQL） | 0 | 常量安全 |
| `FlowRepository.java`（仅拼接，无 sink） | 0 | 无汇点不误报 |
| `FlowEntry.java`（仅入口） | 0 | 无汇点不误报 |

原始输出：`enforce-*.json`、`ir-enforce-summary.json`。
这组对照同时回答了“安全对照是否合理”：安全写法没有被误报，危险 sink 只在
enforce 模式被命中。

## 4. 数据流与丢失点

### 4.1 两个命令共用审计核心

`security-scan run` 的 `run` 分支对项目做真实路径解析后调用
`auditProject`（内部名 `eCe`）：

```text
auditProject(project, {depth:"deep", skipSemgrep:<默认>, skipSca:<默认>,
                       allowBuild:false, glm:null})
```

`scan <dir> --deep` 使用同一审计核心并产出
`schemaVersion=mimosa-audit-report/v2`。审计返回值包含：

```text
callGraph              -> mimosa-callgraph-facts/v1（Java 调用图事实）
projectModel           -> mimosa-project-model/v1（仅 TS/JS/Python）
businessLogic          -> 业务逻辑假设（仅由 projectModel 派生）
businessLogicEvidence  -> 路径/证据图（仅由 projectModel 派生）
externalDeep / sca / libScan / reachable ...
```

### 4.2 封印投影只读两个引擎

`buildSecurityScanBundle` 调用 `buildCoverage`。后者的关键赋值是：

```text
threatModel:
  status = phaseStatus(audit.coverage.engines.project_model.status)
  observed.entryPoints = audit.projectModel?.entries.length ?? 0
  observed.principals  = audit.projectModel?.principals.length ?? 0
  observed.authorizationSurfaces = audit.projectModel?.authorizationSurfaces.length ?? 0

pathAnalysis:
  status = phaseStatus(audit.coverage.engines.business_logic_evidence.status)
  observed.functions = audit.businessLogicEvidence?.graph.functions.length ?? 0
  observed.callEdges = audit.businessLogicEvidence?.graph.edges.length ?? 0
  observed.traces    = sum(assessments[].traces.length)
```

`audit.callGraph.factsV1` **没有出现在 `buildCoverage` 的任何字段中**。
`collectFindings` 也只读取 `audit.callGraph.findings`，不读取 `factsV1`。
因此 Java 调用图事实在封印产物中完全丢失。

### 4.3 为什么 `project_model` 对 Java 是 `not_applicable`

`buildProjectModel` 的输入过滤是：

```text
files.filter(path => languageFor(path) !== null)   // languageFor: .ts/.tsx/.js/.jsx
     .concat(files.filter(path => /\.py$/i.test(path)))
```

`languageFor` 只返回 `typescript` 或 `javascript`；`.java` 返回 `null`。
因此 8 个 Java 文件的 `projectModel` 是空模型，coverage 为
`not_applicable`，`threatModel` 与 `business_logic_evidence` 随之
`not_applicable`。这不是 Java 文件解析失败：同一审计的 `callGraph`
明确报告 `scannedFiles=8`、`discoveredSymbols=21`。

### 4.4 为什么调用图是 `partial`

Java 的 Security IR 由 `buildSecurityIr` 路由到
`buildSemgrepGenericSecurityIr`。该适配器有两条路径：

1. 调用 Semgrep core 的 `-dump_ast`，成功后用 generic AST 降低为 IR；
   但返回对象把 coverage 固定为：

   ```text
   status = "partial"
   reasons = [semgrep_generic_ast_structured_partial:java,
              generic_ast_no_cfg_or_full_binding:java, ...]
   ```

2. Semgrep core 不可用时退回结构化 token 前端；同样固定为：

   ```text
   status = "partial"
   reasons = [structured_token_frontend:java,
              structured_subset_no_full_binding:java, ...]
   ```

`buildIrCallGraphFacts` 只要发现任一模块 coverage 不是 `complete`，就加入
`ir-module-partial`；再加上未解析的 JDK/外部调用和歧义目标，最终
`callgraph.status=partial`。也就是说，**Java 调用图在当前适配器下按设计
永远是 partial**，即使样例很小、没有语法错误。

这解释了两个现象：

- 两文件 `Caller/Callee` 样例也报告 `ir-module-partial`；
- 8 文件样例在显式设置 `MIMOSA_SEMGREP_CORE_PATH` 后输出逐字节相同，
  因为 generic AST 路径同样把 coverage 固定为 partial。

### 4.5 为什么安全对照没有误报

`SafeRepository`（`PreparedStatement` + `?`）与
`WhitelistService`/`ReportRepository`（白名单 + 常量 SQL）在普通与封印扫描中
都是 0 finding。这与预期一致：安全对照没有被当成危险路径，说明缺少路径证据
不是“规则把安全写法误判后又被过滤”造成的。

### 4.6 三条管线并不是同一条路径

把上面的观测合并，可以得到三条独立管线：

| 管线 | 入口 | Java 调用图 | Java 污点/路径 | 输出 |
|---|---|---|---|---|
| A. deep 审计 | `scan <dir> --deep` / `security-scan` 内部 `auditProject` | 有（21 symbols/23 edges） | 默认不启用 IR enforce | `callGraph.factsV1` + `coverage.engines` |
| B. IR enforce | `scan --stdin java --ir-mode enforce --chains <project>` | 使用项目上下文 | 有（2 high finding） | 阻塞 finding；写入门禁使用 |
| C. 封印投影 | `security-scan run` 的 `buildCoverage` | 不读取 A 的 facts | 不运行 B | `pathAnalysis` 仅来自 TS/JS/Python 业务逻辑图 |

`security-scan` 只组合了 A 和 C，没有组合 B。A 生成的 Java 调用图事实被 C
丢弃；B 能检测的 Java 污点路径没有进入 A/C 的 coverage 与 findings。
这就是“普通扫描有调用边、封印扫描 pathAnalysis=0”的完整原因。

## 5. 威胁模型与源/汇规则：不是根因

封印扫描的 `threatModel` 为 0，是因为它只从 `projectModel` 派生，而
`projectModel` 不含 Java。源/汇规则本身存在且可工作：

- 写入门禁的最终阻断命令是
  `scan --stdin <lang> --ir-mode enforce --fail-on high --no-ignore-comments --chains <project>`；
- 用同款命令把 `SqlRunner.select(sql)` 的文本经 stdin 输入、以 8 文件项目为
  上下文，复现了 2 条 high finding（`安全风险`、`SQL 注入`）；
- sink 文件本身没有字符串拼接，拒绝原因指向 `statement.executeQuery(sql)`；
- 该判断必须跨 `FlowEntry → FlowService → FlowRepository → SqlRunner`
  追踪 `args[0]` 才能成立；
- 参数绑定、白名单、常量 SQL、仅拼接无 sink、仅入口五种对照均为 0 finding。

因此：

- **源识别存在**（`main(String[] args)` 的 `args[0]` 被追踪）；
- **汇识别存在**（JDBC `executeQuery`）；
- **跨文件传递存在**（否则 sink 文件不会因参数 `sql` 被阻断）；
- **封印投影没有消费这些能力**。

## 6. 写入门禁的对照观察

尝试写入 `build/g01-flow/.../SqlRunner.java` 时，Mimosa PreToolUse hook 返回
`安全风险 / SQL 注入`，并阻断写入。被拒绝的文件内容是：

```java
public static ResultSet select(String sql) throws Exception {
    Connection connection = Db.open();
    Statement statement = connection.createStatement();
    return statement.executeQuery(sql);   // 参数来自 FlowRepository 的拼接
}
```

该文件未落盘；仓库中没有可执行的危险 `.java` fixture。完整记录见
`evidence/gate0/g01-flow/hook-block.txt`。同一内容通过 stdin 交给
`--ir-mode enforce --chains <project>` 也复现了同样的 2 条 high finding，
见 `enforce-sink.json`。这既是“规则有效”的证据，也是“封印投影丢失”的对照：
同一引擎能阻断的路径，封印扫描却没有 `pathAnalysis` 字段来表达。

## 7. Semgrep / MCP / PyCG / `scanner_enobufs`

| 项 | 观察 | 与本丢失点的关系 |
|---|---|---|
| Semgrep 托管状态 | installed/healthy，1.136.0，`pysemgrep.exe` 路径 | 第二意见入口 |
| `pysemgrep.exe --version` | exit 1，stdout/stderr 均为空 | 原生入口不可用；非 Java 路径分析根因 |
| `semgrep.exe --version` | exit 1，stdout/stderr 均为空 | 同上 |
| `semgrep-core.exe -version` | exit 0，1.136.0 | 实际 AST 解析器可用 |
| `semgrep-core.exe -dump_ast` Java | exit 0，合法 AST JSON | generic AST 路径可用 |
| `python -m semgrep --version` | exit 0（提示已弃用） | 唯一可运行的官方模块入口 |
| `MIMOSA_SEMGREP_CORE_PATH` 复跑 | 输出与默认逐字节相同 | Java IR 仍固定 partial；不改变投影 |
| MCP | 未注册；`mcp enable` 失败 | 宿主集成问题，不影响 CLI 覆盖率 |
| PyCG | 面向 Python；未配置 | 不能补 Java 调用图 |
| `scanner_enobufs`（单文件 AST） | `AUe` 把 `ENOBUFS` 映射为 `output_too_large`；maxBuffer 16 MiB，源码上限 128 KiB | 大文件会退回轻量前端，进一步降低覆盖；本例未触发 |
| `scanner_enobufs`（Git 门禁） | 门禁 `spawnSync` maxBuffer 64 MiB；全仓 deep scan 输出 362,973,435 bytes，其中 `callGraph` 228,924,639 bytes、100,000 条边 | 门禁结构性 ENOBUFS，无法得到完整结论；见 7.1 |

### 7.1 Git 门禁 `scanner_enobufs` 的实测

提交 62bc45b 时门禁输出“未得到完整扫描结论（scanner_enobufs）”，随后按兼容
策略继续。只读检查门禁实现后确认其命令为：

```text
spawnSync(node, [cli, "scan", <repo>, "--deep", "--no-deps", "--json",
                 "--fail-on", "none"],
          { timeout: 300000, maxBuffer: 64*1024*1024 })
```

实测全仓默认扫描：

```text
output bytes = 362,973,435 (346 MiB)
callGraph 字段 = 228,924,639 bytes
scannedFiles=737, discoveredSymbols=18,890
emittedEdges=100,000（默认上限）, truncated=true
reasons=[ambiguous-call-target, edge-limit-exceeded, ir-module-partial,
         unresolved-call-target]
callGraph.findings=0
```

即门禁的 JSON 含完整 `factsV1.edges`（10 万条、每条约 1.6–3.0 KiB），
不是只含 findings/coverage；64 MiB 上限在本仓库必然被突破。这是结构性
失败，不是偶发错误。

候选补偿（**未批准、未使用**）：

```text
MIMOSA_CALLGRAPH_MAXEDGES=10000 mimosa scan . --deep --no-deps --json
-> 35,583,650 bytes (33.9 MiB), emittedEdges=10,000, truncated=true,
   status=partial, runStatus=inconclusive
```

10,000 条边可落入 64 MiB，但主动丢弃 90% 调用边，仍然
`edge-limit-exceeded`/`partial`。它只能作为需 G0-1 正式批准的补偿控制，
不能用来宣称完整扫描或 PASS。首选供应商修复是给门禁提供省略
`factsV1.edges` 的 summary JSON（门禁只消费 findings/coverage），或流式解析
子进程输出；单纯提高 maxBuffer 需要约 346 MiB 内存，是最不理想的选项。

证据：`evidence/gate0/g01-flow/git-gate-enobufs.txt` / `.json`。

结论：Semgrep 入口故障会降低第二意见和 generic AST 的成功率，但**不是**
`pathAnalysis=0` 的直接原因；即使显式指向可用的 `semgrep-core.exe`，封印投影
仍然不读取 `callGraph.factsV1`。

## 8. 供应商修复点（最小、可验证）

1. **让封印扫描运行 IR enforce 管线**：`security-scan run` 目前只调用
   deep 审计，不运行写入门禁使用的
   `--ir-mode enforce --chains <project>`。应在封印扫描中对该语言执行
   IR enforce（或消费其已生成的 dataflow 事实），并把命中映射为
   `pathAnalysis.traces` / findings；否则同一引擎能阻断的路径仍不会出现在
   封印产物中。
2. **让封印投影消费调用图事实**：在 `buildCoverage` 增加
   `callGraph` 阶段，或扩展 `pathAnalysis`：
   `functions = factsV1.coverage.discoveredSymbols`、
   `callEdges = factsV1.coverage.emittedEdges`、
   `status = factsV1.coverage.status`，并保留 `reasons`。
   `traces` 可以为 0，但必须与 `callEdges` 区分，不能把“无路径”写成
   `not_applicable`。
3. **区分 `not_applicable` 与 `unsupported`**：当项目存在 Java 文件、但
   `project_model` 只支持 TS/JS/Python 时，`pathAnalysis` 应报告
   `unsupported`/`partial`，reason 为 `language_not_supported:java`，
   而不是 0 观测值的 `not_applicable`。
4. **补 `gaps`**：`coreEnginesIncomplete` 目前忽略
   `not_applicable`；应在“存在目标语言但对应阶段不可用”时写入 gap，
   避免 `completeness=partial` 只由 callgraph 解释。
5. **修正 `business_logic_evidence` 的初始状态**：`initialAuditEngines`
   在 deep 下先置 `completed`；若 project model 构造抛错，`Xn` 未赋值，
   该引擎可能保留 `completed` 而 `functions=0`。应显式置
   `failed`/`not_applicable`。
6. **Windows venv 布局**：`locateSemgrepCore` 只扫描
   `lib/pythonX.Y/site-packages`；托管运行时实际是 `Lib/site-packages`。
   建议支持 Windows 布局，或在托管运行时设置
   `MIMOSA_SEMGREP_CORE_PATH`。
7. **修复或文档化 console entry**：`pysemgrep.exe`/`semgrep.exe` 在本机
   exit 1 且无 stderr；至少应回退到 `python -m semgrep` 并给出明确诊断。
8. **Git 门禁 summary/流式输出**：门禁只需要 findings/coverage，不应把
   10 万条 `factsV1.edges`（本仓库 229 MB）整体缓冲到 64 MiB maxBuffer。
   建议增加省略 `factsV1.edges` 的 gate JSON 模式或流式解析；否则
   `scanner_enobufs` 会对任何大型 Java 仓库结构性复现。

## 9. 复现与判定

最小复现脚本：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\trade\Repro-G01-JavaFlow.ps1
```

脚本将 `.java.txt` 夹具复制到 `%TEMP%` 下的隔离目录，运行三种扫描，并断言：

- 普通 deep scan `emittedEdges > 0`（9 文件样例实测 23）；
- 封印扫描 `pathAnalysis.status == not_applicable` 且 `functions == 0`、
  `callEdges == 0`、`findingCount == 0`；
- IR enforce 对危险 sink 至少 1 条 high finding（实测 2 条）；
- IR enforce 对参数绑定/白名单对照 0 finding。

任一断言不成立即退出 2，避免把环境变化误报为“已修复”。

判定：

- **G0-1 BLOCKED**：封印扫描仍不能提供与调用图事实等价的 Java 路径分析证据，
  也没有运行能检测同一路径的 IR enforce 管线。
- 该问题位于厂商的封印管线组合/coverage 投影与 Java IR 覆盖模型，不在本产品代码。
- 在供应商修复或正式批准补偿控制前，不得把 `scan --deep` 的局部调用图
  当作封印扫描的完整路径分析，也不得标记 G0-1 PASS。
