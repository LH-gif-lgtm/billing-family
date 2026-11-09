# 保护资产复核

按 P4-R5 的 `protected-assets.csv` 和 `legacy-hash-check.csv` 逐项计算 SHA-256。旧原件根目录使用任务书指定旧系统目录。对账方式为文件哈希读取，未连接真实账本。

| 文件 | 基线 SHA-256 | 当前 |
|---|---|---|
| release-personal/Billing/Billing.exe | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 相同 |
| release-personal/Billing/app/billing.jar | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` | 相同 |
| dist/Billing/Billing.exe | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 相同 |
| dist/Billing/app/billing.jar | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 相同 |
| dist/Billing/data/billing.db | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` | 相同 |
| data/billing.db | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` | 相同 |

正式资产 6/6，旧原件 112/112，根 logs 文件数 31/31（R3 未保存逐项日志哈希）。历史截图目录与三个用户未跟踪目录保留。R4 截图输出在新目录。
