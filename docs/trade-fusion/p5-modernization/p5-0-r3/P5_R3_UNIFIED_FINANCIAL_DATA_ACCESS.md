# P5-0-R3 统一财务数据访问边界

建议 P5 新专业报表严格沿用现有链：

```text
SecuritySession.requireCurrent
  → identityId ↔ ACTIVE TradeOperator 绑定
  → TradeModule/TradeOperation
  → InventoryAction.COST / EXPORT（需要时）
  → 已授权仓范围
  → 参数化 SQL 在聚合、COUNT、分页、导出之前过滤
  → 返回前复查会话与授权代次
  → 结果
```

R3 只把**旧五入口**接回现有边界；这不是新权限体系，也没有建立通用“可任意读 Repository”的报表框架。Controller 不得把任意传入 operatorId 视为身份；当前兼容 API 虽保留 `long operatorId` 形参，服务会与当前会话强绑定，冒用必拒绝。未来新 UI 应从当前会话解析已绑定操作员再调用。Repository 只作为 Service 内部数据源，不能直接暴露给 Controller。

报表缓存当前不存在，本轮不新增。将来若缓存，键须含身份、操作员、权限代次、仓范围、查询条件和报表类型，且撤销/切换后主动失效。拒绝行为应由现有审计设施记录；R3 保留既有库存授权拒绝审计，旧凭证报表的独立拒绝审计仍需专项设计，不能把异常抛出本身说成审计记录。文件导出应先用 EXPORT 再检查 COST 对成本列，写文件前后复核权限并避免部分文件泄漏。
