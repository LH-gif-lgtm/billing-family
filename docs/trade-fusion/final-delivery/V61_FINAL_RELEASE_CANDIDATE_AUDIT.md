# V6.1 最终发行候选审计

- 日期：2026-11-18（字号/弹窗可读性补丁后重建）
- 结论：**RELEASE_CANDIDATE_VERIFIED**（声明范围内）
- 候选 sourceCommit：`5e9ce93f30903f236941339234ad448c509a059b`

## 1. 候选身份

| 属性 | 值 |
|---|---|
| ZIP | `build/r12-portable/BillingRC-2.1.0-portable.zip` |
| ZIP SHA-256 | `465a1d777d51a9a45bb22f2f4f907d142bd219b96997f6817e37f44f1dae9954` |
| ZIP 字节数 | 77 228 649 |
| ZIP 条目 | 206 |
| 应用 JAR SHA-256 | `b4d3a7a9b11bffe1e6014b96ff1d81a708cd26bdf65eeeab54d3c9a929af19ef` |
| sourceCommit | `5e9ce93`（V6.1 字号/弹窗/权限验证补丁 + 小屏登录适配） |
| formalWorktreeClean | True（构建时） |
| 运行时 | Eclipse Temurin 21.0.13+9 |
| Schema | v17 |
| 依赖 | 37 个运行时 JAR（含现代模块 2.1.0） |
| 包内手册 | V6.1 更新版（字号 150–200%/弹窗放大/自动 PIN 验证/恢复说明） |
| 证据链 | `EVIDENCE_LEDGER_VERIFIED entries=11647 head=33fd1b5a…` |

## 2. 构建与来源

| 检查 | 结果 |
|---|---|
| Clean Build | PASS（Build-RcCandidate 重新 jpackage） |
| 两次独立构建 ZIP | **逐字节一致**（均为 `465a1d77…`） |
| JAR 两次 | 均为 `b4d3a7a9…` |
| ZIP 内 JAR | 与构建目录 JAR 一致 |
| `Verify-RcProvenance` | `RC_PROVENANCE_VERIFIED`，243 哈希 / 0 失败，formalSourceDiff=UNCHANGED |
| 旧候选 | 已归档 `build/archive/r12-*-v61pre/`；未沿用旧哈希 |
| 依赖可重现 | 现代模块 outputTimestamp 固定；两次 JAR 一致 |

## 3. 功能与页面

| 检查 | 结果 |
|---|---|
| ZIP 启动（隔离沙箱/严格 ACL） | exit 0；Schema v17；主窗口；自动备份；干净关闭 |
| 数据集（25）页面 | ZIP 冒烟实际加载 `datasets.fxml`，exit 0 |
| 智能库存页面 | ZIP 冒烟实际加载 `decision_center.fxml`，exit 0 |
| 25 集全管线 | 8/0（25/25 读取/搜索/条件/排序/分页/汇总/导出） |
| 现代页面撤权 | 5/0（含 COST 撤销清空旧成本） |
| 数据集分组 | 新增 ComboBox；25 集全管线回归通过 |
| 启动/重启/持久化 | 便携验收 PASS |
| 双部署隔离 | PASS |
| 中文/空格路径 | PASS |
| 损坏库/坏配置拒绝 | PASS |
| 备份/恢复 | PASS（145 账单；恢复状态机 12/0） |

## 4. 测试汇总（本轮真实执行）

| 套件 | 结果 |
|---|---|
| 正式全量 | **1350 / 0 / 0 / 23 skip**（新增字号/弹窗/监听器 3 项） |
| 现代 reactor | **341 / 0 / 0 / 0**（UI 2 + 引擎 48 + 集成 186 + formal-isolated 57 + 原型 48） |
| 真实窗口 GUI | 21 / 0 / 0 / 0 |
| 恢复守卫 | 12 / 0 / 0 / 0 |
| 现代集成 | 5 / 0 / 0 / 0 |
| 25 集全管线 | 8 / 0 / 0 / 0 |
| 真实打印 | 1 / 0 / 0 / 0（5 页 PDF） |
| 1h 稳定性 | 57 844 轮；堆 31MB；线程 5；DB quick_check PASS |
| OSV | 37 依赖 0 漏洞 |
| 许可证 | 37/37 OK；Temurin OK；13 素材 OK |
| BSG 控制 | PASS |

## 5. 未验证/阻塞

- 3h 稳定性 **NOT_VERIFIED**（1h 已完成；脚本支持 180min）；
- 混合多显示器/多 DPI **NOT_VERIFIED**（真实 150% + 5 档参数模拟）；
- 磁盘满/WAL-SHM 异常 **NOT_VERIFIED**；
- 真实第二 Windows 用户 **BLOCKED**（用户不提供）；
- G0-1/Mimosa **BLOCKED**；R7-EXC-001 **PENDING_USER_DECISION**；
- 真实家庭账本 **DISABLED**（D 未批准）。

## 6. 结论

最终 ZIP 的 JAR 即被测试的 JAR；来源、构建、页面、业务测试与证据一致。
候选可交付人工验收；不得标记 `FINAL_RELEASE_APPROVED`。
