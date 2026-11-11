# P5-R9 Gate 0 真实状态与未关闭事项

基准：R9 HEAD `6d36c4f`（主线 B 提交）＋ 工作区保留的 R6/R7 原生测试载体。
本文取代 R8 记分板，按正式决定重新编号。

## 范围复核（正式决定）

**Gate 0 的旧财务报表验收范围仅要求现有会计凭证页。** 试算平衡、利润表、现金流和报表设计器属于 P5 后续开发，不再作为 Gate 0 阻断项；本轮起不得再以“未开发的新报表”计入 Gate 0。

现有会计凭证页验收证据沿用 R4-R2 结论：[P5_CLOSURE_FINAL_TEST_REPORT](../p5-modernization/p5-0-r4-closure-r1/P5_CLOSURE_FINAL_TEST_REPORT.md)（真实 JavaFX 18/17 通过，凭证页含新桌面证据）。本轮未改动正式 UI，无需重验。

## 重新编号后的阻断项

| # | 未关闭风险 | 等级 | 现有证据 | 结论 |
|---|---|---|---|---|
| G0-1 | Mimosa 引擎跨文件调用图覆盖 | 高 | 深扫封印 `sha256:c3693d62…5ac`；664/664 解析成功但 `pathAnalysis=not_applicable`（callEdges=0） | **保持 BLOCKED**（引擎侧限制） |
| G0-2 | Windows 真实符号链接执行 | 中 | 本机 `mklink` 返回“没有足够的权限”；2 个用例 SKIPPED | **保持 BLOCKED**（用户管理员操作） |

其余既往阻断项处置：

| 既往项 | 本轮结论 |
|---|---|
| 原生保存框异常矩阵 | **CLOSED**：8 场景真实 UIA/故障注入全过，见 [P5_R9_NATIVE_EXPORT_MATRIX.md](P5_R9_NATIVE_EXPORT_MATRIX.md) |
| 旧财务报表完整 UI 链 | **移出 Gate 0**：范围正式限定为现有凭证页，其余归 P5 后续开发 |
| Git Hook `scanner_enobufs` | **CLOSED（仓库级）**：git-gate 已部署并逐提交执行；原 ZCode 会话插件故障单独记录，不再计为 Gate 0 阻断 |
| Mimosa 引擎跨文件覆盖 | 序号重编为 G0-1，仍 BLOCKED |
| Windows 符号链接 | 序号重编为 G0-2，仍 BLOCKED |

## 独立记录（不互相冒充）

1. **仓库级 Git 门禁**（`174590c`）：真实 `git commit` 前扫描暂存区 Java 文件，R7 控制组 14 例 SQL 注入 + 故障注入 + 3MB/2MB 大输出全部符合预期；本轮 `6d36c4f` 提交实际检查 12 个 Java 文件并通过。
2. **ZCode 会话层插件**：提交前仍偶发 `scanner_enobufs` 兼容放行提示。这是密封厂商代码的会话缓冲限制，与仓库级门禁无关，不能用作安全结论，也不能因它否定仓库级门禁的逐提交拦截。
3. **Mimosa deep 静态扫描**：0 findings，但 coverage=partial/inconclusive。该结论只代表已分析范围，不代表全仓库安全。
4. **原生异常矩阵**：真实 UIA 与文件服务故障注入分开记录；系统级故障（磁盘满、网络盘断连）未验证。

## Gate 0 判定

```text
P5 Gate 0：BLOCKED（阻断项 2 个，从 R8 的 4 个继续收敛）
- G0-1 引擎跨文件覆盖（需 Mimosa 引擎侧支持）
- G0-2 Windows 符号链接（需用户管理员授权后重跑）
```

未因 Gate 0 未通过而停止隔离原型开发；主线 B 按任务书继续交付。
