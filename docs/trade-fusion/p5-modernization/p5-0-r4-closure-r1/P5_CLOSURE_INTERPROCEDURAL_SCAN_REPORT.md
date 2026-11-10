# Mimosa 跨文件扫描及补充核对

从本机已安装 ZCode Mimosa 插件 1.0.3 启动独立 MCP 通道，manifest 生产者 `mimosa 0.1.0`，native，deep。通过 `focusFiles` 指向本轮生产 Java 改动；输入隔离副本 675 个文件，不包含任何真实账本、发行物、用户未跟踪目录或日志。首次后台作业因拥有进程退出而中断；保持 MCP 连接进行恢复并轮询，第二次尝试实际完成。

| 字段 | 实际值 |
|---|---|
| 作业 | `scan-job-mw9wjcfq-074d91e77fdd4e96`，attempt 1 |
| 扫描 | `scan-2026-11-09T23-38-37.542Z-176cb5de6031`（UTC+8 2026-11-10 07:38） |
| 输入 | 产品整改 `593e7662e0a02fcd3b971d5ac17db9278ede3ff9`，最终代码和测试 HEAD `0d5e4b545beee70bbd424f81302be22cdcdec708`；`src`、`pom.xml`、`tools` 的 675 个文件与扫描副本逐文件 SHA-256 相同 |
| 解析 | 615/615，0 读取失败、0 解析失败，无截断；其余输入未入选，不计作已解析 |
| Findings | 0；本次离线公告摘要扫描 13 包，命中 0，不是联网公告查询 |
| 威胁模型、发现 | partial，未观察到可计数入口/主体/授权面 |
| 路径 | not_applicable，functions=0、callEdges=0、traces=0；未解析边没有逐项统计 |
| 封印 | `sha256:0ff572c7d140836db7f5cdb0441c3ffbf0d713c7c0eff0b8bdf4c5ccdff165a8`；清单、覆盖、发现的 3 个逐文件哈希均复核一致 |
| 最终覆盖 | **PARTIAL / INCONCLUSIVE** |

工具报告动态派发或规模边界导致跨文件可达性可能不完整。已检查 MCP 接口，支持深度、焦点文件和行范围，但未提供可打开独立 Java 调用图/污点引擎的公开参数。没有把完整解析当成安全覆盖。Git Hook `scanner_enobufs` 状态未由独立 MCP 证明恢复。

使用 JDK `javap -c -p` 独立核对编译后的若干实际调用边：Workbench → WorkbenchReadService.postedVouchers；OrderService → OrderRepository.findVisible/searchVisible → JDBC prepareStatement；TradeReadAccess → TradeAuthorizationService.requireBound → SecuritySession.requireCurrent / TradeOperatorRepository.findByIdentityId。源码按入口复核见[授权报告](P5_CLOSURE_LEGACY_READ_AUTH_REPORT.md)。字节码核查不是全应用调用图，不解析所有回调、反射、跨线程调用或污点；不能替代 Mimosa 的缺口。

[最终清单](evidence/mimosa/head-0d5e4b5/scan-manifest.json) · [覆盖](evidence/mimosa/head-0d5e4b5/coverage.json) · [发现](evidence/mimosa/head-0d5e4b5/findings.json) · [封印](evidence/mimosa/head-0d5e4b5/seal.json) · [扫描原报](evidence/mimosa/head-0d5e4b5/report.md)。前两次扫描原件保留于本地证据目录。


## R2 最终 HEAD 复核

在 `d8f9995` 源码快照上再次执行 Mimosa deep（`focusFiles` 指向读取授权与工作台路径）：

```text
scanId：scan-2026-11-10T01-08-42.576Z-2a9fdeac319e
seal：sha256:16c6e2e535854db82d2c49822a4d0967beba16073f065bab1704fbeef9191365
selectedFiles：644；parsedFiles：644；readFailures：0；parseFailures：0
completeness：partial；runStatus：inconclusive
pathAnalysis：not_applicable；functions=0；callEdges=0；traces=0
findings：0；依赖受影响包：0
```

结论不变：**PARTIAL / INCONCLUSIVE**。文件全部解析不等于跨文件调用路径覆盖；扫描器仍报告动态派发/规模边界。没有把 `javap` 人工抽样或 0 findings 包装成 Mimosa 完整通过。原始 coverage/findings/manifest/seal 已保存到 `evidence/mimosa/head-d8f9995-r2/`。
