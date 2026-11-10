# 保护资产复核

2026-11-10，使用 R4 同一批基线：[保护资产清单](../../p4-r5-closure-r1/evidence/r3-final-after/protected-assets.csv)、[旧原件清单](../../p4-r5-closure-r1/evidence/r3-final-after/legacy-hash-check.csv)。对清单路径实际读取 SHA-256，没有连接这些账本。

| 对象 | 核对结果 |
|---|---|
| 两份正式程序与 JAR、发行包账本及根 data 账本 | 6/6 路径存在且 SHA-256 相同 |
| 旧系统原件 | 112/112 路径存在且 SHA-256 相同 |
| 根 logs | 31/31 文件数与基线相符；历史没有逐文件 SHA 基线，不宣称内容哈希已比较 |

没有启动正式发行物，测试均使用临时程序目录与测试账本。保留 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`、原 P5 草案和 R4 未跟踪截图。新增证据写入本轮目录；一次误截了其它窗口，该本轮无效图片已删除，未当作证据。


## R2 最终资产复核（代码 HEAD `c551314`）

2026-11-10 重新读取同一批路径：

```text
正式资产：6/6 SHA-256 相同
旧系统原件：112/112 相同
根 logs：31/31 文件数一致
```

逐项哈希与旧原件明细见 `evidence/final-asset-audit.json`。未打开正式账本、未启动发行物、未修改正式目录。
