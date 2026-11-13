# 决策登记

| 编号 | 事项 | 状态 | 需谁决定 |
|---|---|---|---|
| D-01 | 销售成本结转与退货冲减口径 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-02 | 毛利口径（含退货、运费、税） | NEEDS_POLICY_DECISION | 用户/会计 |
| D-03 | 库存周转平均库存与期间 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-04 | 应收账龄起算与节假日 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-05 | Gate0 补偿控制是否接受 | PENDING | 用户 |
| D-06 | 符号链接管理员执行窗口 | PENDING | 用户 |
| D-07 | 生产迁移与发行批准 | PENDING | 用户 |
| D-08 | 销售成本跨期归属/退货恢复时点 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-09 | 毛利是否扣运费/折扣/税 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-10 | 库存周转平均库存法与期间 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-11 | 应收账龄起算/截止/节假日/坏账 | NEEDS_POLICY_DECISION | 用户/会计 |

已定：MOVING_AVERAGE 正式 + FIFO 保留；不引入 weighted_fifo；不接网络/云。

D-08～D-11 的候选选项、推荐值与数字示例见 `R12_POLICY_DECISION_PACK.md`；
D-05～D-11 的原始定义、选项、影响、失败风险与审批格式见 `D05_D11_DECISION_SHEET.md`；
D-08～D-11 的推荐政策、公式、两个数字案例、跨期/退货、报表影响、历史重算与未批准默认行为
见 `D08_D11_CONFIRMATION.md`。
`FinancePolicyScenarioTest` 4 项已证明现有契约可表达各候选口径。政策仍未批准，
正式报表不得采用候选默认值。
