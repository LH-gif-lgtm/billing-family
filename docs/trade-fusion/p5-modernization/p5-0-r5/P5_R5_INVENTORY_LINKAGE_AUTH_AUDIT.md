# 库存关联授权审计

接管基线 `0de72f4`：V17 的 `v_inventory_ledger` 从 `biz_stock_ledger` 联接本行单据，再以 `d.source_document_id` 无条件联接母单。Repository 只以流水仓筛选，`SELECT *` 把母单编号、来源 ID、质量 ID 与子单标识交给 Service；无成本时的遮蔽不会去除这些字段。JavaFX 直接把母单编号放入「来源母单」。上一轮隔离实测母单详情拒绝但流水返回母单号/ID。

同类入口：SKU 卡片原本只遮蔽母单名称，不排除越仓子单；质量卡片只看当前/退货仓，质量详情事件由 Controller 直接查 Repository；库存母子单搜索和明细的规则不一致。移动记录里的子单 ID、行 ID、事件 ID 依赖完整父单权限，仍需核对质量关联；审计历史不能透出原始自由结构。库存 CSV 当前只导出汇总，没有单据关联列；没有库存流水 XLSX 路由。全账套复算仍需全仓及 COST。

本轮保留本仓数量事实，关联字段单独授权；搜索只匹配已授权标识，完整单据列表/卡片在 SQL 的分页和计数前排除无权记录。不变更视图和 Schema。

复核的标识不止 `source_document_id`：库存流水行 ID、文档/文档行 ID、`document_no`、`parent_document_no`、`source_quality_id`；移动的 `parent_document_id` / `parent_line_id` / `child_document_id` / `child_line_id`、`business_event_id`；质量的来源/退货/调拨与仓端点；成本的来源文档、行、成本层和业务事件；审计的对象、请求、跟踪及自由结构。可见业务父单来自 `biz_document.source_document_id`，部分调出/调入子单由 `biz_inventory_move` 记录，系统在途仓不是用户授权仓。

旧 `TradeStockRepository.ledger` 在产品没有调用者，但能返回原始单号/订单号且无会话；已经移除。带来源的成本分录和 FIFO 层已一并限制，单独获得某仓 COST 不构成对相关业务单据的授权。具体边界见 [查询修复](P5_R5_REPOSITORY_FIX_REPORT.md) 和 [安全复核](P5_R5_SECURITY_REVIEW.md)。
