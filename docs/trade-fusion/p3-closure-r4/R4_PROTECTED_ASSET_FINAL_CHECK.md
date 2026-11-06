# R4_PROTECTED_ASSET_FINAL_CHECK

- 基线：`R4_BASELINE_ASSET_HASHES.csv`，295 项
- 结束复核：**295/295 SHA-256 一致，0 变化**
- 结论：**保护资产 PASS**

## 1. 范围

| 类别 | 数量 | 结果 |
|---|---:|---|
| 正式账本/发行物 | 6 | 6/6 一致 |
| 根日志 | 31 | 31/31 一致 |
| 旧原件（MDB/MJP/APT/Excel/程序/媒体） | 112 | 112/112 一致 |
| R3 交付/证据 | 146 | 146/146 一致 |
| 合计 | 295 | 295/295 一致 |

## 2. 关键哈希

| 资产 | SHA-256 |
|---|---|
| `data/billing.db` | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` |
| `dist/Billing/data/billing.db` | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` |
| `release-personal/Billing/app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` |
| `release-personal/Billing/Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |

## 3. 未执行

- 未写生产库
- 未改旧 MDB/MJP/附件
- 未替换发行文件
- 未 push
- 未删除未跟踪目录

## 4. 结论

```text
295 项基线资产：0 变化
正式发行：未改
旧原件：未改
生产库：未改
```

本检查只证明受保护文件未被本轮改动，不证明其内容在业务上正确。
