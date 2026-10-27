# Mimosa 深度扫描报告 — 提交 92f4f0d

- 扫描时间：2026-10-28（UTC 2026-10-27T16:31）
- 扫描目标：工作区 = 提交 `92f4f0d`（第四阶段封存标签 `billing-phase4-complete` 所指提交，含两项启动修复）
- 深度：deep（静态边界 static_only_no_runtime_execution）
- scanId：`scan-2026-10-27T16-31-15.233Z-e14b1b089014`
- 封印：`sha256:57f66443e9bb4f965bea76323473b65a21687c40e873ed33b5180e6d99380b96`
- 原始工件：本目录（scan-manifest / findings / coverage / seal / report.md 五件套）

## Coverage
- selectedFiles=365 parsedFiles=365 truncated=False readFailures=0 parseFailures=0
- completeness=partial runStatus=inconclusive
- gaps=["部分分析阶段未能完整覆盖", "调用图部分不完整:部分调用为动态派发或超出分析规模,跨文件可达性可能不完整"]

## Findings（1 条）
- **high** · find_scale_reference 是 path-traversal 入口（tools/ui-capture/postprocess.py:109）
  - 消息：不可信数据「命令行参数」流入 find_scale_reference() → 污点链：find_scale_reference(sink:path-traversal)
  - 裁定（沿用 4C/4F 记录，本轮无新事实）：本机截图工具、唯一调用点常量路径、无受攻击者控制的输入——**不适用**

## 依赖公告（offlineAdvisory）
- packagesScanned=12；**matchedPackages=0；matchedAdvisories=0**——
  与封存前的"1包/4公告"相比已清零：对应依赖（logback 等）已在 7c8814c 升级到修复版本。

## 结论
- 覆盖等级仍为 **inconclusive/partial**（威胁模型枚举与调用图部分覆盖）——不是完整安全认证；
- 唯一 HIGH 为已裁定不适用的既有项，**无新增 finding**；
- **依赖公告匹配已清零**（升级生效的直接证据）。