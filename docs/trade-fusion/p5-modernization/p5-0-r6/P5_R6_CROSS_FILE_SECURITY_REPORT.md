# R6-01：跨文件安全复核

**结论：PARTIAL。** 有可复核的编译器调用图和夹具数据流证据，不能据此证明全程序权限或污点覆盖。

- Mimosa 插件 1.0.3，deep 工件 producer 0.1.0。输入是基线 `adb7367e158904d101371d25b6104ebd149bc0c8` 的跟踪代码、工具与原型快照，不含真实账本或发行目录。任务 `scan-job-mwamg106-daa5dfebc72b717c`，扫描 `scan-2026-11-10T11-43-59.321Z-a0debef05ba4`，封印 `sha256:7e3dc5b49e7d0b0fada4d0601c2259b620dd7ea84250acbad5af144bbe90fb57`。
- [原始工件](evidence/mimosa/)：630/630 解析，0 读取/解析失败，无截断，0 findings；`partial/inconclusive`，入口、主体、授权面均为 0，`callEdges=0`。不是完整安全认证。
- [独立 Javac 归因](evidence/callgraph/javac-audit.txt)：418 个生产 Java 源文件、4,759 个方法、48,735 个已归因调用点。16,631 个项目内调用点（10,720 跨文件）；去重后 12,911 条内部边，其中 **8,655 条跨文件边**。602 个候选输入点、705 个候选汇点；这些是候选，不等于漏洞或覆盖率。逐点证据见 [TSV](evidence/callgraph/internal-call-sites.tsv)。
- [合成夹具](evidence/callgraph/fixture-calibration.txt)：跨文件 SQL（含参数、局部赋值和 helper 返回）、缺会话、缺仓授权、缺 COST 四类分别检出；绑定参数和正当授权两例无误报。只对该夹具声明直线数据流证明；运行不会往工作树写危险源。
- 实际调用链抽查：控制器与库存流水、详情投影、导出、成本、资金、退货和质量，15 个指定探针均有轨迹。初跑摘要的两个泛型方法显示 NOT_RESOLVED，原因是探针未匹配签名中的 `<T>`；完整 TSV 原本已有两条边。修正选择器后独立复跑确认 `TradeReadAccess.java:31 → requireBound`、`TradeInventoryAccessService.java:85 → requireUnchangedSession`。见[安全回归](P5_R6_SECURITY_REGRESSION_REPORT.md)。
- 零未解析的已枚举调用点不代表完整分派、异常控制流或状态跟踪。缺口包括反射/FXML 入口、框架回调、接口覆盖、别名、跨请求状态和并发。当前未发现新正式产品漏洞，不等于没有。严格门禁仍要求独立证明关键真实路径。

复跑：在不含真实数据的镜像中编译项目，以生产 Maven 类路径和 `src/main/java` 运行 `tools/trade/R6CallGraph.java`；该工具仅在系统临时目录输出。
