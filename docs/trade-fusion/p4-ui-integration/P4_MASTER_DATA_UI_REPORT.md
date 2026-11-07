# P4_MASTER_DATA_UI_REPORT

## 实现

- 基础资料 Tab 展示：
  - 商品：编码、名称、单位、状态
  - 往来单位：编码、名称、电话、状态
- 数据来自 `TradeMasterDataRepository.listGoods/listParties/listUnits`
- 只读表格，空状态“暂无数据”

## 未实现

- 新增/编辑商品、SKU、条码、分类、辅助单位
- 新增/编辑客户、供应商、仓库、资金账户
- 表单校验、未保存提醒、审核

## 原因

P4 未建立商贸操作员会话绑定；在未认证身份下开放写操作会违反 P4 安全边界。  
因此本轮先完成真实数据只读接入，写页面需与操作员会话一起设计。

```text
列表：PASS
详情：NOT_IMPLEMENTED
新增/编辑：NOT_IMPLEMENTED
GUI 写验收：BLOCKED
```
