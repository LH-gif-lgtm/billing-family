# P5-R8 全量回归测试报告

执行环境：Windows 11 (10.0.26100)，Java 21，Maven 离线模式（原型）/ 在线（正式），日期 2026-11-11。
最终代码 HEAD：`174590c`（见 [P5_R8_COMMIT_CHAIN.md](P5_R8_COMMIT_CHAIN.md)）。

## 结果总览

| 测试通道 | 数量 | 通过 | 失败 | 错误 | 跳过 | 结果 |
|---|---|---|---|---|---|---|
| 正式全量 `mvn -B clean verify` | 1297 | 1276 | 0 | 0 | 21 | BUILD SUCCESS（5:43 min） |
| 原型离线（默认） | 17 | 11 | 0 | 0 | 6 | BUILD SUCCESS |
| 原型真实 Stage（`P5_PROTOTYPE_STAGE=true`） | 17 | 17 | 0 | 0 | 0 | BUILD SUCCESS |
| R7 Git 门禁控制组 | 14 SQL 用例 + 6 故障注入 | 全过 | — | — | — | 允许/阻断全部符合预期 |
| Mimosa deep 深扫 | 664 源文件 | 0 findings | — | — | — | 仍 inconclusive（见安全验收） |

两类结果分开记录，不混算。

## 正式模块（R7 基线保持）

1297 = R7 收口时的同一基线，本轮未改动正式源码（只保留 R6/R7 遗留测试修改），回归结果与 R7 完全一致：`Tests run: 1297, Failures: 0, Errors: 0, Skipped: 21`。数据库迁移 v0 → v17 全部应用正常。

## 原型模块（P5-1，本轮扩展）

本轮新增/变更后：

- `SyntheticBoundaryTest`：11 项，全过。隔离边界（无正式类路径、SQL、网络、文件 IO、ProcessBuilder、LOCALAPPDATA、billing.db 引用）保持成立。
- `PrototypeStageTest`：6 项真实 JavaFX 测试，全过：
  1. 采购/销售/库存/资金/退货/报表全控件演练；
  2. 场景菜单切换（REORDER 状态重建 + NORMAL 恢复）；
  3. 智能经营分析页规则卡片 + 洞察抽屉路由（新增）；
  4. 独立应用入口 + 大字号紧凑页面；
  5. 身份切换移除敏感行并在新窗口重置；
  6. 视觉矩阵 8 路由 × 30 窗口配置（含新 INTELLIGENCE 中心）无空状态。

## 门禁与扫描（主线 A）

- R7GateTest 控制组：14 例 SQL 注入（直接/局部/多变量/方法返回/跨类/跨文件/方法参数/字段拼接阻断；参数绑定/固定 SQL/受信常量/白名单/非 SQL 拼接接受；暂存区危险-工作区安全阻断）。
- 故障注入：非零退出、超时、输出截断、结果不完整 → 拒绝提交（fail-closed）；3 MB stdout + 2 MB stderr → 接受（`scanner_enobufs` 场景闭环）。
- 仓库级门禁 live 验证：174590c 提交时 pre-commit 钩子实际执行并输出"✓ Mimosa Git 门禁：已检查…未发现需阻断的高危"。

## 跳过项说明

- 正式 21 跳过：原生 Windows 对话框/符号链接等环境敏感用例，沿 R7 口径不变。
- 原型离线 6 跳过：全部为真实 Stage 用例，设 `P5_PROTOTYPE_STAGE=true` 后 0 跳过。

## 结论

两条主线本轮改动均无回归：正式模块与 R7 基线逐项一致；原型在新增智能分析中心、全局搜索扩展、场景切换后全部测试通过。Gate 0 维持 BLOCKED 的原因与测试无关，见 [P5_R8_SECURITY_ACCEPTANCE.md](P5_R8_SECURITY_ACCEPTANCE.md) 第 6 节记分板。
