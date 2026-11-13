# G0-1 最小 Java 跨文件调用复现（供应商问题单）

日期：2026-11-13
目的：验证 Mimosa 是否能识别真实 Java 跨文件 `callEdges`，并区分
`scan --deep` 的调用图事实与 `security-scan run --deep` 封印投影的 `pathAnalysis`。

> 后续定位（同日）：已确认封印投影只从 `project_model` /
> `business_logic_evidence` 取 `threatModel` / `pathAnalysis`，二者只支持
> TS/JS/Python；`callGraph.factsV1` 未被 `buildCoverage` 消费。完整的
> 丢失点、IR enforce 对照与供应商修复点见
> `G0-1_PIPELINE_LOSS_ANALYSIS.md`。

## 复现样例（两文件）

`evidence/gate0/g01-probe/src/Caller.java`：

```java
package probe;

public final class Caller {
    public static void main(String[] args) {
        var callee = new Callee();
        System.out.println(callee.value(args.length));
    }
}
```

`evidence/gate0/g01-probe/src/Callee.java`：

```java
package probe;

final class Callee {
    int value(int input) {
        return input + 1;
    }
}
```

## 结果 A：`scan --deep` 能识别内部跨文件调用

```powershell
node <mimosa-cli> scan build/g01-probe --deep --json
```

关键输出（`scan-output.json`）：

```text
callGraph.available=true
callGraph.completion=completed
factsV1.coverage.status=partial
factsV1.coverage.reasons=[ir-module-partial, unresolved-call-target]
factsV1.coverage.scannedFiles=2
factsV1.coverage.discoveredSymbols=4
factsV1.coverage.emittedEdges=3
edges:
  Caller.java#main -> external:System.out.println
  Caller.java#main -> external:Callee
  Caller.java#main -> Callee.java#value   (origin=project, kind=function)
```

结论：Mimosa 的 Java IR **确实能**识别 `Caller.main → Callee.value` 的真实跨文件边。
`partial` 来自 JDK 外部调用未解析（`System.out.println`、构造器 `Callee`）以及
`ir-module-partial`，不是“没有 Java 调用图”。

## 结果 B：`security-scan run --deep` 的 `pathAnalysis` 仍为 0

```powershell
node <mimosa-cli> security-scan run build/g01-probe --deep --json
```

`sealed-coverage.json`：

```text
completeness=partial
runStatus=inconclusive
source.selectedFiles=2 / parsedFiles=2 / readFailures=0 / parseFailures=0
pathAnalysis.status=not_applicable
pathAnalysis.observed.functions=0
pathAnalysis.observed.callEdges=0
pathAnalysis.observed.traces=0
threatModel.status=not_applicable
```

同一两文件样例：`scan --deep` 有 3 条边（含内部跨文件边），而封印扫描的
`pathAnalysis` 仍为 `not_applicable/0`。这说明封印投影没有消费已存在的调用图事实，
或只在更窄条件下生成 `pathAnalysis`。

## 其他工具诊断（同机）

| 项 | 结果 | 证据 |
|---|---|---|
| Semgrep 安装 | 1.136.0 installed/healthy | `semgrep status` |
| `semgrep.exe --version` | exit 1，无输出 | 直接运行 |
| `pysemgrep.exe --version` | exit 1，无输出 | 直接运行 |
| `python -m semgrep.console_scripts.pysemgrep scan ...` | 可运行单文件扫描 | 手动验证 |
| `python -m pip check` | No broken requirements | venv |
| Mimosa MCP | `mcp enable` 失败：ZCode 尚未注册 Mimosa MCP | CLI |
| PyCG | 未配置；PyCG 面向 Python，不能直接补 Java 调用图 | `doctor --json` |
| 全仓 deep scan | partial/inconclusive，`pathAnalysis` 0 | 历史与本次 733 文件扫描 |

## 供应商最小复现请求

1. **让 `security-scan` 的 `pathAnalysis` 消费 `scan --deep` 已产出的
   `mimosa-callgraph-facts/v1`**，或在文档中明确封印扫描为何不输出真实 Java 边。
2. 区分 **未解析外部/JDK 调用** 与 **未解析项目内跨文件调用**；当前
   `unresolved-call-target` 使任何使用 JDK 的 Java 项目都只能 partial。
3. 修复 Windows 下 `semgrep.exe`/`pysemgrep.exe` 启动器（exit 1、无 stderr），
   或说明受支持的官方入口与 Mimosa 集成方式。
4. 提供 ZCode MCP 注册的可复现步骤；当前 `mimosa mcp enable` 直接失败。
5. 若 Java IR 的 `ir-module-partial` 是设计限制，请给出可验证的覆盖范围与
   可接受的补偿控制边界。

## 当前判定

- **G0-1 仍 BLOCKED**：封印扫描未形成完整/可复现的跨文件覆盖结论；
  `pathAnalysis=0` 与实际 3 条边矛盾，需供应商修复或正式批准的补偿控制。
- 本复现不能用于自行标记 G0-1 PASS；也不能用 `scan --deep` 的局部调用图替代
  全仓封印扫描。
- 可安全复用：两文件样例、`scan --deep` 调用图事实、封印扫描 coverage 对照。
