# V4.9 权限、会话与数据隔离验收

- 日期：2026-11-17
- 测试：`PermissionMatrixAcceptanceTest`（3 个用例）
- 结果：**3 / 0 / 0 / 0**
- 本轮发现并修复真实缺陷 **D49-01**（P1 越权路径）。

## 1. 矩阵

| 场景 | 期望 | 实际 |
|---|---|---|
| 退出登录后读取数据集 | 拒绝 | 初次执行未拒绝 → **缺陷**；修复后拒绝 |
| 受限成员无 SALES BROWSE 读销售订单 | 拒绝 | PASS |
| 受限成员有 PURCHASE BROWSE 读采购订单 | 允许且仅可见授权仓 | PASS（WH01 1 行，WH02 被过滤） |
| 无 COST 读库存金额/估值 | 拒绝 | PASS |
| 无 EXPORT 导出采购订单 | 拒绝 | PASS |
| 动态授予 EXPORT 后导出 | 成功 | PASS（返回 CSV） |
| 动态撤销 EXPORT 后立即导出 | 拒绝 | PASS |
| 退出后读取订单 | 拒绝 | PASS（`TradeAccessDeniedException`） |
| 重新认证后读取 | 恢复 | PASS |

## 2. 聚合前过滤（重点）

- 管理员：WH01 10 件（100.00）+ WH02 5 件（50.00）→ 库存余额 2 行、成本 150.00；ABC 合计 150.00、占比 100.00。
- 受限成员（仅 WH01 可见 COST/OVERVIEW）：
  - 库存余额 **1 行**（主仓），成本 **100.00**；
  - ABC 分子 **100.00**、占比 **100.00%** —— 分母只含可见仓库，证明不是“先算全量再隐藏明细”。
- 结论：**权限过滤发生在聚合之前**。

## 3. 缺陷 D49-01 详情与修复

- 根因：`FormalIsolatedReportAdapter` 的 `require()` 只校验 `TradeAuthorizationService.require(operatorId, module, op)`，而部分数据集直接走 Repository（如 `searchVisible`），没有经过 `TradeReadAccess` 的会话校验；退出登录后 operatorId 仍可读。
- 修复（仅 dev 候选，不触碰正式载荷）：
  - 新增 `FormalIsolatedReportAdapter(trade, operatorId, SecuritySession)` 构造器；
  - `run()`/`export()` 入口调用 `requireCurrentOperator(sessions, operatorId)`，验证会话有效且绑定该操作员；
  - `IsolatedLedgerBootstrap.adapter()`、候选测试与既有 V4.6/V4.7 测试改用会话绑定构造器；
  - 无家庭会话的单元测试保留 2 参构造器（仅测试环境）。
- 复测：无会话读取被拒绝；正常/撤权/跨仓用例全部通过。

## 4. 结论

| 检查项 | 结果 |
|---|---|
| 无登录访问拒绝 | PASS（修复后） |
| 模块权限 | PASS |
| 成本/导出敏感权限 | PASS |
| 仓库范围隔离 | PASS |
| 聚合前过滤 | PASS |
| 运行期撤权即时生效 | PASS |
| 重新认证后恢复 | PASS |
| 跨成员/跨仓库查询 | PASS（成员隔离由正式会话身份绑定） |

## 5. 残余

- 正式载荷侧的报表适配器未接入（需 C 审批）；本修复只覆盖隔离候选。
- 访客角色只读限制由 `requireBound` 实现；本轮未新增访客专项用例，历史正式测试覆盖。
