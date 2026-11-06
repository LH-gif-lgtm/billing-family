# 01 — P3-CLOSURE-R2 基线复核

- 执行日期：2026-11-06
- 任务：历史账务全量重建、业务证据核验与数据迁移准入审计
- 执行性质：只读审计；本轮未修改业务代码、Schema、真实账本或旧原件
- 实际 Git 分支：`feature/trade-fusion`
- 实际 HEAD：`a407459a948016f05804eb8f0a6f08573f902bd7`

## 1. Git 与工作树

`git status --porcelain` 仅显示以下未跟踪目录：

```text
?? billing-acceptance/
?? docs/merge-analysis/
?? docs/project-cleanup/
?? docs/trade-fusion/p3-closure-r2/
```

已跟踪文件无修改、无暂存、无删除。R2 产物全部位于 `docs/trade-fusion/p3-closure-r2/`，尚未提交。

最近提交：

```text
a407459 docs(p3): record final P3-CLOSURE security scan
a5f8450 docs(p3): add P3-CLOSURE audit, policy and golden samples
e7cc7ce docs(p3): record post-commit P3-FINAL scan
4429285 feat(p3): add voucher lifecycle, manual vouchers and cost corrections
6e9f1ec docs(p3): record post-commit ledger security scan
```

## 2. 真实账本与受保护资产（只读 SHA-256 复核）

| 对象 | SHA-256 | 结论 |
|---|---|---|
| `data/billing.db` | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` | 与 P3-CLOSURE 基线一致，未改动 |
| `dist/Billing/data/billing.db` | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` | 未改动 |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 未改动 |
| `release-personal/Billing/app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` | 未改动 |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 未改动 |
| `release-personal/Billing/Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 未改动 |

根 `logs/` 仍为 31 个文件；`application.log` = `e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e`，`error.log` = `c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66`。

## 3. 旧原件复核

- `C:\Users\L.L\Desktop\小管家商贸通` 原始 MDB/MJP/APT/Excel 等资产：112/112 SHA-256 与历史清单一致，0 个错误、0 个缺失。
- 本轮所有 Access 读取均在独立临时只读副本上完成；未对原件执行 Compact/Repair/Save，未运行旧程序连接原件。
- 临时副本在提取结束后删除；数据库密码只在进程内存中使用，未写入日志、报告、CSV 或 Git。

## 4. 数据库与 Schema 基线

- Billing 正式 Schema：V12，82 张表；迁移 V1–V12 的 SHA-256 仍由 `Migrator` 固定校验。
- 旧主营账套：`DATA\25\25.mdb`，94 表 / 1,088 字段 / 495 索引 / 12,060 行，SHA-256 `8f13110db8975f77ab55f4a7b321a181e16bd4fdd1bc0c998ea4885e23a0a8a4`。
- 旧归档账套：`DATA\23\23.mdb`，94 表 / 1,088 字段 / 495 索引 / 11,924 行，SHA-256 `7e7ccb17fc30fd312bf1fadf6173740ff57b9c738e18d46e49fc33a5a9340bdd`。
- 旧账套管理：`DATA\AccSet.mdb`，2 表 / 14 字段 / 3 行。
- 演示库：`DATA\XGJMini\XGJMini.mdb`，96 表 / 1,104 字段 / 4,826 行。
- 模板/示例：`DefaultData\Sample.mdb`、`DefaultData\XGJMini.mdb`。

## 5. 本轮基线结论

```text
G0 基线复核：PASS
代码/Schema 改动：无
真实账本改动：无
旧原件改动：无
未跟踪目录外新增文件：无
R2 结论状态：BLOCKED（历史期初、AR/AP、政策与法定报表证据不足）
```

上述 PASS 仅表示“审计起点与受保护资产一致”，不表示历史账务已全部重建，也不表示会计/税务合规。
