# P3-C/D/E SECURITY REVIEW — 凭证、总账、期间与报表

- 日期：2026-11-05
- 工具：Mimosa depth=deep
- 结论：**本次扫描 0 findings、0 受影响依赖包**；只代表本次范围。

## 1. 扫描凭据

```text
提交前深度扫描
scanId       scan-2026-11-05T11-27-02.710Z-c7c281b37f37
seal         sha256:2b378a780b7e6570d84f9b6a01783bca02bc3c7e00f7af3081d7215cfb39d4b3
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0

提交后完整复核
scanId       scan-2026-11-05T11-28-56.809Z-58aaa6d67845
seal         sha256:01c6caaee27a812271adac2e543243d3f251834f0224e906bbc0ce05a876e364
findingCount 0
matchedAdvisories 0
```

提交钩子再次返回 `scanner_enobufs`；未把钩子结果视为通过，提交后重新执行完整深度扫描。

重点文件：

- `TradeAccountRepository` / `TradeVoucherRepository` / `TradeVoucherFailureRepository`
- `TradePeriodCloseRepository` / `TradeFundLedgerRepository`
- `TradeVoucherService` / `TradeLedgerService` / `TradeFinancialReportService`
- `V10__p3_vouchers_ledger.sql`
- `TradeVoucherEngineTest` / `TradeLedgerCloseTest`

## 2. 安全设计

| 风险 | 处理 |
| --- | --- |
| 借贷不平衡 | Service 计算借/贷合计；不平或 0 拒绝 |
| 重复凭证 | 唯一键 `(source_type,source_id,event_type,rule_code,rule_version)` |
| 制证失败被掩盖 | 失败表 OPEN；事件保持 PENDING；结账阻断 |
| 撤销无凭证 | 先生成/确认原凭证，再生成借贷互换反向凭证；`reversal_of_voucher_id` |
| 已关闭期间写入 | 单据过账期间检查；关闭状态；反结账需权限/原因/后续期间检查 |
| 结账掩盖差异 | 借贷平衡 + AR/AP/预收预付/资金/成本对账全部检查；有差异拒绝 |
| 越权制证/反结账 | Service 层 `RECEIVABLE_PAYABLE/EXECUTE`、`FUND/EXECUTE|VOID` |
| SQL 注入 | 全部参数化；无动态表名拼接 |
| 真实数据 | TEST_CHART/TEST_POLICY；真实期初/税率/准则 BLOCKED；只在临时库测试 |

## 3. 未覆盖

- 凭证独立审核/反审核内控；
- 法定报表/税务/现金流量表；
- 多币种/合并报表；
- 真实历史数据迁移；
- 0 findings 不等于绝对安全。
