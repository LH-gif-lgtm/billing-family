# 决策登记

| 编号 | 事项 | 状态 | 需谁决定 |
|---|---|---|---|
| D-01 | 销售成本结转与退货冲减口径 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-02 | 毛利口径（含退货、运费、税） | NEEDS_POLICY_DECISION | 用户/会计 |
| D-03 | 库存周转平均库存与期间 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-04 | 应收账龄起算与节假日 | NEEDS_POLICY_DECISION | 用户/会计 |
| D-05 | Gate0 补偿控制是否接受 | PENDING | 用户 |
| D-06 | 符号链接管理员执行窗口 | DONE | 用户 |
| D-07 | 生产迁移与发行批准 | PARTIAL（ZIP 优先；MSI 暂缓；发行未批） | 用户 |
| D-08 | 销售成本跨期归属/退货恢复时点 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-09 | 毛利是否扣运费/折扣/税 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-10 | 库存周转平均库存法与期间 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（A；正式会计待验） | 用户 |
| D-11 | 应收账龄起算/截止/节假日/坏账 | USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED（B：开票账龄+到期逾期双口径；正式会计待验） | 用户 |
| D-12 | G0-1 安全验收体系迁移到独立方案 | APPROVED / HOOK_INSTALLED（V7.2） | 用户 |

已定：MOVING_AVERAGE 正式 + FIFO 保留；不引入 weighted_fifo；不接网络/云。

D-08～D-11 的候选选项、推荐值与数字示例见 `R12_POLICY_DECISION_PACK.md`；
D-05～D-11 的原始定义、选项、影响、失败风险与审批格式见 `D05_D11_DECISION_SHEET.md`；
D-08～D-11 的推荐政策、公式、两个数字案例、跨期/退货、报表影响、历史重算与未批准默认行为
见 `D08_D11_CONFIRMATION.md`。
2026-11-13 用户选择 **D-08=A、D-09=A、D-10=A、D-11=B（双口径）**；
隔离实现与 24 项回归见 `D08_D11_APPROVED_ISOLATED_IMPLEMENTATION.md`。
状态 `APPROVED_ISOLATED`，正式会计适用性、法定报表与生产默认仍待审批；
不得据此重算历史、改 Schema V17 或写真实账本。
旧 MDB 范围变更待用户确认，见 `TARGET_SCOPE_AND_RELEASE_DECISIONS.md`。

D-12 审批 1 APPROVED（新体系候选基础）、2 APPROVED（并行门禁）、3 APPROVED_AND_INSTALLED（正式 Hook 已替换）、4 APPROVED_WITH_CONDITIONS（依赖 CVE）、5 ISOLATED_DEVELOPMENT_ONLY（残余风险）。
新标准见 `GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`；临时 Hook 验证见 `HOOK_REPLACEMENT_APPROVAL_REQUEST.md`；真实 Hook 已替换：新 `3d0098ac...`；旧 `373de4fe...` 双备份，可回滚。

D-13（2026-11-14）：真实小管家 MDB 历史迁移 `OUT_OF_CURRENT_RELEASE_SCOPE / USER_APPROVED`；
迁移能力/测试/证据保留；空白账套与期初建账转入当前发行必选功能，期初受权写入已 `ISOLATED_VERIFIED`。
