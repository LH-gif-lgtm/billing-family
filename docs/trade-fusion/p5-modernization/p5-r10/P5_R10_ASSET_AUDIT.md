# P5-R10 保护资产复核

2026-11-11，HEAD `6debea5`，使用与 R4/R8 同一基线（`p5-0-r4-closure-r1/evidence/final-asset-audit.json`）与只读工具 `tools/trade/R8AssetAudit.mjs`。

| 对象 | 结果 |
|---|---|
| 正式资产（6 项） | **6/6 SHA-256 相同** |
| 旧系统原件（小管家商贸通 112 项） | **112/112 SHA-256 相同** |
| 根 logs | **31/31 文件数一致**（无逐文件哈希基线，不宣称内容哈希比较） |

本轮未修改 `release-personal/Billing`、`dist/Billing`、`data/billing.db`、`%LOCALAPPDATA%\Billing`、112 个旧系统原件或根日志；未打开正式账本；测试全部使用临时目录与内存合成数据。

逐项记录：`evidence/final-asset-audit.json`（仅异常时含明细行，本轮无异常）。
