# A2 — 隐私隔离与权限穿透

时间：2026-11-03
结论：**PASS（本轮授权/隔离测试 + 最终候选 GUI 的授权、撤销、重登验证）。**

## 1. 定向测试

本轮实际执行：

| 测试类 | Tests | 结果 |
| --- | --- | --- |
| TxnAuthorizationChainTest | 3 | PASS |
| ReportAuthorizationTest | 1 | PASS |
| FamilyFinanceAuthorizationTest | 6 | PASS |
| ImportAuthorizationTest | 4 | PASS |
| SessionRaceSecurityTest | 11 | PASS |
| RoleChangeSessionSecurityTest | 9 | PASS |
| PrivilegedGuardNegativeTest | 12 | PASS |

合计 46 tests，0 failures / 0 errors。

覆盖：

- ADMIN/MEMBER/GUEST 角色；
- FAMILY/PERSONAL_SHARED/PRIVATE；
- 直接资源 ID 越权（AccessDenied）；
- 列表/详情/报表/导入边界；
- 会话切换、角色变化、旧会话失效；
- 授权撤销后查询立即拒绝。

## 2. 最终候选 GUI

候选复制到独立目录，使用 A1 合成账本：

1. MEMBER-B 登录；授权前只能看自己的 104 与 FAMILY 50，看不到 A 的 102。
2. A 授权 102 给 B；B 搜索 `TXN-A-PRIVATE-102`，列表仅该行。
3. 打开详情：`DETAIL_HAS_102=True`、`DETAIL_HAS_AMOUNT=True`。
4. 报表：¥206.77；CSV 含 206.77/67.89；XLSX 含明细 102。
5. A 撤销授权；B 重登：
   - 列表 102 消失；
   - 搜索空结果；
   - 报表 ¥138.88；
   - CSV 不含 67.89/206.77；
   - XLSX 不含 102。
6. 管理员不能读取 A/B 的 PRIVATE：`TxnAuthorizationChainTest` 中管理员列表/报表/CSV 均排除；详情抛 AccessDenied。

## 3. 缓存与撤销

- 报表页签缓存按 `analysisRevision` 失效。
- 详情在会话清除/权限变化/焦点回归时重新鉴权。
- 打印预览点击打印时重新查询当前报表，外部撤销会被阻止。
- 列表外部数据变化约 2 秒刷新；撤销后重登立即不可见。

## 4. 未在本轮 GUI 执行

- 访客 D 的真实 GUI 写入拒绝（自动化测试覆盖角色守卫）。
- 四个同时在线会话（产品单实例，不支持）。
- 通过统计/导出推导不可见金额的主动攻击脚本（测试覆盖授权查询边界，但未做专门攻击脚本）。

## 5. 判定

未发现可重复的 PRIVATE 数据泄露或越权。A2 **PASS**（本轮已执行范围）。
