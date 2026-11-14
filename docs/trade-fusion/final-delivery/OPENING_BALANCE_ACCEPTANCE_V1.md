# 期初建账全链路验收矩阵 V1（ISOLATED_VERIFIED）

- 日期：2026-11-14；分支：`feature/trade-fusion-p4-r1-closure`
- 结论：期初建账 → 财务凭证 → 总账 → 各业务子账 → 冲销 → 重新初始化 →
  JavaFX 正式操作 → 全链路断言，全部在隔离合成 SQLite 账套上真实执行并通过。
- 边界：不接真实账本；不接未批准敏感 Service；不改 Schema V17；
  Gate 0 维持 BLOCKED。本矩阵不等于正式数据验收。

## 1. 期初建账写入（R12-07m）

| 验收点 | 证据 | 状态 |
|---|---|---|
| OPENING_BALANCE 单据 APPROVED→POSTED、当日唯一 | `TradeOpeningBalanceServiceTest` duplicate/exists 断言 | PASS |
| 库存流水 + 成本池/层/分录（期初价值） | initializeWritesInventoryCostPartyAndFund | PASS |
| 应收/应付子账（OPEN、到期日、余额） | 同上 | PASS |
| 期初资金转入（权益账户→各账户净额） | 同上（cash 净额 20_000） | PASS |
| 幂等键重放返回同一结果 | duplicateInitializationIsRejectedAndReplayIsStable | PASS |
| 失败随事务回滚（无单据/无库存） | failedInitializationRollsBack | PASS |
| 权限拒绝/重复行/缺权益账户负例 | validationNegativeCases | PASS |

## 2. 期初总账凭证映射（R12-07n）

| 验收点 | 证据 | 状态 |
|---|---|---|
| 凭证编号唯一、借贷完整、每张已过账 | openingGlVouchersBalancedTraceableAndIdempotent | PASS |
| 库存 Dr1201(仓维度)/Cr3001 | 同上（1201 余额 100_000） | PASS |
| 应收 Dr1101(往来维度)/Cr3001 | 同上（1101=50_000） | PASS |
| 应付 Dr3001/Cr2001(往来维度) | 同上（2001=-30_000） | PASS |
| 资金 Dr1001/1002(资金维度)/Cr3001 | 同上（1001=20_000） | PASS |
| 期初权益净贷方=库存+应收+资金-应付 | 同上（3001=-140_000） | PASS |
| 试算平衡（借=贷=200_000） | 同上 | PASS |
| 来源可追溯：source_type/source_id + business_event_id | 同上（findVoucherId 断言） | PASS |
| 幂等重放不产生第二张凭证 | 同上（3001 余额不变） | PASS |
| 期初后业务闭环总账衔接（采购/销售/收款自动制证，1201=加权平均成本池） | businessLoopAfterOpening | PASS |

## 3. 冲销与重新初始化（R12-07o）

| 验收点 | 证据 | 状态 |
|---|---|---|
| 单据全部 VOIDED + 历史 OPENING_REVERSE | reverseRestoresBlankLedgerAndAllowsReinitialize | PASS |
| 冲销凭证借贷互换、原凭证 REVERSED | 同上 | PASS |
| 库存/成本池/层/分录还原为 0 | 同上（stock 0、pool 0） | PASS |
| 应收/应付子账 VOID（已被收/付则拒绝） | 同上 + voidGuard | PASS |
| 资金补偿转账 + 原转账 VOID，净额归零 | 同上（fund net 0） | PASS |
| 总账全部归零、试算平衡 | 同上 | PASS |
| 冲销后同一日期可重新建账（新单据新凭证） | 同上 | PASS |
| 重复冲销拒绝 | reverseGuardsRejectDuplicateAndDownstream | PASS |
| 下游保护：期初后业务单据拒绝冲销 | 同上 | PASS |
| 冲销幂等重放稳定（同键同结果，无第二张冲销凭证） | reverseReplayIsStable | PASS |

## 4. JavaFX 正式操作（R12-07p）

| 验收点 | 证据 | 状态 |
|---|---|---|
| 工作台「期初建账」Tab 正式入口 | trade_workbench.fxml / openingView | PASS |
| 期初建账对话框：库存/应收/应付/资金行编辑、权益账户、备注 | TradeActionDialogs.openingBalance | PASS |
| 期初冲销对话框：原因必填、风险说明 | TradeActionDialogs.reverseOpening | PASS |
| 真实窗口 GUI 闭环：登录→绑定→建账→断言→冲销→归零→重新建账 | `TradeGuiE2ETest#openingBalanceLoopThroughRealWindows` 1/0/0 | PASS |
| 截图证据（登录/期初页/建账后/冲销后） | `evidence/v1-opening-gui/screenshots/opening/01–04.png` | PASS |

## 5. 全量回归

| 命令 | 结果 |
|---|---|
| `mvn -o test`（正式全量） | 1306 / 0 fail / 0 error / 21 skip / BUILD SUCCESS（5:34） |

说明：首轮回归出现 11 个失败（NoClassDefFoundError、报表页异步超时），
根因是回归运行期间并发执行 `mvn compile` 污染 `target/classes`；
隔离重跑后 0 失败。日志：`evidence/v1-opening-gui/logs/`。

## 6. 剩余边界与待办

- 正式数据接入、MSI/ZIP 发行验证仍属 Gate 0 后审批事项（BLOCKED 维持）。
- 期初建账/冲销尚未进入发行说明与安装包验收清单（ZIP 候选时补）。
- D-08～D-11 正式会计口径校验与统一报表继续按既定任务推进。
