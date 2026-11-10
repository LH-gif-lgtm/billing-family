# 提交链与证据索引

分支：`feature/trade-fusion-p4-r1-closure`。全部本地提交，未 push，未移动标签。

| 层次 | 实际提交 |
|---|---|
| R4 起点 | `0d7ddf79ed2a2cb9ebc5b5bede751e5222a79854` |
| 生产读取授权整改 | `593e7662e0a02fcd3b971d5ac17db9278ede3ff9` |
| 回归、真实 JavaFX 和原生操作用例；最终测试及扫描源版本 | `0d5e4b545beee70bbd424f81302be22cdcdec708` |
| 报告及已验收的合成证据 | `d269ad2b6b9ff703c572900783330cfe58b8e1bd` |

本索引提交只增加提交链与 CSV 原始字节保留规则，不修改产品、测试或扫描源文件。

- [基线](P5_CLOSURE_BASELINE_AUDIT.md) · [读取权限](P5_CLOSURE_LEGACY_READ_AUTH_REPORT.md) · [原生导出](P5_CLOSURE_NATIVE_EXPORT_REPORT.md) · [旧会计页](P5_CLOSURE_LEGACY_REPORT_GUI_REPORT.md)。
- [安全扫描](P5_CLOSURE_INTERPROCEDURAL_SCAN_REPORT.md) · [符号链接](P5_CLOSURE_SYMLINK_TEST_REPORT.md) · [测试](P5_CLOSURE_FINAL_TEST_REPORT.md) · [保护资产](P5_CLOSURE_FINAL_ASSET_AUDIT.md)。
- [未闭环项](P5_CLOSURE_OPEN_ISSUES.md) · [Gate 0 决定](P5_CLOSURE_GATE0_FINAL_DECISION.md)。

原有未跟踪目录、P5 草案和 R4 图片保留。本轮未跟踪的临时截图、失败尝试、忽略的运行日志和重复 GUI 截图批次仅作本机诊断，未整目录强制提交。仅收录逐项审查的合成 CSV、有效截图和最终扫描原件。


## R2 复核提交

| 内容 | 提交 |
|---|---|
| 新仓默认拒绝负向测试 | `c551314ce8505e7e12355c83f079c6939e0486c4` |
| R2 复核文档与证据 | `ddc5e48b7f9f7060211ab28f22704192ba416a16` |

R2 代码 HEAD：`c551314`；后续文档/提交链提交不改变产品代码和资产。最终 HEAD 以 `git rev-parse HEAD` 为准。未 push。
