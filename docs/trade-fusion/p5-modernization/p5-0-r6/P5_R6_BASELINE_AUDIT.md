# P5-0 R6：接管基线
- 开工 HEAD `adb7367e158904d101371d25b6104ebd149bc0c8`，分支 `feature/trade-fusion-p4-r1-closure`。跟踪区、暂存区干净；短状态 47 条原有未跟踪条目。文件级清单另在隔离目录采集，禁止清理或纳入提交。
- Maven 3.9.9；根工程 Java release 21、JavaFX 21.0.12，使用 V17 迁移定义。P5-1 独立 POM 不在正式构建模块中。成本口径 MOVING_AVERAGE，FIFO 保留；不改算法或 Schema。
- 历史基线：[R5 验收](../p5-0-r5/P5_R5_FINAL_ACCEPTANCE.md)、[P5-1 验收](../p5-1-prototype/P5_1_FINAL_ACCEPTANCE.md)。R5 关联权限和 P5-1 原型通过，不等于正式 Gate 0。历史 1297/0/0/21 不是本轮测试结果。
- 启动前障碍：历史 Mimosa 跨文件为 partial、inconclusive、callEdges=0；Windows 两符号链接用例未执行核心断言；原生保存异常不齐；ZCode Hook scanner_enobufs 尚无同入口恢复证明。当前 checkout 未设置 core.hooksPath，.git/hooks 仅样例；ZCode 插件宿主 Hook 和原生 Git Hook 是两条不同入口。
- 本轮仅修改安全审计工具、原生 GUI 验证和 R6 报告。不接入真实数据、不启动 P5-2。正式构建及窗口测试只在包含跟踪源、POM、工具和启动脚本的隔离镜像，未复制或连接真实账本。
