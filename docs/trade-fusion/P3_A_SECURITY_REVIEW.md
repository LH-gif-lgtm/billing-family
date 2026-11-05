# P3-A SECURITY REVIEW — 会计政策与事件完整性

- 日期：2026-11-05
- 工具：Mimosa depth=deep
- 结论：**本次扫描 0 findings、0 受影响依赖包**；只代表本次范围，不等于项目绝对安全。

## 1. 扫描凭据

```text
scanId       scan-2026-11-05T10-35-23.233Z-554fc357c106
seal         sha256:13aea5fd0b5ad25d1aebb0371de5b1f69e3f16886ba7104de212d8fdeaf15d20
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0
```

重点文件：

- `TradeAccountingOperationEventRepository/Service`
- `TradeSettlementService` / `TradePayableService` / `TradeRefundService`
- `TradeOffsetService` / `TradeFundTransferService` / `TradeReversalService`
- `V8__p3_operation_events.sql`
- `TradeAccountingOperationEventTest`

## 2. 安全设计

| 风险 | 处理 |
| --- | --- |
| 资金业务无事件 | V8 独立 operation event；收款/付款/核销/退款/抵销/转账/冲正均发射 |
| 事件重复 | `(source_type, source_id, event_type, payload_version)` 唯一键 |
| 事件与业务不一致 | 发射与业务写入同一服务事务；失败整体回滚 |
| SQL 注入 | 全部参数化；无动态表名/拼接 |
| 敏感数据 | payload 仅业务 ID/金额/原因，不含 PIN、密码、token |
| 权限 | 沿用 F2 Service 层权限；事件服务不对外暴露 UI |
| 政策虚构 | 无依据项标 `BLOCKED`，成本/科目使用 `TEST_POLICY` |

## 3. 保护资产

P3-A 全量 1100 tests 后复核：根账本、dist、release-personal、旧原件 112/112、根 31 个日志
均未变化；未 push 远程。详见 `P3_A_ACCOUNTING_ARCHITECTURE.md` 与 `PROTECTED_ASSETS.md`。

## 4. 未覆盖

- P3-B 成本引擎、P3-C 凭证、总账/结账/报表尚未实现；
- 真实经营数据不可逆结转未执行；
- 0 findings 不替代会计合规审查。
