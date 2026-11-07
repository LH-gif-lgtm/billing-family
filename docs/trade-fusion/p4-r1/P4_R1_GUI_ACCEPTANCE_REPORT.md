# P4_R1_GUI_ACCEPTANCE_REPORT

## 已实现

- 商贸工作台真实加载（FXML + `onShow`）
- 7 个只读 Tab
- 新增“绑定当前身份”按钮：
  - 调用 `TradeIdentityService.bindCurrent`
  - 未绑定显示“绑定当前身份”
  - 已绑定显示“商贸身份已绑定”并禁用
- 绑定成功后刷新数据

## 验证

- `mvn -q -Dtest=FxmlLoadTest test`：PASS
- `TradeIdentityServiceTest`：PASS
- `TradeMasterDataCrudTest`：PASS

## 未验证/未实现

| 项 | 状态 |
|---|---|
| 真实窗口截图 | NOT_VERIFIED |
| 商品/供应商/仓库新增表单 | NOT_IMPLEMENTED |
| 采购订单/审核/入库页面 | NOT_IMPLEMENTED |
| 五个分辨率 | NOT_VERIFIED |
| 125%/150% DPI | NOT_VERIFIED |
| 深浅主题 | NOT_VERIFIED |
| 表格滚动/分页 | NOT_VERIFIED |

## 结论

```text
工作台加载：PASS
身份绑定按钮：PASS
基础资料写 GUI：NOT_IMPLEMENTED
采购 GUI：NOT_IMPLEMENTED
视觉验收：NOT_VERIFIED
```
