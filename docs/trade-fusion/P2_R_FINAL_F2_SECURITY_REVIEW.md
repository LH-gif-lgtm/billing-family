# P2-R-FINAL F2 SECURITY REVIEW — 往来与资金闭环

- 日期：2026-11-05
- 扫描工具：Mimosa（depth=deep）
- 扫描范围：F2 变更的 Java 服务/Repository、V7 迁移、F2 测试
- 结论：**本次扫描 0 findings、0 受影响依赖包**；该结论仅代表本次静态扫描范围，不等于项目绝对安全。

## 1. 扫描凭据

```text
首次深度扫描
scanId       scan-2026-11-05T08-28-48.804Z-4b3a34117ac9
seal         sha256:6a135736ad59aa52eabdc35422fae8630995a57535b2e8d3e35e1e83c15c14b5
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0

提交后复核（完整同步扫描）
scanId       scan-2026-11-05T08-32-26.807Z-dc112060c446
seal         sha256:19832416b131d5530a2797f3d0ca61e44f1a0e1c2f4355d49416f1196e5a006d
findingCount 0
matchedAdvisories 0
```

提交钩子在 2026-11-05 的提交前检查中返回 `scanner_enobufs`，未取得完整结论；因此没有把该钩子
结果当作通过。提交后重新执行完整深度扫描，以上第二条凭据是本次结论依据。两次 0 findings
仍只代表扫描范围，不构成“项目绝对安全”的证明。

重点文件：

- `src/main/java/com/billing/db/Migrator.java`
- `src/main/java/com/billing/app/TradeServices.java`
- `src/main/java/com/billing/trade/service/TradeDocumentService.java`
- `src/main/java/com/billing/trade/service/TradeReversalService.java`
- `src/main/java/com/billing/trade/service/TradeOffsetService.java`
- `src/main/java/com/billing/trade/service/TradeFundTransferService.java`
- `src/main/java/com/billing/trade/repository/{TradeSettlementRepository,TradePayableRepository,TradeRefundRepository,TradeReversalRepository,TradeOffsetRepository,TradeFundTransferRepository}.java`
- `src/main/resources/db/migration/V7__f2_offsets_transfers_reversals.sql`
- `src/test/java/com/billing/trade/{TradeF2Test,TradeF2MigrationTest}.java`

## 2. 本轮安全相关变更

| 变更 | 风险点 | 处理 |
| --- | --- | --- |
| V7 重建 AR/AP 表 | 迁移期间关闭外键可能留下悬空引用 | 事务外关闭、事务内执行、执行后 `PRAGMA foreign_key_check`；有悬空即整版回滚；`finally` 恢复外键 |
| V7 迁移脚本 | 脚本被替换可执行任意 DDL/DML | 沿用脚本 SHA-256 钉住 + 首关键字白名单；本轮同步更新钉住值 |
| 删除/重命名表 | 真实数据不可恢复 | 仅迁移临时/测试库验证；真实账本未打开；迁移前自动备份逻辑不变 |
| 冲正金额 | 超额/重复冲正导致资金虚增 | 原单状态检查、source 唯一约束、分配 `reversed_minor <= amount`、同一事务回滚 |
| 抵销 | 跨主体或超额抵销 | Service 层同 party、双侧余额、期间、唯一 AR/AP 校验 |
| 内部转账 | 同账户转账/金额不守恒 | 账户不同、正金额、期间校验、OUT/IN 等额、transfer+direction 唯一 |
| SQL 拼接 | 动态 PRAGMA 语句可能被扫描器判为注入 | 改为两个固定字面量分支执行，用户输入不进入 SQL |

说明：实现过程中 Mimosa 写入钩子曾拦截 `Migrator.setForeignKeys` 的动态 SQL 写法；已改为
`PRAGMA foreign_keys = ON/OFF` 两条固定语句，并读回校验实际值。最终扫描为 0 findings。

## 3. 权限与审计

- 所有 F2 写操作在 Service 层调用 `TradeAuthorizationService`：
  - 抵销、冲正：`RECEIVABLE_PAYABLE / EXECUTE`
  - 内部转账：`FUND / EXECUTE`
- F2 测试覆盖无权限操作员被拒绝；
- 每次抵销/转账/冲正写 `biz_business_event` + 审计记录；
- 冲正原单、原资金流水、原核销分配均保留，不物理删除；
- 幂等键绑定操作与请求指纹，重复键不能跨请求复用。

## 4. 未覆盖

- 动态运行时漏洞、真实账本数据内容、旧 Access 原件安全属性；
- UI 层输入校验（F2 尚无商贸 UI）；
- 远程仓库/发行包签名；
- Mimosa 0 findings 不能替代人工业务对账与真实库迁移演练。
