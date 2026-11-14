# V2 ZIP 便携候选构建与差异报告

- 构建时间：2026-11-14 22:34（本地）；分支 `feature/trade-fusion-p4-r1-closure`
- 工具链：`Build-RcCandidate.ps1 -SkipTests`（全量回归已在本轮先行重跑）→
  `Build-RcPortable.ps1` → `Verify-RcProvenance.ps1` → 打包 jar 功能探针 →
  `Test-RcPortableAcceptance.ps1` → 中文/空格路径 CLI 验收

## 1. 构建来源与哈希

| 项 | 值 |
|---|---|
| sourceCommit | `1b118763eb4ac5e08410bb55663e5dc935d1263c` |
| sourceBranch | `feature/trade-fusion-p4-r1-closure` |
| formalWorktreeClean | True（src/main + pom.xml 无未提交改动） |
| JDK / jpackage | 21.0.11 |
| JAR SHA-256（app/billing.jar） | `b881cdb475f64b16952d4a1c2279feeddb529ec586c85fc3d7bc96427c02f141` |
| ZIP | `build/r12-portable/BillingRC-2.1.0-portable.zip` |
| ZIP SHA-256 | `0bbdc6e9cee231f109f568cf39528834332b2fe437d56bd5d3de0edfd5264fc8` |
| ZIP 大小 / 条目 | 74,763,152 字节 / 187 项 |
| 依赖清单 | `RC_PROVENANCE.txt`（219 哈希 0 失败；javafx-graphics/controls、sqlite-jdbc 等核对 PASS） |
| 结果 | `APP_IMAGE_BUILT` + `PORTABLE_ARCHIVE_BUILT` + `RC_PROVENANCE_VERIFIED` |

## 2. 与旧候选（7ba77b8）的能力差异

| 能力 | 旧候选 7ba77b8 | 新候选 1b11876 |
|---|---|---|
| 期初建账（库存/应收/应付/资金） | ❌ 只有计划预览 | ✅ 正式写入 + 幂等/防重复/审计 |
| 期初总账凭证（四类映射） | ❌ | ✅ |
| 期初冲销 + 下游保护 + 重新建账 | ❌ | ✅ |
| JavaFX 期初建账/冲销界面 | ❌ | ✅（真实窗口 E2E） |
| D-11=B 应收双口径账龄 | ❌（POLICY_PENDING） | ✅ 正式服务+卡+CSV+金向量 |
| 应付账龄 | ❌ | ✅ 正式服务+金向量 |
| D-08/09/10 毛利与库存周转 | ❌ | ✅ 正式服务+卡+金向量（含期初库存感知、退货负向恢复） |
| 毛利 COST 门禁（fail-closed） | ❌（无毛利功能） | ✅（撤权即拒绝，不泄漏成本） |
| 统一报表中心商贸 Tab | ❌ | ✅ 4 Tab（总览/毛利周转/账龄/凭证） |
| ReportGateway 数据集状态 | 2 项 POLICY_PENDING | 已批政策如实标 POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED |
| 回归规模 | 正式 1297 | 正式 1316 / 集成 150 |

## 3. 发行前功能检查（实际运行证明）

- **构建来源**：`RC_PROVENANCE_VERIFIED`（jar 与源码/依赖 219 哈希一致）。
- **能力清单**：`jar tf` 确认打包 jar 含 `TradeOpeningBalanceService*`、
  `TradeReceivableAgingService*`、`TradePayableAgingService*`、
  `TradeGrossProfitService*`；`reports.fxml` 含商贸 4 Tab；`trade_workbench.fxml`
  含期初建账 Tab。
- **实际运行**：`ZIP_CAPABILITY_PROBE_PASS checks=10` —— 直接对打包 jar 运行
  （期初→试算平衡→应收/应付账龄→毛利 COST 拒绝→冲销归零→重新建账），
  探针源与输出在 `evidence/v2-zip-candidate/`。
- **便携验收**：`PORTABLE_DEPLOYMENT_VERIFIED`（A/B 双部署、备份恢复、损坏拒绝、
  坏配置拒绝、GUI 窗口、同版本替换、导出冒烟）。

## 4. 已知限制

- MSI 生命周期（真实安装/升级/回滚/卸载）NOT_VERIFIED；WiX 未安装。
- 25 数据集正式适配维持失败关闭（Gate 0）；合成数据不标注为正式数据。
- 多 Windows 用户、真实 DPI、升级失败回滚未验证。
- Gate 0 维持 BLOCKED（G0-2 PASS 不等于 Gate 0 PASS）。
- 候选为隔离工程验收，不代表正式会计适用性与发行批准。

## 5. SHA-256 清单

- ZIP：`0bbdc6e9cee231f109f568cf39528834332b2fe437d56bd5d3de0edfd5264fc8`
- JAR：`b881cdb475f64b16952d4a1c2279feeddb529ec586c85fc3d7bc96427c02f141`
- 全量：`build/r12-rc/SHA256SUMS.txt`（app-image 每文件，随 evidence 归档）
