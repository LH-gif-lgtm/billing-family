# P3-FINAL F1-F4 SECURITY REVIEW

- 日期：2026-11-05
- 工具：Mimosa depth=deep
- 结论：**本次扫描 0 findings、0 受影响依赖包**；不构成绝对安全或会计合规证明。

## 1. 扫描凭据

```text
提交前深度扫描
scanId       scan-2026-11-05T14-00-54.742Z-d0e5d27252de
seal         sha256:acaf68bb306aa9be83175fe0427010999448bfa86f8eef1a94fa579f692f9001
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0

提交后完整复核
scanId       scan-2026-11-05T14-06-44.730Z-9ad3804da088
seal         sha256:1324b46861de9ec639a988c99786c78de34c28273be285249626235b481bff49
findingCount 0
matchedAdvisories 0
```

提交钩子再次返回 `scanner_enobufs`；未把钩子结果视为通过，提交后重新执行完整深度扫描。

重点：`TradeVoucherRepository`、`TradeAccountingSettingRepository`、
`TradeVoucherWorkflowService`、`TradeManualVoucherService`、`TradeVoucherService`、
`TradeCostService`、`TradeCostAdjustmentService`、`TradeAccountingPolicyService`、
V11/V12 迁移、生命周期与迁移测试。

## 2. 安全设计

| 风险 | 处理 |
| --- | --- |
| 自审/单人双角色 | SEPARATION 下审核人必须不同于制单人；真实 operator id 比较 |
| 历史审批伪造 | V10→V11 不写 approved_by/submitted_at/history；迁移测试 |
| 已过账凭证被修改 | 只有 DRAFT 可改；POSTED 只能冲销生成反向凭证 |
| 手工凭证越权/控制科目 | 权限 + 原因；控制科目 FUND/EXECUTE；只写总账 |
| 手工凭证改库存/银行 | 不支持；控制科目差异由总账对账暴露 |
| 负成本层 | 禁止；来源层不足按当前 FIFO 层替代，仍不足即失败 |
| 跨期改写 | 关闭期间禁止冲销/调整；只用当前 OPEN 期间差额更正 |
| 重复制证/冲销 | 唯一键 + 状态机 + 历史；幂等 |
| SQL 注入 | 全部参数化/固定字面量；无动态表名拼接 |
| 政策冒充正式 | TEST/MANAGEMENT/CONFIRMED 三态；非 CONFIRMED 拒绝法定声明 |

## 3. 未覆盖

- 正式准则/税务/历史成本/法定报表；
- FIFO 成本层批量重建/重算；
- 凭证附件内容存储与恶意文件扫描；
- 旧系统行级黄金样本提取；
- 真实账套迁移演练；
- 0 findings 不等于绝对安全。
