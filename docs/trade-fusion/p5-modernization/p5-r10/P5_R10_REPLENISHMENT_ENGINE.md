# P5-R10 智能补货引擎

## 公式

```text
IP   = OnHand + OnOrder − Backorders
ROP  = ⌈d̄ × L⌉ + SS
目标 = ⌈d̄ × (L + 7 天复核期)⌉ + SS
建议量 = IP < ROP ? roundUpToPack(max(0, 目标 − IP), pack) 且满足 MOQ : 0
```

- 建议量非负；向上取整到包装倍数；低于 MOQ 时补到 MOQ 的整数倍。
- 仓库容量约束：`可入库容量 = 2000 − 实物 − 未交付`，建议量超过时截断并写说明。
- 预算：默认 10 万元；累计预计金额超预算时整体标记 `withinBudget=false` 并统计超限项，不静默丢弃建议。
- 优先级：IP < SS → 紧急补货；IP < ROP → 高优先级；有缺口 → 普通补货；否则暂不补货。
- 预计金额 = 建议量 × 单位成本；无 COST 权限为 null，页面显示“—”。

## 映射与防重复

- OnOrder 取正式语义的“已确认未交付采购”，原型覆盖 REVIEW/APPROVED/PARTIAL 的未履约行。
- 在途调拨不计入 OnOrder；不可售与待检不计入 OnHand；Backorders 固定 0 并在页面注明。

## 业务联动

1. 补货页“生成演示采购计划”仅在当前会话记录摘要与 `planned` 标记，不创建正式订单。
2. 抽屉提供“打开采购中心”，跳转采购工作台。
3. 8 个决策报表数据集中“补货建议”复用同一结果，供设计器筛选/分组。

## 不变量测试

`DecisionEngineTest.replenishmentAndTransfersRespectInvariants`：

- 建议量 ≥0；>0 时整除包装倍数；无容量截断时 ≥MOQ。
- 合计金额 = 各行预计金额之和。
- 补货与调拨共享同一安全库存结果，跨模块一致。

## 截图

`evidence/stage-captures/decisions/replenishment.png`（计划按钮、优先级与预算状态）。
