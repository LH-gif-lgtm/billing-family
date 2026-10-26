# Mimosa 深度扫描报告 — 提交 c047538

- 扫描时间：2026-10-26（UTC 2026-10-26T15:14:47.509Z）
- 深度：deep（静态分析边界 static_only_no_runtime_execution，无运行时执行）
- 扫描目标：工作区 = 提交 `c047538`（隔离启动 + 证据复核之后）
- scanId：`scan-2026-10-26T15-14-47.509Z-eb87fbb30604`
- 封印：`sha256:b691fe8b1f3738fa3148e2c39d933a63459edd7f1c5c7297969fea4adb5b873c`
- 原始工件：`docs/phase4/security-scan-c047538/`（scan-manifest / findings / coverage / seal / report.md 五件套已随仓库归档）

## Coverage（覆盖）
```json
{"completeness": "partial", "runStatus": "inconclusive"}
selectedFiles=726 parsedFiles=726 truncated=False readFailures=0 parseFailures=0
gaps=["部分分析阶段未能完整覆盖", "调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整"]
```

## Findings（1 条）
- **high** · find_scale_reference 是 path-traversal 入口（tools/ui-capture/postprocess.py:109）
  - 消息：不可信数据「命令行参数」流入 find_scale_reference() → 污点链：find_scale_reference(sink:path-traversal)
  - 人工裁定（沿用 4C 收尾记录，本轮无新事实）：开发者本机截图工具，唯一调用点传入常量路径，无受攻击者控制的输入——**不适用**

## 依赖公告（offlineAdvisory）
- packagesScanned=12；matchedPackages=1；matchedAdvisories=4；unknown=0
- 封存工件不含包名明细（无法直证包身份）；与已登记的 Logback 1.5.13 之前的公告集形状吻合——
  注意 Logback 现为 1.5.13，该匹配来自扫描器离线公告库的版本区间口径，**按登记项处理，不据此外推新风险**

## 结论
- 覆盖等级仍为 **inconclusive/partial**（威胁模型枚举与调用图为部分覆盖）——不是完整安全认证；
- 本轮相对上次扫描（4C 收尾 ea4c88ef→本轮 eb87fbb3）**无新增 finding**；
- 预提交 hook 的 scanner_enobufs 缺口与扫描器覆盖边界照旧登记。