# G15 — 最终安全、架构与性能复核

日期：2026-11-02
最终扫描：Mimosa deep scan `scan-2026-11-02T15-28-30.126Z-7748b73b8cac`
结果：**0 findings；依赖风险 0；completion=completed**
seal：`sha256:c983a74cf658c0ee4fa9ce234da0628c6940bc2c6652a5855b9077b46b3797c1`

> 0 findings 不等于安全认证；历史 `inconclusive/partial` 记录仍不得改写成安全证明。

## 1. 权限复核

| 入口 | 本轮变化 | 结论 |
| --- | --- | --- |
| 列表/搜索/筛选 | 权限变化时 `invalidate + reload`；页面隐藏释放监听 | 统一走 `AuthorizedFinanceQueryService` |
| 详情 | 打开时授权；焦点回归重新鉴权；session/权限变化关闭 | 外部撤销后已实测关闭 |
| 报表页签 | 缓存比较 `analysisRevision` | 撤销后不复用旧页签 |
| CSV/XLSX | 写前/写后校验；失败删除 | 外部中途变化仍存在毫秒级窗口 |
| 打印 | 点击时新建 ViewModel 重新查询，比较 totals | 外部撤销后已实测阻止 |
| 账户/预算/目标授权 | 未改动 | 原有服务端守卫 |
| 旧账本修复 | UNKNOWN_OWNER 永不写；事务回滚测试 | 未扩大授权 |

## 2. 历史账本

- `UNKNOWN_OWNER` 仍然只读隔离；`apply 1 FAMILY` 写入 0。
- 单成员 `NEEDS_CONFIRMATION` 需显式 owner/visibility/确认词。
- 多成员缺 owner 证据不写。
- 事务中途失败回滚测试：已插入行全部回滚，快照保留。
- 备份/恢复/体检通过。

## 3. 架构

- `ReportCenterController` 仍是工作台编排者；本轮只增加权限/版本校验，未大规模重写。
- `ReportCenterViewModel` 缓存键包含 actor/session/revision；新增 `analysisRevision()` 查询入口。
- `SecuritySession` 增加 permission generation/listener，不改变认证/会话语义。
- `PageController.onHide` 为生命周期扩展，默认空实现，不破坏现有页面。
- `TxnDetailDialog` 只增加重新鉴权，不改变详情展示。
- `LegacyAccessRepairService` 的 SQL 已移至 `LegacyAccessScanRepository`；`ArchitectureTest` 通过。

## 4. 性能

复用 `PERFORMANCE_FINAL_REPORT.md`：1K/10K/100K 矩阵；100K summary 132 ms、annual 1186 ms、peak 658 MB。未测 SQL 次数/逐帧 UI/冷启动。

## 5. 新增风险检查

| 风险 | 结论 |
| --- | --- |
| 焦点重新鉴权导致循环关闭/重开 | 详情只在焦点事件调用一次 `close`，不会自动重开 |
| 打印时同步重查造成 UI 卡顿 | 100K summary ~130 ms；可接受，未测 100K 打印点击 |
| `onHide` 未释放导致监听器泄漏 | Shell 切换/清空时调用；页面监听器可关闭 |
| 外部修改后列表不刷新仍显示旧行 | 已知边界；详情/打印有兜底，列表需刷新 |
| 打印校验后送印前竞态 | 毫秒级窗口，未消除 |

## 6. 结论

未发现新的 P0/P1。安全扫描 0 findings、依赖 0，但仅作为扫描结果记录。G15 = **PASS（无新增高危）/ PARTIAL（实时性与底层故障覆盖）**。
