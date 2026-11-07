# P4_R1_R2_ASSET_AUDIT

## 1. 产品内关键资产

SHA-256（本轮结束实测）：

```text
release-personal/Billing/Billing.exe
0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91

release-personal/Billing/app/billing.jar
124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c

dist/Billing/Billing.exe
91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053

dist/Billing/app/billing.jar
a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b

dist/Billing/data/billing.db
dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3

data/billing.db
c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae
```

结论：6/6 与历史基线一致。

## 2. 根日志

- `logs/` 文件数：31。
- `logs/application.log`：
  `e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e`
- `logs/error.log`：
  `c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66`

本轮未新增/修改根日志；测试日志写入 `target/test-logs`。

## 3. 旧系统原始资产

按 `legacy-re/evidence/asset-inventory.csv` 逐项校验：

```text
manifest=112 ok=112 bad=0 miss=0
```

未运行旧程序，未写旧库，未修改 Access 原件。

## 4. 未触碰目录

- `billing-acceptance/`
- `docs/merge-analysis/`
- `docs/project-cleanup/`
- `dist/Billing.pre-final-20261101/`
- `release-personal/`
- 真实 `%LOCALAPPDATA%\Billing`
- 根 `backup/`、`config/`

## 5. Git 边界

- 未 `git push`。
- 未 `git reset --hard`。
- 未 `git clean`。
- 未覆盖用户未跟踪目录。
- 只在本地分支提交本轮源码、测试、文档、截图。

## 6. 结论

```text
6 个正式账本/发行物：PASS（未变）
根日志：PASS（未变）
旧原件 112/112：PASS
用户未跟踪目录：PASS（未触碰）
Git 边界：PASS（未 push/reset/clean）
```
