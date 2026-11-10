# P5-0 R6：提交链

分支 `feature/trade-fusion-p4-r1-closure`。按实际祖先顺序：

| 类型 | SHA | 范围 |
|---|---|---|
| 接管 | `adb7367e158904d101371d25b6104ebd149bc0c8` | 原型与原有生产代码的基线 |
| 安全测试工具 | `6f615276fade506a200dd0a65281d2293d3aed6c` | 独立 Javac 调用图与 Hook 正负样本校验 |
| 安全测试工具复核 | `c17943760bcba9db9cf4580ca694e3dfe81454c3` | 匹配泛型方法探针，复跑 15 条路径 |
| GUI 与扫描证据 | `f75ee559da1306a3466ea141684ec2efa5811ad5` | 合成截图、调用图和 Mimosa 工件 |
| 报告 | `a1bf0fe00816ec7679c6e36c4e1e473f1519b801` | 门禁裁定、实际测试、剩余风险和资产核对 |

本索引自身的提交可用 `git log -1 -- docs/trade-fusion/p5-modernization/p5-0-r6/P5_R6_COMMIT_CHAIN.md` 复核，不在同一内容中循环记录自身 SHA。

没有生产业务修复提交（本轮未证实新的正式产品漏洞）。原生用例增强的两个测试文件在真实项目 Hook 阻断后保留为未暂存修改，不能把报告提交当成测试源码已入库。测试镜像 SHA 见[原生保存报告](P5_R6_NATIVE_SAVE_DIALOG_REPORT.md)。原有未跟踪文件不入本轮提交，未推送、未移动标签，Gate 0 仍 BLOCKED。
