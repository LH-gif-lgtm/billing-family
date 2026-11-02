# PHASE5-TRUST-CLOSURE — 已知限制与未覆盖项

日期：2026-11-02

本文件只列事实，不把下列项目写成 PASS。

## P2 / 功能完整性

1. **T1 异步竞态动态压测未完成**
   - 报告页已有 `requestTicket`、`sectionTicket`、`SecuritySession.generation()`、actor 身份四重校验。
   - 本轮没有构造“旧请求晚于新请求返回”的毫秒级竞态测试；该项为 PARTIAL。

2. **T1 外壳状态栏不随单页失败失效**
   - 页面级金额、行、图表、导出/打印已清空/禁用。
   - 外壳底部“数据库正常 / 待确认账单 N 笔”来自外壳刷新，不会因总览单次读取失败立即失效。

3. **T2 真实迁移缺陷未复现**
   - 已确认 seed-demo 生成器缺陷（A）。
   - 没有找到 v1→v2 迁移漏回填的样本（B 未复现）。
   - 历史导入孤儿（C）继续走既有 `import-repair`，本轮未新增该类样本。

4. **T2 动态回滚未测**
   - 修复使用 `TxManager` 单事务 + 快照；成功路径与幂等已测。
   - 未构造“事务中途失败”并验证自动回滚的测试。

5. **T2 修复后 GUI 未二次验收**
   - CLI 修复副本通过 `check --full`，access 结构与兼容副本同构。
   - 2.1.0 GUI 行为证据来自同构兼容副本，不是对 CLI 副本的独立截图。

6. **T3 grantee GUI 全链路未逐项点击**
   - GUI 已验证 owner 授权/撤销；自动化测试覆盖 grantee 列表、详情、报表汇总的授权/撤销。
   - CSV/XLSX/打印未在“撤销后”逐项点击验证；它们共用同一 `ReportPackage` 授权查询。

## P3 / 环境与工具

7. **故障注入范围**
   - 使用删除 `v_txn_detail` 视图触发真实 SQL 读取失败。
   - 未注入磁盘 I/O 损坏、文件权限拒绝、连接池耗尽。

8. **Mimosa**
   - 最终 deep scan：0 findings，依赖风险 0，`completion=completed`，seal `sha256:4e459b4f…f1f5`。
   - 这不等于安全认证；历史扫描仍存在 `inconclusive/partial` 记录时不得宣称项目安全。

9. **候选归档字节不可复现**
   - 独立克隆因 Git CRLF 检出导致资源文件字节不同，JAR 归档哈希不同；`.class` 条目一致。
   - 不声称 JAR 可逐字节复现。

10. **无 JDK 干净机器**
    - 候选自带 jlink 运行时，启动 smoke 通过；未在完全无 JDK 的另一台机器上重跑全部 GUI 步骤。

## 不影响本轮结论的事项

- 2 个 skipped 测试是 Windows 符号链接权限限制，沿用基线。
- 未修改 Schema，未降低认证/授权规则。
- 未触碰真实账本、真实备份、正式 `dist/Billing`。
