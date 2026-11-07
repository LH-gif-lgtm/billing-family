# R5_PROTECTED_ASSET_FINAL_CHECK

- 基线：`R5_PROTECTED_ASSET_BASELINE.csv`，364 项
- 结束复核：**364/364 SHA-256 一致，0 变化**
- 结论：**保护资产 PASS**

## 范围

| 类别 | 数量 | 结果 |
|---|---:|---|
| 正式账本/发行物 | 6 | 6/6 |
| 根日志 | 31 | 31/31 |
| 旧原件（MDB/MJP/APT/Excel/程序/媒体） | 112 | 112/112 |
| R3 交付/证据 | 146 | 146/146 |
| R4 交付/证据 | 69 | 69/69 |
| 合计 | 364 | 364/364 |

## 关键哈希

| 资产 | SHA-256 |
|---|---|
| `data/billing.db` | `c00d9065…d5ae` |
| `dist/Billing/data/billing.db` | `dffde84c…be3` |
| `dist/Billing/app/billing.jar` | `a10e6148…f3b` |
| `release-personal/Billing/app/billing.jar` | `124fb674…c8c` |
| `dist/Billing/Billing.exe` | `91278cf4…053` |
| `release-personal/Billing/Billing.exe` | `0bb30c47…f91` |

## 未执行

- 未写生产库
- 未改旧 MDB/MJP/附件
- 未替换发行文件
- 未 push
- 未删除未跟踪目录

## 结论

```text
364 项基线资产：0 变化
正式发行：未改
旧原件：未改
生产库：未改
```

只证明未被本轮改动，不证明内容业务正确。
