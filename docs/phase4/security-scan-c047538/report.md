# Mimosa Security Scan

- Scan: `scan-2026-10-26T15-14-47.509Z-eb87fbb30604`
- Created: 2026-10-26T15:14:47.509Z
- Depth: deep
- Run status: **inconclusive**
- Findings: 1 (0 business-logic candidate)
- 覆盖缺口:
  - 部分分析阶段未能完整覆盖
  - 调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整
- Verdict effect: `none`

## Findings

### HIGH · find_scale_reference 是 path-traversal 入口 (tools/ui-capture/postprocess.py:109)

cross-file · static-finding

不可信数据「命令行参数」流入 find_scale_reference() → 污点链：find_scale_reference(sink:path-traversal)

Proof gaps:

- 静态 advisory 需要人工确认真实数据流和可利用性。


---

This report is a projection of sealed JSON artifacts. It is not runtime verification.
