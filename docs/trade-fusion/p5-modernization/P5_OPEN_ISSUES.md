# P5-0 待解决事项

| ID | 等级 | 事实与影响 | 处理门槛 |
|---|---|---|---|
| P5-OI-01 | Gate 0 | 任务书写 `weighted_fifo`，代码只实现 `MOVING_AVERAGE` 与 `FIFO`；成本口径不可猜测 | 明确是组合政策名称还是新算法需求；P5 分析先取真实成本池/分录 |
| P5-OI-02 | Gate 0 | 旧报表 114 样式缺完整公式/字段，14 APT 与 20 布局不可直接解码 | 锁定逐项证据规则：不足标 `UNVERIFIED`，不要按资产数承诺页面数 |
| P5-OI-03 | Gate 0 | 商贸保存报表方案无已发现专用表/服务 | 确认追加迁移的最小实体、所有者、授权范围及历史方案兼容 |
| P5-OI-04 | P5-2 | 当前商贸财务报表 `TEST_POLICY`，法定政策仍阻断 | 管理报表明显标注，法定报表不进入通过清单 |
| P5-OI-05 | P5-4 | 缺预留库存事实、交期实测、季节样本 | 模型按数据充足度降级；不得填假值 |
| P5-OI-06 | P5-7 | P4 GUI 的 100/125/150 为逻辑缩放，非 Windows 原生 DPI | 发布前独立实机验证 |
| P5-OI-07 | P5-7 | P4 Mimosa 独立扫描 0 findings，但 Hook `scanner_enobufs` 未验证 | 扫描渠道及覆盖单独记录 |
| P5-OI-08 | Gate 0 安全 | `TradeFinancialReportService` 五个公开读取入口仅经 `TradeAuthorizationService.require(operatorId, ...)`；该方法查操作员权限但不核对当前会话。`inventoryValuation` 还遍历全部成本池且不检查仓范围/COST | 先界定现有调用可达性并给出会话绑定与库存成本授权修复方案；禁止作为 P5 报表源 |
| P5-OI-09 | P5-4 | P4 总览跨仓逐仓取页后合并，查询数随仓数增加 | 用多仓压力数据测；必要时单 SQL 授权仓过滤 |

这些条目是设计/验证缺口；本轮未修改任何业务规则或迁移。Gate 0 决策在 `P5_DECISION_RECORD.md` 汇总。

## 2026-11-09 R2 补充（保留上轮记录）

- `SEC-P5-R2-01` P0 服务层：旧商贸财务报表五个公开入口无当前会话绑定；隔离测试已证明无会话读数。当前 GUI 可达性未证实，详见 `p5-0-r2/P5_R2_FINANCIAL_REPORT_AUTH_AUDIT.md`。
- `SEC-P5-R2-02` P0 服务层：库存估值借用往来 BROWSE，并读取全仓成本池；缺 COST、仓范围及 SQL 先过滤。详见 `p5-0-r2/P5_R2_INVENTORY_VALUATION_SECURITY_AUDIT.md`。
- `P5-R2-D01`：仓库未发现 `weighted_fifo` 旧正式定义，需用户明确是两算法统称还是第三算法。
- R2 Gate 0 判定：`BLOCKED`，证据与整改顺序见 `p5-0-r2/P5_R2_GATE0_DECISION.md`。

## 2026-11-09 R3 当前补充（不改写 R1/R2 历史）

- `SEC-P5-R2-01/02` 的旧财务报表入口已做会话绑定和 SQL 仓范围/COST 修复；负向测试结果见 `p5-0-r3/P5_R3_NEGATIVE_TEST_REPORT.md`。R2 上文的“尚未修”是 R2 当日状态。
- 新追踪到商贸工作台成本标签/单据成本明细原走无权限成本读取；R3 已将这两个显示点改走授权读。原始 `TradeCostService` 读 API 和工作台其他全局统计仍待独立权限分层审计，不得作为 P5 新报表源。
- `P5-OI-01` 在 R3 关闭。正式成本口径采用现有移动加权平均，取消没有原始公式的 `weighted_fifo` 目标。参见 `p5-0-r3/P5_R3_WEIGHTED_FIFO_DECISION.md`。
- R3 当前 Gate 0 以新增 `P5_GATE0_DECISION.md` 为准；Mimosa 深扫在本会话不可用，继续 `NOT_VERIFIED`。
