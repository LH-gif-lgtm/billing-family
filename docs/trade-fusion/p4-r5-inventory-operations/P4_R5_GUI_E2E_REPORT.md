# P4_R5_GUI_E2E_REPORT

## 1. 真实调拨闭环

`TradeGuiE2ETest.transferPartialThroughRealWindows`：

- A 真实登录、绑定、打开库存 → 调拨，创建 5 单位调拨并提交。
- B 真实登录、绑定、审核，分两次调出 2+3，分两次调入 2+3。
- 验证来源仓 15、目标仓 5、在途 0、总库存 20；成本 7500/2500；母单 POSTED。
- 8 张真实截图。

结果：1/1 PASS，18.56 s。

## 2. 既有回归

- 采购/销售/付款：3/3 PASS，153.0 s（V15 系统仓排序修复后）。
- R4 退货/合并退款/分页/资金性能 + 调拨：5/5 PASS，175.3 s。
- 合计 8 个 GUI 方法全部单独通过。

## 3. 未完成

- 盘点 GUI E2E（E2E-02）。
- 普通报损 GUI E2E（E2E-03）。
- 质量处置报损 GUI E2E（E2E-04）。
- 领料/退料 GUI E2E（E2E-05/06）。
- 综合库存查询/卡片/穿透 GUI E2E（E2E-07）。

## 4. 结论

```text
调拨 GUI E2E：PASS
其他 6 组库存 GUI E2E：NOT_VERIFIED
```
