# Mimosa Security Scan

- Scan: `scan-2026-11-18T03-42-01.680Z-f6f05998d830`
- Created: 2026-11-18T03:42:01.680Z
- Depth: deep
- Run status: **inconclusive**
- Findings: 4 (0 business-logic candidate)
- 覆盖缺口:
  - 部分分析阶段未能完整覆盖
  - 调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整
- Verdict effect: `none`

## Findings

### MEDIUM · 疑似跨文件污点 (tools/security/R7SqlCheck.java:76)

cross-file · static-finding

命令行参数 → mdb/FixtureMdbReader.java:34 的 文件路径操作

Proof gaps:

- 静态 advisory 需要人工确认真实数据流和可利用性。

### MEDIUM · 疑似跨文件污点 (tools/security/R7SqlCheck.java:358)

cross-file · static-finding

命令行参数 → mdb/FixtureMdbReader.java:34 的 文件路径操作

Proof gaps:

- 静态 advisory 需要人工确认真实数据流和可利用性。

### MEDIUM · 疑似跨文件污点 (tools/trade/R7SqlCheck.java:23)

cross-file · static-finding

命令行参数 → mdb/FixtureMdbReader.java:34 的 文件路径操作

Proof gaps:

- 静态 advisory 需要人工确认真实数据流和可利用性。

### MEDIUM · 疑似跨文件污点 (tools/trade/R7SqlCheck.java:151)

cross-file · static-finding

命令行参数 → mdb/FixtureMdbReader.java:34 的 文件路径操作

Proof gaps:

- 静态 advisory 需要人工确认真实数据流和可利用性。


---

This report is a projection of sealed JSON artifacts. It is not runtime verification.
