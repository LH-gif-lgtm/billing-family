# P3C-P0 项目接管与基线复核

- 执行日期：2026-11-06
- 分支：`feature/trade-fusion`
- 实际 HEAD：`e7cc7ce4e9af97140b8db6c07b3fc65767cb33c2`
- 工作区：已跟踪文件无改动；仅 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/` 三个既有未跟踪目录。
- 运行进程：本轮检查未发现 Billing/Java 进程（`tasklist` 过滤为空）。

## 1. Git 基线

```text
e7cc7ce docs(p3): record post-commit P3-FINAL scan
4429285 feat(p3): add voucher lifecycle, manual vouchers and cost corrections
6e9f1ec docs(p3): record post-commit ledger security scan
c915370 feat(p3): add vouchers, ledger, close and test-policy reports
f15da44 feat(p3): add moving-average and FIFO cost engine
0b0fa46 feat(p3): complete P3-A policy review and operation events
4ec810b docs(trade): refresh implemented stock document status
3031d78 docs(trade): record P2-R-FINAL closure and post-commit scan
5302fd9 feat(trade): add F3 per-line accounting events
4b0e737 feat(trade): complete F2 AR/AP and fund closure
```

- `4429285` 与 `e7cc7ce` 均存在；
- 无未提交源码、无暂存改动；
- 未执行 reset/rebase/clean/push。

## 2. Schema

迁移文件 V1～V12 全部存在，顺序连续：

| 版本 | 文件 | SHA-256 |
|---|---|---|
| 1 | V1__init.sql | `531e490a…66c9e` |
| 2 | V2__family_security.sql | `b071dfe6…2ad227` |
| 3 | V3__trade_foundation.sql | `6d566ba3…b1f04ba` |
| 4 | V4__trade_documents.sql | `6774f79d…9ee4c0d` |
| 5 | V5__p2r_payables_refunds.sql | `2c19aacb…86960e` |
| 6 | V6__orders_stocktake_events.sql | `45bb40a2…db305f0` |
| 7 | V7__f2_offsets_transfers_reversals.sql | `ba986905…1cb0e91` |
| 8 | V8__p3_operation_events.sql | `bd11ca06…37e3bf0` |
| 9 | V9__p3_cost_engine.sql | `3899e75e…08f0096` |
| 10 | V10__p3_vouchers_ledger.sql | `ea57b9ac…4553879` |
| 11 | V11__p3_voucher_lifecycle.sql | `691a44e0…575ff21` |
| 12 | V12__p3_cost_correction_basis.sql | `d8a9f625…cb78f14` |

- `Migrator` 钉住 12 个脚本指纹；
- 每个版本独立事务；失败整版回滚；
- V7/V11 重建表时在事务外关闭外键、脚本后 `foreign_key_check`，失败回滚并恢复外键；
- V11 保留旧凭证状态，不写审核人/时间/历史（有迁移测试）。

## 3. 数据库保护资产

| 文件 | 大小 | SHA-256 | 状态 |
|---|---:|---|---|
| `data/billing.db` | 458752 | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` | 与基线一致 |
| `dist/Billing/data/billing.db` | 471040 | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` | 与基线一致 |
| `dist/Billing/app/billing.jar` | 3876168 | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 与基线一致 |
| `release-personal/Billing/app/billing.jar` | 4115365 | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` | 与基线一致 |
| `dist/Billing/Billing.exe` | 472064 | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 与基线一致 |
| `release-personal/Billing/Billing.exe` | 472064 | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 与基线一致 |

只读打开（`mode=ro&immutable=1`）确认：

- 根账本 schema v2 / 20 表 / 145 笔账单；
- dist 账本 schema v2 / 20 表 / 146 笔账单；
- 未执行迁移/写入；文件哈希未变。

## 4. 日志与旧原件

- 根 `logs/`：31 个文件；
- `application.log`：`e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e`；
- `error.log`：`c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66`；
- 与 P1-V3 事件记录一致，本轮未写入。
- 旧系统 112 个原件：`manifest=112 ok=112 bad=0 miss=0`；
- 原件目录未写、未修复、未压缩。

## 5. 测试基线

Surefire XML 实际聚合：

```text
tests=1125 failures=0 errors=0 skipped=2
```

两项跳过：

- `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected`
- `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected`

原因：Windows 当前权限无法创建符号链接（`客户端没有所需的特权`），不是断言通过。

## 6. P0 结论

**PASS（基线）**：Git、Schema、保护资产、旧原件、日志和测试结果可复现；未发现本轮操作导致的资产变化。后续 P1/P2 可以继续。
