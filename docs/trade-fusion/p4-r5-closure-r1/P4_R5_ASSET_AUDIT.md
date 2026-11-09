# P4-R5 保护资产审计

## 1. 六个正式资产

| 文件 | SHA-256 |
|---|---|
| `release-personal/Billing/Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `release-personal/Billing/app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` |
| `dist/Billing/data/billing.db` | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` |
| `data/billing.db` | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` |

6/6 与起始基线一致；审计在代码/文档 HEAD `c69cabe` 生成，详见 `evidence/r3-final-after/protected-assets.csv`。

## 2. 旧系统原件

```text
manifest=112 ok=112 bad=0 miss=0
```

只读哈希，不打开、不修复、不迁移旧 MDB。

## 3. 根日志

`logs/` 31 个；未写入真实用户目录。测试日志写入 `target/test-logs`。

## 4. Git 边界

- 未 push 远程。
- 未 `reset --hard`。
- 未 `clean` 用户未跟踪目录。
- `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/` 未触碰。
- 只本地提交。

## 5. 结论

```text
6 个正式资产：PASS
根日志 31：PASS
旧原件 112/112：PASS
Git 边界：PASS
```
