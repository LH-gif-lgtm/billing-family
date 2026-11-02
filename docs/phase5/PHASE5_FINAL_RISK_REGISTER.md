# PHASE5 FINAL RISK REGISTER

> 日期：2026-11-02
> 代码 HEAD：`19a023a`
> 原则：未知/未测就是未知/未测；不把 PARTIAL 写成 PASS。

## 1. 高风险

| ID | 风险 | 等级 | 状态 | 影响 | 处理 |
| --- | --- | --- | --- | --- | --- |
| R-01 | 单页 PDF 不存在产品入口 | P2 | **BLOCKED** | F2.1 无法完成；报表始终多页 | 需产品新增“仅打印当前页/总览”或单页模板；本轮未擅自加功能 |
| R-02 | 故障/无权限视觉状态覆盖不足 | P2 | PARTIAL | 用户遇到数据库/导出/备份失败时的提示未被本轮逐项截图验证 | 后续按 `PHASE5_FAILURE_VISUAL_ACCEPTANCE.md` 注入隔离故障 |
| R-03 | SQL 计数、FX 帧时间未测 | P2 | PARTIAL | 性能证据不完整 | 后续接入安全 JDBC 计数与 AnimationTimer 采样 |
| R-04 | 100K 峰值堆 563MB | P2 | OPEN | 大账本内存压力 | 继续观察；必要时限制缓存/分页导出 |
| R-05 | T12 符号链接 NOT TESTED | P3 | NOT TESTED | Windows 权限限制 | 保留风险说明；不自动提权 |
| R-06 | Mimosa 运行时仍 inconclusive/partial | P3 | PARTIAL | 不能声明安全认证 | 最终 diff 深度扫描 0 findings；覆盖缺口仍在，保留真实状态 |
| R-07 | 手动备份/恢复未完成 GUI 点击 | P2 | PARTIAL | 用户级备份恢复链未完全证明 | 已有自动备份、服务级备份/恢复测试；后续补 GUI |
| R-08 | 成员切换/授权撤销未完成 GUI 点击 | P2 | PARTIAL | 家庭中心用户链未完全证明 | 既有服务/安全测试；后续补 GUI |
| R-09 | 访客写拒绝未捕获 | P3 | NOT TESTED | 只读语义缺少本轮截图 | 用页面下方保存按钮滚动/键盘重试 |
| R-10 | 正式发行未批准 | — | PENDING | 不能对外称正式版 | 等用户明确批准后再替换 dist/tag/push |

## 2. 已关闭

| ID | 缺陷 | 修复 | 回归 |
| --- | --- | --- | --- |
| C-01 | 编辑账单在二次验证过期后保存才报错 | `TxnEditController.submit` 对编辑也预检 | `TxnEditInteractionTest` 新增用例 |
| C-02 | 切换收入/支出后快捷分类仍是另一类型 | `TxnEditViewModel` 切换类型后 `reloadRecentPicks()` | `TxnUiViewModelTest` 新增用例 |
| C-03 | 新增账户无可见范围、创建前不预检 | `AccountEditDialog` 增加 FAMILY/PRIVATE 选择（默认 PRIVATE）+ `AccountsController` 预检 | `AccountsPageTest` 新增用例 |
| C-04 | 选中正常账单后「作废」一直禁用 | 绑定改为 `selectedItemProperty` | `TxnListInteractionTest` 新增用例 |
| C-05 | 关键词搜索把 `remark IS NULL` 带入 | SQL 改为 `IFNULL(remark,'') LIKE ?`，无关键词时绑定 `%`（两处 repository；仍为参数化查询） | `TxnListInteractionTest` 新增用例 |

## 3. 安全边界

- 管理员不自动获得其他成员 PRIVATE 数据：既有安全测试通过；
- 访客不能查看备份/恢复信息：真实 GUI 截图 `f3-guest-security.png`；
- 导出只包含当前身份可见数据：CSV/XLSX/PDF 均带“仅包含当前身份可见数据”；
- 未发现 P0/P1 数据破坏或权限泄露证据；
- 未修改真实账本、真实备份、系统打印机/安全策略。

## 4. 结论

当前没有 P0/P1 阻断项；主要残余是产品能力（单页 PDF）、故障视觉覆盖、SQL/FX 性能证据和部分 GUI 链。评级 **B**。
