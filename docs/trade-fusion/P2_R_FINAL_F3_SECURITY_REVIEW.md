# P2-R-FINAL F3 SECURITY REVIEW — 多会计事件与 P3 准入

- 日期：2026-11-05
- 工具：Mimosa（depth=deep）
- 范围：F3 事件 Repository/Service、过账调用点、F3 测试
- 结论：**本次扫描 0 findings、0 受影响依赖包**；仅代表本次扫描范围。

## 1. 扫描凭据

```text
提交前深度扫描
scanId       scan-2026-11-05T08-43-24.198Z-97aa25c30cca
seal         sha256:7fe7c48b28af1097bbaed79bb110f6c9fdd853e1fe1ca61c5ddc36305025c31a
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0

提交后完整复核
scanId       scan-2026-11-05T08-44-20.210Z-05913591ad29
seal         sha256:d5d8ace0d451de54e885d1cd2c5e22d081cb05c0a742bb2e53c7df9a9ebac3c2
findingCount 0
matchedAdvisories 0
```

提交钩子再次返回 `scanner_enobufs`，未取得完整结论；没有把钩子结果视为通过。提交后重新执行
完整深度扫描，以上第二条凭据是本次结论依据。0 findings 仅代表扫描范围，不证明项目绝对安全。

重点文件：

- `src/main/java/com/billing/trade/repository/TradeAccountingEventRepository.java`
- `src/main/java/com/billing/trade/service/TradeAccountingEventService.java`
- `src/main/java/com/billing/trade/service/TradeDocumentService.java`
- `src/main/java/com/billing/app/TradeServices.java`
- `src/test/java/com/billing/trade/TradeAccountingEventTest.java`

## 2. 安全相关设计

| 风险 | 处理 |
| --- | --- |
| 事件重复导致重复制证 | 唯一键 `(document, line, event_type, payload_version)`；事务回滚 |
| 事件与业务过账不一致 | 事件写入复用 `TradeDocumentService.post` 外层事务；失败全部回滚 |
| 撤销伪造原事件 | 找不到原 `.line` 事件即拒绝撤销，不补造事件 |
| SQL 注入 | Repository 全部参数化；测试查询使用固定字面量，无动态表名拼接 |
| 敏感数据 | payload 只含单号/类型/行号/SKU/数量/金额/来源/撤销原因，不含凭据 |
| 审计缺失 | 每笔过账/撤销仍有 `biz_business_event` + 审计记录 |
| 事件可删除 | 当前仅追加；尚无哈希链/防删除证明，P3/P4 继续 |

实现过程中 Mimosa 写入钩子拦截过测试辅助方法中的动态表名拼接；已改为每条固定 SQL
字面量方法，最终扫描 0 findings。

## 3. 未覆盖

- P3 消费端、科目映射、凭证生成尚未实现；
- 事件重放/失败重试未实现；
- UI 层无商贸事件页面；
- 0 findings 不等于项目绝对安全，真实数据迁移仍需演练。
