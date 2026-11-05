# P2-R-FINAL F2 TEST REPORT — 往来与资金闭环

- 日期：2026-11-05
- 分支：`feature/trade-fusion`
- 起点：`1382cdb`（F1 检查点，schema v6 / 61 表）
- 交付：schema v7 / 66 表 + F2 服务/测试/文档
- 结论：**F2 代码门禁通过**；F3/P3/UI/旧系统迁移未开始，不能宣称 P2-R-FINAL 或整体完成。

## 1. 门禁结果

```text
mvn -B clean verify
Tests run: 1089, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

- 定向 F2/迁移/退货/架构：`32/32 PASS`
  - `TradeF2Test` 19
  - `TradeF2MigrationTest` 1
  - `TradePayableRefundTest` 4
  - `TradeSchemaV3Test` 8
- 真实启动：`AppLaunchTest` 2/2（启动、干净退出、单实例锁释放）。
- 无跳过 F2 断言；Surefire 的 2 个 skip 为项目既有跳过项，未改动。

## 2. F2 覆盖明细

| 工作包 | 场景 | 结果 |
| --- | --- | --- |
| A 预收 | 先收款 30，后销售 20 并分配；剩余 10 可继续分配 | PASS |
| A 预付 | 先付款 30，后采购 10 并分配；剩余 20 可继续分配 | PASS |
| B 供应商退款 | 已付款采购退货 5.00，多付 5.00 生成 IN/SUPPLIER 退款；执行后 POSTED | PASS |
| B 原额留痕 | 销售 100 退 50：gross=100、returned=50、original=50、balance=50 | PASS |
| B 原额留痕 | 采购 50 退 15：gross=50、returned=15、original=35 | PASS |
| B 迁移还原 | V6 已有退货（销售 1000 退 300、采购 2000 退 500）→ V7 gross/returned 正确、余额不变 | PASS |
| B 依赖 | 退款 PENDING 时撤销退货：退款 CANCELLED、应付原额/已付/退货轨迹恢复 | PASS |
| B 依赖 | 退款已 POSTED 时撤销退货：拒绝，退货与退款保持 POSTED | PASS |
| C 未分配 | 收款/付款冲正：原单 VOID、反向流水、原流水保留 | PASS |
| C 部分核销 | 收款 100 分配 40 → 冲正：AR 已收归 0、余额 100、状态 OPEN、分配 reversed=40 | PASS |
| C 全额核销 | 收款 100 全额分配、AR CLOSED → 冲正：AR OPEN、分配行仍在且 reversed=100 | PASS |
| C 付款核销 | 付款 100 分配 60 → 冲正：AP 已付归 0、余额恢复、分配 reversed=60 | PASS |
| C 幂等 | 同键重放同一 reversal；异键重复冲正拒绝；权限不足拒绝 | PASS |
| C 关账 | 原收款日期所在期间未开放 → 拒绝，原单仍 OPEN | PASS |
| C 故障恢复 | 两笔分配中第二笔被注入不一致：第一笔冲回与 AR 恢复整体回滚；修复后同键重试成功 | PASS |
| C 退款冲正 | 供应商退款 IN 5000 → 冲正 OUT 5000；退款恢复 PENDING；原退款流水保留；随后退货可撤销 | PASS |
| D 抵销 | 同主体 AR/AP 各 1000，抵销 500：双侧余额 500、offset=500、gross 不变、资金流水为 0 | PASS |
| D 负例 | 跨主体、超余额、零金额、异键重复抵销全部拒绝 | PASS |
| D 幂等/权限/关账 | 同键返回同一凭据；无权限拒绝；期间 CLOSED 拒绝 | PASS |
| E 转账 | 现金→银行 3000：OUT/IN 等额、同一 transfer、合计守恒 | PASS |
| E 负例 | 同账户、零金额、关账日期、无权限拒绝；同键只生成一笔 | PASS |

## 3. 迁移与事务验证

- `TradeSchemaV3Test`：V2/V3/V4 → V7 连续迁移、数据保留、重复打开 no-op；
- `TradeF2MigrationTest`：V6 已有 AR/AP 退货数据 → V7 重建后 gross/returned 还原；
- `Migrator` 对每个版本在事务外关闭外键、事务内执行、执行后
  `PRAGMA foreign_key_check`，有悬空引用整版回滚；
- 冲正失败注入测试证明：分配冲回、AR 恢复、reversal 凭据与资金流水在同一事务内，
  任一步失败全部回滚，不留下半截状态。

## 4. 保护资产复核（本轮完成后）

```text
data/billing.db                          c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae
dist/Billing/data/billing.db             dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3
dist/Billing/app/billing.jar             a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b
release-personal/Billing/app/billing.jar 124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c
release-personal/Billing/Billing.exe     0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91
dist/Billing/Billing.exe                 91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053
```

- 旧系统原件：`manifest=112 ok=112 bad=0 miss=0`；
- 根 `logs/`：仍为 31 文件；`application.log` / `error.log` 哈希与 P1-V3 事件记录一致，
  本轮未再写入；
- 未修改 `dist/`、`dist/Billing.pre-final-20261101/`、`release-personal/`、真实用户根、旧原件；
- 未 push 远程。

## 5. 本轮修复的测试基础设施问题

`AppLaunchTest.secondLaunchSucceedsAfterCleanExit` 曾失败：真实桌面鼠标恰好点在冒烟窗口的
“账单”导航上，无会话时打开模态错误框，JavaFX 在自动退出时于 `glass.dll` 原生崩溃。

- 根因不在业务事务，而是无人值守启动测试未隔离物理输入；
- 修复：仅当 `SmokeMode.enabled()` 时把场景根设为 `mouseTransparent`，正常启动不受影响；
- 修复后 `AppLaunchTest` 2/2，连续全量通过；
- 崩溃产生的 `hs_err_pid*.log` 已删除，未进入提交。

## 6. 明确未完成

- F3 多事件服务与业务过账事务一致性；
- P3 会计科目/凭证/总账/成本；
- F2 自动分配策略、部分退款金额冲正、UI；
- 旧系统迁移、报表、正式发行替换。

以上未完成项使 **P2-R-FINAL 不能宣布整体通过**；本报告只证明 F2 代码门禁通过。
