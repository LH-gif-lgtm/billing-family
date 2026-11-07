# P4_ACCOUNTING_UI_REPORT

## 实现

- 会计 Tab 展示最近 50 张 `POSTED` 凭证
- 列：凭证号、日期、期间、借方、贷方、状态
- 数据来自 `TradeVoucherRepository.findByStatus("POSTED",50)`

## 未实现

- 凭证详情/分录
- 手工凭证、提交、审核、过账、冲销
- 科目余额、总账、明细账、试算平衡
- 会计期间/结账检查
- 正式/管理报表

## 安全

- 未把 TEST 科目表标为正式政策
- 未生成法定报表
- 未接凭证写操作

```text
凭证列表：PASS
会计工作流 GUI：NOT_IMPLEMENTED
P4-7 门禁：BLOCKED
```
