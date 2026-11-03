# 独立审计证据索引

日期：2026-11-03
环境：Windows 11，Java 21，最终候选 `909a2dc`，A1/A3/A4/A5 均为 `%TEMP%` 隔离副本。

## 1. 本轮执行的命令/结果

| 证据 | 路径/结果 | 类型 |
| --- | --- | --- |
| A0 Git/候选基线 | 本文件与 `AUDIT_A0_BASELINE.md` | 只读命令输出 |
| A1 财务测试 | `mvn -Dtest=MoneyTest,...TxnAuthorizationChainTest test`；105 tests，0 fail | 本轮自动化 |
| A1 独立账本 | `%TEMP%\Billing-A1-Audit\Billing\data\billing.db` | 本轮合成数据 |
| A1 余额对账 | 独立 Python 计算 = 持久化余额；`check --full` PASS | 本轮数据库核对 |
| A2 权限测试 | 46 tests，0 fail | 本轮自动化 |
| A2/A5 GUI | `evidence/r1-04...r1-12` | 本轮真实 GUI |
| A3 备份/恢复测试 | 34 tests，0 fail | 本轮自动化 |
| A3 CLI 恢复 | `A3_RESTORE_RUN.txt`；恢复后 txn=5、余额一致、check PASS | 本轮 CLI |
| A4 候选哈希 | JAR/EXE/CFG 见 `AUDIT_A4`；186 SHA 全 OK | 本轮命令行 |
| A4 启动 | `evidence/A4_isolated_startup.png` | 本轮真实 GUI |
| A4 JAR 差异 | `A4_JAR_DIFF.json`：0 binary/content diff，13 CRLF | 本轮比较 |
| A5 授权 GUI | `r1-04` 列表、`r1-05` 搜索、`r1-06` 报表、`r1-07` 打印 | 本轮真实 GUI |
| A5 撤销 GUI | `r1-08` 确认、`r1-09` 已撤销、`r1-10/11/12` B 重登 | 本轮真实 GUI |
| A5 导出 | `%TEMP%\Billing-A5-Audit\Billing\export` CSV/XLSX | 本轮文件核验 |
| A6 全量回归 | `970/0/0/2`，108 XML | 本轮 Maven |
| A6 克隆 | `b219c6c` 970/0/0/2 | 本轮 Maven |

## 2. 关键输出摘录

```
A1: EXPECTED {1:0,2:495000,3:90001,4:80866,5:91112}
    PERSISTED same; MATCH True
A5: DETAIL_OPEN=True; REPORT 206.77 -> 138.88
A6: Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
A4: 567 entries; 0 binary_diff; 0 content_diff; 13 newline_only
```

## 3. 未执行/未验证

| 项目 | 原因 |
| --- | --- |
| A4 全新账本完整 15 步 | 本轮只做独立启动；未重新设置 PIN/记账/重启全链 |
| A5 新增/编辑/转账/作废 GUI | 本轮未点击；由自动化测试覆盖 |
| A3 异常备份/恢复中断 | 本轮未重注入；R3 历史证据不重复计为本轮 PASS |
| A5 实际打印 PDF | 只验证打印预览；G12/R9 PDF 非本轮 |
| 干净 Windows VM | 环境不可用，BLOCKED |
| T12 符号链接 | Windows 权限，SKIPPED |

## 4. 时间与隔离

- 本轮所有临时数据库、候选副本、截图均在 `%TEMP%` 下；未修改真实账本、正式 dist、候选原目录。
- 正式 dist 当前仍为 Phase 4：JAR `a10e6148…c8f3b`。
- 当前文档 HEAD `b219c6c`；代码提交 `909a2dc`。
