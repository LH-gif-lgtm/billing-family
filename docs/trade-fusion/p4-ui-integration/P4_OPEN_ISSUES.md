# P4_OPEN_ISSUES

## P0（阻断 P4 完成）

| ID | 问题 | 证据 | 影响 | 状态 |
|---|---|---|---|---|
| P0-01 | 采购/销售 GUI 写闭环未实现 | P4_E2E | 第一条强制业务闭环未通过 | BLOCKED |
| P0-02 | 商贸操作员会话绑定未实现 | P4_ACCESS_CONTROL | 不能开放敏感写操作 | BLOCKED |
| P0-03 | 基础资料新增/编辑未实现 | P4_MASTER_DATA | 无法通过 GUI 建商品/客户/供应商 | BLOCKED |
| P0-04 | 库存盘点/调拨/报损/领料未接 UI | P4_INVENTORY | P4-5 门禁未过 | BLOCKED |
| P0-05 | 收付款/核销/退款/冲正未接 UI | P4_AR_AP_FUND | P4-6 门禁未过 | BLOCKED |
| P0-06 | 凭证工作流/总账/试算未接 UI | P4_ACCOUNTING | P4-7 门禁未过 | BLOCKED |
| P0-07 | 真实 GUI 截图/视觉验收未做 | P4_VISUAL_QA | 不能宣称视觉达标 | NOT_VERIFIED |
| P0-08 | 端到端 GUI 测试未执行 | P4_E2E | 不能用服务测试代替 | NOT_VERIFIED |

## P1

| ID | 问题 | 状态 |
|---|---|---|
| P1-01 | 管理报表独立页面未实现 | NOT_IMPLEMENTED |
| P1-02 | 单据编辑器/DocumentLinesEditor 未实现 | NOT_IMPLEMENTED |
| P1-03 | 表格分页/虚拟化/排序未实现 | NOT_IMPLEMENTED |
| P1-04 | 查询在 UI 线程同步执行 | OPEN |
| P1-05 | 125%/150% DPI、深浅主题未测 | NOT_VERIFIED |
| P1-06 | 性能 1k/10k 数据未测 | NOT_VERIFIED |

## P2

| ID | 问题 | 状态 |
|---|---|---|
| P2-01 | 金额列右对齐未统一 | OPEN |
| P2-02 | 面包屑/未保存提醒未实现 | OPEN |
| P2-03 | 商贸工作台无图表 | OPEN |

## P3

| ID | 问题 | 状态 |
|---|---|---|
| P3-01 | 页面拆分为独立 NavItem 未做 | OPEN |
| P3-02 | 打印/导出未接 | OPEN |

## 结论

```text
P4-0：PASS
P4-1：PARTIAL（只读工作台）
P4-2~P4-7：PARTIAL/BLOCKED（只读）
P4-8：PARTIAL
```
