# P5-0-R3 安全复核

## 已验证

- 修复的旧财务报表入口要求当前有效 Billing 会话与 ACTIVE 商贸操作员绑定，伪造 ID、退出/过期/停用/撤销会话被拒。
- 库存估值及本轮发现的成本标签/单据成本明细读取，在 SQL 级以 COST 仓权限过滤；不以 DETAIL、OVERVIEW、EXPORT 或报表 BROWSE 隐式授予 COST。
- 无新增缓存。权限代次与会话代次在报表查询返回前复核。测试数据在临时 SQLite，正式发行物与真实账本只读。

## 独立扫描状态

当前会话工具清单没有 Mimosa deep 接口，`Get-Command mimosa` 未找到可执行命令。**本轮未运行新的 Mimosa 扫描，结论 `NOT_VERIFIED`。** P4 的独立扫描与 Hook `scanner_enobufs` 历史记录不能替代 R3 源码扫描，不能声称 0 findings 或完整认证。需在有工具的环境对最终代码提交扫描并归档 scanId、coverage、findings、依赖公告与封印；Hook 单独标 `NOT_VERIFIED`，直至真实成功。

## 新发现及边界

- R3 静态追踪发现 `TradeWorkbenchController.costTab` 原直接调用 `TradeCostService.poolList()/recentEntries(80)`，`TradeActionDialogs.inventoryDocumentDetail` 原直接读完整成本分录。这是与旧估值同类的 GUI 成本绕过，R3 已将这两个显示点改为授权查询；不能继续沿用 R2“未发现 GUI 成本读取”作为当前完整事实。R2 的准确表述仅为“未发现**旧财务报表服务五入口**的 GUI 调用”。
- `TradeCostService` 仍提供给内部业务/测试使用的原始 `poolList/pool/layers/recentEntries/entriesForDocument`，`TradeServices.costService()` 也公开。当前 GUI 成本读取点已调整，但这些原始方法本身并无会话授权；**它们不得成为 P5 新报表数据源**。若将“任何 Service 直接调用都不能读成本”作为准入条件，需要下一轮决定是否增加独立内部/授权 API 分层并改既有测试调用链。本轮不擅自重构成本引擎。
- `TradeWorkbenchController.render()` 仍直接读全局库存数量、应收/应付及多类交易资料，未按 R3 仓范围/报表权限逐项审计。页面导航可达性与最终用户数据泄漏程度未做真实 GUI 复现；P5 专业报表开发前需单独完整审计此工作台，不能把本轮七个报表/成本接口测试扩大为全商贸 UI 安全认证。
- 旧凭证报表授权拒绝抛异常，但缺独立失败审计记录；新架构须复用审计服务实现，并测试不会写出敏感查询参数。当前不可宣称审计闭环。

因此，针对修复接口的负向测试可判通过；**全商贸统一财务访问的安全门禁仍为 `PARTIAL`**，Mimosa 扫描 `NOT_VERIFIED`。这些限制必须在最终 Gate 0 判定保留。
