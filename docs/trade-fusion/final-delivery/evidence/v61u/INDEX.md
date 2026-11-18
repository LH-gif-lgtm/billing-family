# V6.1 字号/弹窗/权限验证补丁证据索引

- 日期：2026-11-18
- sourceCommit：`5e9ce93f30903f236941339234ad448c509a059b`
- 候选 ZIP：`build/r12-portable/BillingRC-2.1.0-portable.zip`
- ZIP SHA-256：`465a1d777d51a9a45bb22f2f4f907d142bd219b96997f6817e37f44f1dae9954`
- JAR SHA-256：`b4d3a7a9b11bffe1e6014b96ff1d81a708cd26bdf65eeeab54d3c9a929af19ef`
- 运行时：Eclipse Temurin 21.0.13+9；Schema v17；206 项，77 228 649 字节
- 正式全量：**1350 / 0 / 0 / 23 skip**

## 文件

| 文件 | 用途 |
|---|---|
| `formal-full-1350-final2.log` | 补丁后正式全量测试日志（含小屏登录适配） |
| `build-candidate-run1.log` / `run2.log` | 两次 Temurin jpackage 候选构建 |
| `portable-run1.log` / `run2.log` | 两次可重现 ZIP 构建（哈希一致） |
| `provenance.log` / `RC_PROVENANCE.txt` | 243 哈希 / 0 失败，formalSourceDiff=UNCHANGED |
| `portable-acceptance.log` | 双部署/备份恢复/损坏拒绝/坏配置 |
| `unicode-path.log` | 中文/空格路径 |
| `smoke-DATASETS.log` / `smoke-INVENTORY_AI.log` | ZIP 页面冒烟，FXML 实际加载 |
| `license-audit.log` | 37/37 依赖 + Temurin + 13 素材 |
| `osv-controls.log` | OSV 控制套件（依赖闭包未变） |
| `mimosa-report.md` / `mimosa-seal.json` | 深度扫描 INCONCLUSIVE 原始结论（4 条既有 tools advisory） |
| `MANIFEST.txt` / `PORTABLE_STATUS.txt` | 候选与 ZIP 清单 |
| `V61_USABILITY_PATCH_REPORT.md` | 本轮变更与用户操作 |
