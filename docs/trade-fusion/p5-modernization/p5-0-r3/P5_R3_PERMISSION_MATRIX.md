# P5-0-R3 报表权限矩阵

所有 A–G 均先需有效家庭会话，当前身份绑定对应 ACTIVE TradeOperator，并具备 `RECEIVABLE_PAYABLE/BROWSE`；缺任何一项时五类读入口均拒绝。下表为**额外的库存估值**权限，测试使用两个隔离仓，均非系统在途仓。

| 身份 | 库存动作及仓 | 估值预期 | 导出预期 |
|---|---|---|---|
| A | OVERVIEW / 仓1 | 拒绝，BROWSE 不推出 COST | 无 EXPORT |
| B | DETAIL / 仓1 | 拒绝，DETAIL 不推出 COST | 无 EXPORT |
| C | DETAIL+COST / 仓1 | 仅仓1；仓2金额及行数不可见 | 无 EXPORT |
| D | DETAIL+COST / 仓1、2 | 仅授权两仓 | 无 EXPORT |
| E | DETAIL+EXPORT / 仓1 | 拒绝，EXPORT 不推出 COST | 可按已有库存台账规则导出数量；成本应屏蔽 |
| F | COST / 仓1 | 仅仓1，不需因 COST 自动授予 EXPORT | 拒绝 |
| G | 无库存动作 | 拒绝 | 拒绝 |

`inventoryValuation` 当前返回 SKU×仓行，无分页/总数/文件导出 API。未来若增加这些结果，查询 COUNT/SUM/EXPORT 必须使用相同授权 WHERE，不能以本矩阵代替新增接口验收。访客仅在已有只读授权时可读；不得通过访客角色自动获得 COST。
