# P5-R8 最终验收

**结论：R8 本轮交付 PARTIAL-DONE——主线 B（产品化推进）按批交付并全量验收通过；主线 A（安全收口）闭环 1/4 个可自助阻断项（Hook），其余如实记录；P5 Gate 0 维持 BLOCKED。**

## 主线 B：原型产品化（已交付）

| 批次 | 交付物 | 验收 |
|---|---|---|
| R8-1 | 10 个隔离演示场景（管理员专用切换、状态重建、NORMAL 恢复） | 边界测试 + 真实 Stage 测试 + 截图 |
| R8-2 | 智能经营分析中心：9 条固定阈值规则、严重度分级、触发数据/规则/阈值卡片、建议动作路由抽屉 | 真实 Stage 抽屉测试 + 视觉矩阵覆盖 + 截图 |
| R8-3 | 全局搜索扩展：订单/库存/调拨/退货/未结往来/资金流水/往来单位七类对象，权限过滤详情直达 | 编译 + 离线/Stage 全过 |
| R8-4 | 驾驶舱待办队列 7 项（新增应收催款/退货审核/在途调拨）+ 智能分析联动入口 | 真实 Stage 断言 + 截图 |
| R8-5 | 合成体积性能基准：2,000 订单规模仓层管道与场景重建全部毫秒级 | PrototypePerformanceTest + 报告 |
| R8-6 | 报表预览合计行（金额汇总 × 命中数） | 真实 Stage 断言 |
| 资产 | 6/6 正式资产 + 112/112 旧系统原件 SHA-256 相同；根 logs 31/31 | [P5_R8_FINAL_ASSET_AUDIT.md](P5_R8_FINAL_ASSET_AUDIT.md) |
| 回归 | 正式 1297 全过；原型 19/19（Stage 7 + 边界 11 + 性能 1） | [P5_R8_TEST_REPORT.md](P5_R8_TEST_REPORT.md) |

产品化后续批次（驾驶舱升级、报表设计器增强、性能基准、21+ 交付文档全集）仍在路线图上，见 [P5_R8_BASELINE_AUDIT.md](P5_R8_BASELINE_AUDIT.md) 与 P5-R8 任务书附录；本轮按"持续推进、每批可验收"执行，未等待确认。

## 主线 A：安全收口（部分闭环）

| 项 | 结果 |
|---|---|
| 原 ZCode Git Hook | **VERIFIED**：仓库级部署 + 14 例控制组 + 故障注入 + 大输出闭环 + live 提交验证 |
| Windows 符号链接 | SKIPPED（本机无 SeCreateSymbolicLinkPrivilege，需用户管理员操作） |
| Mimosa 跨文件覆盖 | 重跑仍 inconclusive（664/664 解析成功，callEdges=0，引擎侧限制） |
| 依赖复核 | 13 包扫描 0 advisories；Logback CVE 记录待专项升级 |

详见 [P5_R8_SECURITY_ACCEPTANCE.md](P5_R8_SECURITY_ACCEPTANCE.md)。

## Gate 0 状态

**BLOCKED（阻断项 5 → 4）。** 剩余阻断：符号链接特权（用户）、Mimosa 跨文件覆盖（引擎）、旧财务报表完整 UI 链、原生保存框异常矩阵。按任务书规则，任一项未满足不得宣布 PASS。

## 提交链与资产

- 提交链：`1869225 → 4dcb0af → 4807791 → 887019e → 174590c → 6499530 → e84f748 → 69023c3`，全部本地提交，未 push。
- 每次提交只包含本轮归属文件；R6/R7 遗留修改（3 个文件）与用户目录（billing-acceptance/、docs/merge-analysis/、docs/project-cleanup/）原样保留。
- 未执行 reset、clean、push；未触碰 `%LOCALAPPDATA%\Billing`、`data/billing.db`、`dist/Billing`、`release-personal/Billing`、112 个旧系统原始资产、根 logs。
- 174590c 起所有提交经过仓库级 Mimosa pre-commit 门禁。

## 遗留给用户的事项

1. 在管理员控制台授予 `SeCreateSymbolicLinkPrivilege`（或以管理员重跑符号链接用例），即可闭环第 2 项阻断。
2. Mimosa 跨文件覆盖需引擎侧支持（pathAnalysis 在本机 not_applicable），建议向引擎渠道反馈。
3. Logback 1.5.34 → 1.5.35+ 升级需专项回归，未混入本轮。
