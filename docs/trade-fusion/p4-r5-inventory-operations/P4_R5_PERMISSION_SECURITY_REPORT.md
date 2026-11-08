# P4_R5_PERMISSION_SECURITY_REPORT

## 1. 已实现

- 所有库存服务使用 `TradeModule.INVENTORY` 的 BROWSE/EDIT/AUDIT/EXECUTE/VOID。
- GUI 不传可信 operatorId；操作员来自当前 Billing 身份绑定。
- 调拨/领料/报损/盘点审核统一走 `approveOperation`，制单人/提交人不能自审。
- 过账、冲正、盘点快照都要求期间开放或状态匹配。
- 所有库存作业写业务事件/审计；子单据也有独立审计。

## 2. 未完成

- 未拆分“库存查看/调拨/调拨审核/盘点/盘点审核/报损/报损审核/领料/发料/退料/导出”的细粒度权限；当前统一使用 INVENTORY 模块操作。
- 未做权限撤销后的缓存/会话矩阵测试。
- 未做导出权限测试。
- 未做冒用 operatorId 的 GUI 自动化负例矩阵。

## 3. 结论

```text
服务层权限/自审分离：PASS
细粒度库存权限：NOT_IMPLEMENTED
导出权限：NOT_VERIFIED
```
