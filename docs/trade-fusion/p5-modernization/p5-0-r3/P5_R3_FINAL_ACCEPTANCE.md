# Billing 商贸融合 P5-0-R3 验收

日期 2026-11-09。分支 `feature/trade-fusion-p4-r1-closure`。开工提交 `3a39ebeb1f1ed09e9d4fe280e267466b517dbd32`。

| 门禁 | 判定 | 证据 |
|---|---|---|
| 旧财务报表整改 | 本轮入口通过 | 五个旧报表入口及两个成本分录查询绑定当前有效会话与商贸操作员。库存成本独立验证 COST，授权仓在 SQL 内过滤，撤销最后一个授权仓后立即拒绝 |
| 权限负向验证 | 本轮入口通过 | 隔离账本测试无会话、冒用、跨仓、COST/EXPORT 分离、会话切换与授权撤销 |
| 成本口径及兼容性 | `PASS` | 用户确认 P5 沿用现有移动加权平均，原 `weighted_fifo` 计划取消。保留传统 FIFO 实现与既有分录读取 |
| 统一财务授权 | `PARTIAL` | 原始成本读取和工作台的其他全局统计仍待分层和逐入口审计 |
| 独立扫描 | `NOT_VERIFIED` | 当前环境无 Mimosa 执行入口，历史扫描无法覆盖此次变更。Hook 覆盖未验证 |
| P5 Gate 0 | **`BLOCKED`** | 安全门禁尚未完成。P5 专业报表及智能库存开发仍未准入 |

全量 `mvn -B clean verify` 1269 项，0 失败、0 错误、17 跳过。专项 9 项全部通过。桌面交互待复核。最终构建后六项正式资产及 112 个旧原件哈希全部匹配，根日志文件 31 个，用户原有目录仍保留。

- 实现 `3bc8d106a4c36cf6be73815e584136bdd45e05a7`。
- 测试 `ad4e9c8fd34a80c7f790332f9a963d6199100644`。
- 文档提交及父子顺序见 [Git 提交链](P5_R3_COMMIT_CHAIN.md)。

## 交付索引

- [开工基线](P5_R3_BASELINE.md)、[权限整改](P5_R3_FINANCIAL_AUTH_REMEDIATION_REPORT.md)、[权限矩阵](P5_R3_PERMISSION_MATRIX.md)。
- [负向验证](P5_R3_NEGATIVE_TEST_REPORT.md)、[回归证据](P5_R3_REGRESSION_REPORT.md)、[安全复核](P5_R3_SECURITY_REVIEW.md)。
- [成本决定](P5_R3_WEIGHTED_FIFO_DECISION.md)、[成本兼容性](P5_R3_COST_COMPATIBILITY_REPORT.md)、[统一访问架构](P5_R3_UNIFIED_FINANCIAL_DATA_ACCESS.md)。
- [资产核验](P5_R3_ASSET_AUDIT.md)、[遗留事项](P5_R3_OPEN_ISSUES.md)、[当前 Gate 0](../P5_GATE0_DECISION.md)。
