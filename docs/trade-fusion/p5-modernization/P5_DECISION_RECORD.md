# P5-0 决策记录（2026-11-09）

| ID | 决策 | 状态 | 依据 |
|---|---|---|---|
| D01 | T1.7-01=C：旧报表逐资产重现+设计器 | LOCKED | 用户 P5 任务书 |
| D02 | T1.7-04=C：完整智能库存 | LOCKED | 用户 P5 任务书 |
| D03 | 智能建议不自动生成正式单据 | LOCKED | 用户 P5 任务书 |
| D04 | 数据不足拒绝、解释和可信度 | LOCKED | 用户 P5 任务书 |
| D05 | 家庭和商贸核算/授权隔离 | LOCKED | 用户 P5 任务书 |
| D06 | 不把 TEST_POLICY 当作法定会计结论 | LOCKED | `TradeFinancialReportService`、P3 阻断记录 |
| D07 | 报表源由代码白名单注册、方案用类型化 DSL | PROPOSED | 防任意 SQL 与授权旁路 |
| D08 | 保存方案考虑追加式 V18，不使用全局 `app_setting` | PROPOSED | 缺少所有者和授权范围字段 |
| D09 | `weighted_fifo` 的产品含义 | NEEDS_DECISION | 当前成本引擎仅 `MOVING_AVERAGE` / `FIFO` |
| D10 | 旧资产缺公式/布局时标 `UNVERIFIED` | PROPOSED | `LEGACY_ASSET_REGISTER.md` 证据等级 E1 |
| D11 | PDF 输出依赖 | DEFERRED | 先评估许可证、体积、维护、安全 |
| D12 | 旧商贸财务报表 Service 的会话/仓/成本授权边界 | NEEDS_SECURITY_REVIEW | 当前公开读取入口仅查传入 operatorId 的权限 |

Gate 0 建议：`PENDING`。D09 必须澄清，D12 必须完成安全可达性审查；D07/D08/D10 需正式审查后冻结。用户已锁定的 D01–D06 不重复询问。P5 功能开发尚未开始。

## 2026-11-09 R2 追加判定

| ID | 当前事实 | 选项与代价 | 建议 / 状态 |
|---|---|---|---|
| P5-R2-D01 | 仓库只实现 MAVG/FIFO；`weighted_fifo` 无旧定义 | A=两算法二选一的统称，兼容现有 V9/历史；B=第三算法，需公式、版本、迁移与历史兼容 | 推荐 A，但 `NEEDS_USER_DECISION`，不擅自锁定 |
| P5-R2-D02 | 财务报表五入口无会话绑定，库存估值缺 COST/仓边界 | 最小修 Service/Repository+真实会话测试；不改变成本口径/Schema | `NEEDS_USER_APPROVAL_FOR_CODE_FIX`；修复前禁止复用 |

R2 Gate 0 为 `BLOCKED`；上方第一轮 PENDING 保留为历史状态。详见 `p5-0-r2/P5_R2_GATE0_DECISION.md`。

## 2026-11-09 R3 决策冻结状态

| ID | 决定 / 证据 | 状态 |
|---|---|---|
| P5-R3-D01 | 用户同意采用现有 `MOVING_AVERAGE` 作为 P5 正式成本口径，取消无原始公式的 `weighted_fifo` 目标。传统 FIFO 路径保留 | `CONFIRMED` |
| P5-R3-D02 | 旧财务报表与 GUI 成本显示点已接会话及 COST/仓范围。撤销最后一个成本仓后立即拒绝 | `IMPLEMENTED`（本轮入口） |
| P5-R3-D03 | 现有原始 `TradeCostService` 读取方法与工作台其他全局汇总尚未做统一访问分层，新的 Mimosa deep 扫描也未运行 | `SECURITY_PARTIAL` |

R2 表中“推荐 A”和“修复待批准”均为当时状态，不能当作当前批准或完成。当前门禁见 `P5_GATE0_DECISION.md`。
