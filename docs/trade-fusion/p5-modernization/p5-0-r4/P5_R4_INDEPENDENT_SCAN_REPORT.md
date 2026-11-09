# Mimosa 独立深度扫描

**实际执行，覆盖 `partial`，结论 `inconclusive`。** 不满足 Gate 0 的完整安全验证。

| 项目 | 实际值 |
|---|---|
| 入口 | ZCode 本机插件 1.0.3 的 `dist/mcp/server.js`，通过 stdio MCP 调用 `security_scan_start` 与 `security_scan_status` |
| 扫描器 | manifest producer `mimosa 0.1.0`，`native` |
| 时间 | 2026-11-09 20:30:22～20:30:43（UTC+8） |
| 作业 | `scan-job-mw98ojrx-cac49757a1c5fce6`，attempt 1，completed |
| 扫描 | `scan-2026-11-09T12-30-43.270Z-b22df28f19d1`，deep |
| 输入 | 临时副本内 658 个源码、资源配置、脚本、测试和 `pom.xml` 文件；不含数据目录、发行物、日志、工作区未跟踪草案 |
| 输入指纹 | 按路径排序并聚合逐文件 SHA-256：`3a90b8bc0838cd73f473bfb8ab77bd325720a0f84bd3a9c216724eda056ed98a` |
| 解析 | 入选 613 / 解析 613，0 读失败、0 解析失败，无截断 |
| 发现 | 0；运行结果仍 inconclusive |
| 依赖 | 离线公告库可用，扫描 13 个包，命中 0 包/0 公告 |
| 封印 | `sha256:1ee5d90132f99c961b5da915174392bc4cfdb55640bde8e0fc4e4e0277c1a7f9`，三个语义工件逐项哈希与 seal 一致 |
| 代码定位 | 见 [提交链](P5_R4_COMMIT_CHAIN.md) |

威胁模型和发现阶段为 partial，路径分析为 not_applicable，调用边和追踪计数均为 0。扫描器不能据此给出跨文件可达性或污点分析完整覆盖的证明。Git Hook 未启用或验证，MCP 独立通道的执行不代表 Hook 恢复。

[清单](evidence/mimosa/scan-manifest.json) · [覆盖](evidence/mimosa/coverage.json) · [发现](evidence/mimosa/findings.json) · [封印](evidence/mimosa/seal.json) · [报告](evidence/mimosa/report.md)
