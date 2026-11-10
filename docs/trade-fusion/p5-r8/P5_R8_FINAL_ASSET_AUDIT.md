# P5-R8 最终资产复核

2026-11-11，代码 HEAD `b362fd6`（R8 最后一次代码提交），使用与 R4 同一批基线
（[final-asset-audit.json](../p5-modernization/p5-0-r4-closure-r1/evidence/final-asset-audit.json)）。
复核工具：`tools/trade/R8AssetAudit.mjs`（只读 SHA-256 与文件数，不打开账本、不启动发行物）。

| 对象 | 结果 |
|---|---|
| 正式资产（release-personal/Billing.exe、app/billing.jar 等 6 项） | **6/6 SHA-256 相同** |
| 旧系统原件（小管家商贸通目录，DATA\、XgjSmt.exe 等 112 项） | **112/112 SHA-256 相同** |
| 根 logs | **31/31 文件数一致**（历史无逐文件哈希基线，不宣称内容哈希比较） |

本轮 R8 全程未修改正式模块源码（仅保留 R6/R7 遗留测试修改）、未触碰
`%LOCALAPPDATA%\Billing`、`data/billing.db`、`dist/Billing`、`release-personal/Billing`、
112 个旧系统原始资产与根 logs。逐项哈希记录见
[evidence/final-asset-audit.json](evidence/final-asset-audit.json)（异常时才记录明细行，本轮无异常行）。

工具说明：旧系统原件路径以桌面「小管家商贸通」目录为根（`C:\Users\L.L\Desktop\小管家商贸通`），
与 R4 审计时的解析一致。
