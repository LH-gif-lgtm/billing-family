# P4_PROTECTED_ASSET_REPORT

- 结论：**6 个正式账本/发行物 SHA-256 全部未变**
- 旧 MDB/MJP/附件：本轮未写
- 未执行生产迁移、未替换发行物

| 资产 | SHA-256 | 状态 |
|---|---|---|
| `data/billing.db` | `c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae` | 未变 |
| `dist/Billing/data/billing.db` | `dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3` | 未变 |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` | 未变 |
| `release-personal/Billing/app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` | 未变 |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` | 未变 |
| `release-personal/Billing/Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` | 未变 |

## 未执行

- 未连接真实 `%LOCALAPPDATA%\Billing`
- 未修改 `data/billing.db`
- 未修改旧原件
- 未 push

```text
P4 代码变更不影响受保护资产
```
